package com.tubetimes.live

import android.os.SystemClock
import com.tubetimes.BuildConfig
import com.tubetimes.data.AppRepository
import com.tubetimes.data.AppSettings
import com.tubetimes.data.ClientConfig
import com.tubetimes.data.TflClient
import com.tubetimes.data.TflException
import com.tubetimes.domain.ArrivalProcessor
import com.tubetimes.domain.Backoff
import com.tubetimes.domain.ClockSync
import com.tubetimes.domain.LatLon
import com.tubetimes.domain.LineStatus
import com.tubetimes.domain.Preset
import com.tubetimes.domain.Train
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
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
    fun isStale(nowElapsedMs: Long): Boolean = (fetchAgeMs(nowElapsedMs) ?: Long.MAX_VALUE) > STALE_AFTER_MS

    companion object {
        const val STALE_AFTER_MS = 60_000L
    }
}

/**
 * Polls TfL for the selected preset while anything holds it (the visible app or the live
 * notification service). One arrivals request per station every 15 seconds; line status every
 * 60 seconds. Countdowns are computed locally from expectedArrival and [clock] between polls.
 */
class LiveController(
    private val repo: AppRepository,
    private val scope: CoroutineScope,
    http: okhttp3.OkHttpClient,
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
                val now = serverNowMs()
                val trains = ArrivalProcessor.process(r.body, preset.effectiveLineIds, preset.filter, now)
                _state.update {
                    it.copy(
                        presetId = preset.id,
                        trains = trains,
                        lastSuccessElapsedMs = r.receivedElapsedMs,
                        predictionTimestampMs = ArrivalProcessor.newestTimestampMs(r.body),
                        cacheAgeSeconds = r.cacheAgeSeconds,
                        error = null,
                        loading = false,
                    )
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
                _state.update { it.copy(error = "Network error: ${e.message ?: "no connection"}", loading = false) }
            }
            val wait = Backoff.nextDelayMs(failures, rateLimited, retryAfter, Random.nextDouble()) -
                (SystemClock.elapsedRealtime() - started)
            withTimeoutOrNull(wait.coerceAtLeast(MIN_GAP_MS)) { refresh.receive() }
        }
    }

    private fun toStatus(dto: com.tubetimes.data.LineStatusDto): LineStatus {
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

        fun effectiveKey(s: AppSettings): String = s.apiKey.ifBlank { BuildConfig.TFL_APP_KEY }
    }
}
