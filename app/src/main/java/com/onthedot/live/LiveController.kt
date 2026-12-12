package com.onthedot.live

import android.os.SystemClock
import com.onthedot.BuildConfig
import com.onthedot.data.AppRepository
import com.onthedot.data.AppSettings
import com.onthedot.data.ArrivalDto
import com.onthedot.data.ClientConfig
import com.onthedot.data.TflClient
import com.onthedot.data.TflException
import com.onthedot.domain.ArrivalProcessor
import com.onthedot.domain.Backoff
import com.onthedot.domain.ClockSync
import com.onthedot.domain.LatLon
import com.onthedot.domain.LineStatus
import com.onthedot.domain.Network
import com.onthedot.domain.Preset
import com.onthedot.domain.Timetable
import com.onthedot.domain.Timetabled
import com.onthedot.domain.Train
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.random.Random

data class LiveState(
    val presetId: String? = null,
    val trains: List<Train> = emptyList(),
    val statuses: List<LineStatus> = emptyList(),
    /** Elapsed-clock time of the last successful arrivals fetch. */
    val lastSuccessElapsedMs: Long? = null,
    /** Newest prediction timestamp in the last response (server epoch ms). */
    val predictionTimestampMs: Long? = null,
    val cacheAgeSeconds: Long? = null,
    val error: String? = null,
    val loading: Boolean = false,
) {
    fun fetchAgeMs(nowElapsedMs: Long): Long? = lastSuccessElapsedMs?.let { nowElapsedMs - it }
    fun isStale(nowElapsedMs: Long, settings: AppSettings): Boolean =
        (fetchAgeMs(nowElapsedMs) ?: Long.MAX_VALUE) > settings.staleAfterMs
}

/**
 * Polls TfL for the selected preset while anything holds it (the visible app or the live
 * notification service). One arrivals request per station at the interval set in Settings; line status every
 * 60 seconds. Countdowns are computed locally from expectedArrival and [clock] between polls.
 */
/** Next trains for every favourite on the home screen. */
data class Board(
    val trips: Map<String, Trip> = emptyMap(),
    /** By line ID. */
    val statuses: Map<String, LineStatus> = emptyMap(),
    val error: String? = null,
) {
    /** [fetchedElapsedMs] is when TfL generated the data: fetch time less any time in its cache. */
    data class Trip(val trains: List<Train>, val fetchedElapsedMs: Long)

    /** Age of the oldest card. */
    fun ageMs(presets: List<Preset>, nowElapsedMs: Long): Long? =
        presets.mapNotNull { trips[it.id]?.fetchedElapsedMs }.minOrNull()?.let { nowElapsedMs - it }

    fun isStale(presets: List<Preset>, nowElapsedMs: Long, settings: AppSettings): Boolean =
        (ageMs(presets, nowElapsedMs) ?: 0) > settings.staleAfterMs
}

class LiveController(
    private val repo: AppRepository,
    private val scope: CoroutineScope,
    http: okhttp3.OkHttpClient,
    private val network: () -> Network,
) {
    val clock = ClockSync()

    val settings: StateFlow<AppSettings> = repo.settings.stateIn(scope, SharingStarted.Eagerly, AppSettings())

    val client = TflClient(
        http = http,
        config = { ClientConfig(effectiveKey(settings.value), settings.value.bypassCache) },
        elapsed = { SystemClock.elapsedRealtime() },
    )

    private val holders = MutableStateFlow<Set<String>>(emptySet())
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    /** Set only by the live service while it runs; never stored or sent anywhere. */
    val location = MutableStateFlow<LatLon?>(null)
    val serviceRunning = MutableStateFlow(false)

    private val refresh = Channel<Unit>(Channel.CONFLATED)

    fun acquire(tag: String) = holders.update { it + tag }
    fun release(tag: String) = holders.update { it - tag }
    fun refreshNow() {
        refresh.trySend(Unit)
    }

    fun serverNowMs(): Long = clock.serverNowMs(SystemClock.elapsedRealtime(), System.currentTimeMillis())

    init {
        scope.launch {
            combine(
                holders.map { it.isNotEmpty() }.distinctUntilChanged(),
                repo.selectedPreset,
                settings.map { effectiveKey(it) to it.bypassCache }.distinctUntilChanged(),
            ) { active, preset, _ -> if (active) preset else null }
                .distinctUntilChanged()
                .collectLatest { preset ->
                    if (preset != null) poll(preset)
                }
        }
    }

    private val _board = MutableStateFlow(Board())
    val board: StateFlow<Board> = _board.asStateFlow()
    private val boardRefresh = Channel<Unit>(Channel.CONFLATED)

    fun refreshBoard() {
        boardRefresh.trySend(Unit)
    }

    /** Polls every favourite, one request per station, until cancelled. Runs while the home screen is showing. */
    suspend fun pollBoard(presets: List<Preset>) {
        val byStation = presets.groupBy { it.stationId }
        val lineIds = presets.flatMap { it.effectiveLineIds }.distinct()
        var failures = 0
        var lastStatusElapsed = Long.MIN_VALUE / 2
        while (true) {
            val started = SystemClock.elapsedRealtime()
            val errors = coroutineScope {
                byStation.map { (stationId, trips) -> async { attempt { updateBoard(stationId, trips) } } }.awaitAll().filterNotNull()
            }
            if (errors.isEmpty() && SystemClock.elapsedRealtime() - lastStatusElapsed >= STATUS_EVERY_MS) {
                // A failure keeps the previous status and is retried on the next poll.
                val failed = attempt {
                    val s = client.lineStatus(lineIds).body.map(::toStatus)
                    _board.update { it.copy(statuses = it.statuses + s.associateBy(LineStatus::lineId)) }
                }
                if (failed == null) lastStatusElapsed = SystemClock.elapsedRealtime()
            }
            _board.update { it.copy(error = errors.firstOrNull()?.let(::describe)) }
            failures = if (errors.isEmpty()) 0 else failures + 1
            val limits = errors.filterIsInstance<TflException>().filter { it.rateLimited }
            val wait = Backoff.nextDelayMs(settings.value.refreshSeconds * 1000L, failures, limits.isNotEmpty(), limits.mapNotNull { it.retryAfterSeconds }.maxOrNull(), Random.nextDouble()) -
                (SystemClock.elapsedRealtime() - started)
            withTimeoutOrNull(wait.coerceAtLeast(MIN_GAP_MS)) { boardRefresh.receive() }
        }
    }

    private suspend fun updateBoard(stationId: String, trips: List<Preset>) {
        val r = client.arrivals(stationId)
        r.serverDateMs?.let { clock.addSample(r.sentElapsedMs, r.receivedElapsedMs, it) }
        val fetched = r.receivedElapsedMs - (r.cacheAgeSeconds ?: 0) * 1000
        fun show() = _board.update { b ->
            b.copy(trips = b.trips + trips.associate { it.id to Board.Trip(trainsFor(it, r.body, b.trips[it.id]?.trains, b.trips[it.id]?.fetchedElapsedMs), fetched) })
        }
        show()
        // Live trains don't wait for the timetable.
        if (loadTimetables(trips)) show()
    }

    private suspend fun attempt(block: suspend () -> Unit): IOException? = try {
        block()
        null
    } catch (e: IOException) {
        e
    }

    private fun describe(e: IOException): String =
        if (e is TflException) e.message.orEmpty() else "Network error: ${e.message ?: "no connection"}"

    /** [previous] is the last list for this trip, from [previousElapsedMs]. */
    private fun trainsFor(preset: Preset, raw: List<ArrivalDto>, previous: List<Train>?, previousElapsedMs: Long?): List<Train> {
        val now = serverNowMs()
        val keepMs = settings.value.keepMs
        val lines = preset.effectiveLineIds
        val serves = network().matcher(preset.stationId, preset.destinationId, raw)
        val listed = ArrivalProcessor.process(raw, lines, preset.filter, now, keepMs, serves)
        // After a gap, such as reopening the app, trains missing from the new list could have gone at any time.
        val recent = previous?.takeIf { previousElapsedMs != null && SystemClock.elapsedRealtime() - previousElapsedMs <= settings.value.staleAfterMs }
        val live = ArrivalProcessor.keepVanished(recent.orEmpty(), listed, raw, lines, now, keepMs)
        val scheduled = timetableKeys(preset).flatMap { key ->
            val timetable = timetables[key]?.timetable ?: return@flatMap emptyList()
            val last = listOfNotNull(
                network().lastLiveMs(key.lineId, key.stationId, key.direction, raw),
                live.filter { key.lineId in it.lineIds }.maxOfOrNull { it.expectedArrivalMs },
            ).maxOrNull()
            Timetabled.after(last, timetable, key.lineId, preset.destinationId, now, keepMs) { network().station(it)?.name }
        }
        return (live + scheduled).sortedBy { it.expectedArrivalMs }
    }

    private data class TimetableKey(val lineId: String, val stationId: String, val direction: String)

    /** [timetable] is null if it couldn't be fetched. */
    private class Loaded(val timetable: Timetable?, val atElapsedMs: Long)

    private val timetables = mutableMapOf<TimetableKey, Loaded>()

    /** The timetables a trip needs: only for lines that start at its station or just before it. */
    private fun timetableKeys(preset: Preset): List<TimetableKey> = if (preset.filter != null) emptyList() else preset.effectiveLineIds.mapNotNull { line ->
        network().nearStart(line, preset.stationId, preset.destinationId)?.let { TimetableKey(line, preset.stationId, it) }
    }

    /** Fetches missing and old ones. True if that changed anything. A failure only means no timetabled trains for now. */
    private suspend fun loadTimetables(trips: List<Preset>): Boolean {
        val now = SystemClock.elapsedRealtime()
        val due = trips.flatMap(::timetableKeys).distinct().filter { key ->
            val had = timetables[key] ?: return@filter true
            now - had.atElapsedMs >= if (had.timetable != null) TIMETABLE_EVERY_MS else TIMETABLE_RETRY_MS
        }
        due.forEach { key ->
            val old = timetables[key]?.timetable
            timetables[key] = Loaded(old, now)
            attempt {
                val dto = client.timetable(key.lineId, key.stationId, key.direction)
                timetables[key] = Loaded(withContext(Dispatchers.Default) { Timetable.of(dto) }, now)
            }
        }
        return due.isNotEmpty()
    }

    private suspend fun poll(preset: Preset) {
        if (_state.value.presetId != preset.id) _state.value = LiveState(presetId = preset.id, loading = true)
        var failures = 0
        var lastStatusElapsed = Long.MIN_VALUE / 2
        while (true) {
            val started = SystemClock.elapsedRealtime()
            var rateLimited = false
            var retryAfter: Long? = null
            try {
                val r = client.arrivals(preset.stationId)
                r.serverDateMs?.let { clock.addSample(r.sentElapsedMs, r.receivedElapsedMs, it) }
                _state.update {
                    it.copy(
                        presetId = preset.id,
                        trains = trainsFor(preset, r.body, it.trains, it.lastSuccessElapsedMs),
                        lastSuccessElapsedMs = r.receivedElapsedMs,
                        predictionTimestampMs = ArrivalProcessor.newestTimestampMs(r.body),
                        cacheAgeSeconds = r.cacheAgeSeconds,
                        error = null,
                        loading = false,
                    )
                }
                if (loadTimetables(listOf(preset))) {
                    _state.update { it.copy(trains = trainsFor(preset, r.body, it.trains, it.lastSuccessElapsedMs)) }
                }
                failures = 0
                if (SystemClock.elapsedRealtime() - lastStatusElapsed >= STATUS_EVERY_MS) {
                    try {
                        val s = client.lineStatus(preset.effectiveLineIds)
                        _state.update { st -> st.copy(statuses = s.body.map(::toStatus)) }
                        lastStatusElapsed = SystemClock.elapsedRealtime()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IOException) {
                        // Keep the previous status; arrivals are what matter. Retry next poll.
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TflException) {
                failures++
                rateLimited = e.rateLimited
                retryAfter = e.retryAfterSeconds
                _state.update { it.copy(error = e.message, loading = false) }
            } catch (e: IOException) {
                failures++
                _state.update { it.copy(error = describe(e), loading = false) }
            }
            val wait = Backoff.nextDelayMs(settings.value.refreshSeconds * 1000L, failures, rateLimited, retryAfter, Random.nextDouble()) -
                (SystemClock.elapsedRealtime() - started)
            withTimeoutOrNull(wait.coerceAtLeast(MIN_GAP_MS)) { refresh.receive() }
        }
    }

    private fun toStatus(dto: com.onthedot.data.LineStatusDto): LineStatus {
        // A line can carry several statuses; show the worst one.
        val worst = LineStatus.worst(dto.lineStatuses.map { it.statusSeverity })
            ?.let { sev -> dto.lineStatuses.first { it.statusSeverity == sev } }
        return LineStatus(
            lineId = dto.id,
            lineName = dto.name,
            severity = worst?.statusSeverity ?: LineStatus.GOOD_SERVICE,
            description = worst?.statusSeverityDescription ?: "Good Service",
            reason = worst?.reason?.takeIf { it.isNotBlank() },
        )
    }

    companion object {
        const val STATUS_EVERY_MS = 60_000L
        const val MIN_GAP_MS = 1_000L

        /** TfL lets timetables be cached for this long. */
        const val TIMETABLE_EVERY_MS = 12 * 3_600_000L
        const val TIMETABLE_RETRY_MS = 5 * 60_000L

        fun effectiveKey(s: AppSettings): String = s.apiKey.ifBlank { BuildConfig.TFL_APP_KEY }
    }
}
