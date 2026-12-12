package com.onthedot.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

/** A response body with the timing needed for clock correction and freshness display. */
data class Timed<T>(
    val body: T,
    val sentElapsedMs: Long,
    val receivedElapsedMs: Long,
    /** HTTP Date header (server clock, 1 s resolution), epoch millis. */
    val serverDateMs: Long?,
    /** HTTP Age header: how long TfL's CDN had cached this response. */
    val cacheAgeSeconds: Long?,
)

class TflException(
    val code: Int,
    val retryAfterSeconds: Long?,
    message: String,
    /** TfL answers an invalid app_key with HTTP 429 and "Invalid app_key is provided." */
    val invalidKey: Boolean = false,
) : IOException(message) {
    val rateLimited: Boolean get() = code == 429

    companion object {
        fun from(code: Int, body: String, retryAfterSeconds: Long?): TflException {
            val invalidKey = body.contains("Invalid app_key", ignoreCase = true)
            val msg = when {
                invalidKey -> "TfL says the API key is invalid. Fix or clear it in Settings."
                code == 429 -> "TfL rate limit reached"
                code == 401 || code == 403 -> "TfL rejected the request (check the API key)"
                code == 404 -> "Not found"
                else -> "TfL error $code"
            }
            return TflException(code, retryAfterSeconds, msg, invalidKey)
        }
    }
}

data class ClientConfig(
    /** Optional. Blank means anonymous requests (lower rate limit, otherwise the same data). */
    val appKey: String,
    /**
     * Adds a unique query parameter to arrivals requests. TfL's CDN caches arrivals for up to
     * 60 s (s-maxage=60) per URL and ignores Cache-Control: no-cache, so without this a 15 s
     * poll often gets a copy that is 15-59 s old.
     */
    val bypassCache: Boolean,
)

class TflClient(
    private val http: OkHttpClient,
    private val config: () -> ClientConfig,
    private val elapsed: () -> Long,
) {
    private val base = "https://api.tfl.gov.uk".toHttpUrl()

    suspend fun arrivals(stopId: String): Timed<List<ArrivalDto>> =
        get(listOf("StopPoint", stopId, "Arrivals"), bust = true, parse = TflParser::arrivals)

    suspend fun lineStatus(lineIds: List<String>): Timed<List<LineStatusDto>> =
        get(listOf("Line", lineIds.joinToString(","), "Status"), bust = false, parse = TflParser::lineStatus)

    /** Every train leaving [stopId] in one direction ("inbound" or "outbound"), for each day of the week. */
    suspend fun timetable(lineId: String, stopId: String, direction: String): TimetableResponseDto =
        get(listOf("Line", lineId, "Timetable", stopId), bust = false, extra = mapOf("direction" to direction), parse = TflParser::timetable).body

    suspend fun search(query: String): SearchResponseDto =
        get(listOf("StopPoint", "Search", query), bust = false, extra = mapOf("modes" to "tube"), parse = TflParser::search).body

    suspend fun stopPoint(id: String): StopPointDto =
        get(listOf("StopPoint", id), bust = false, parse = TflParser::stopPoint).body

    private suspend fun <T> get(
        segments: List<String>,
        bust: Boolean,
        extra: Map<String, String> = emptyMap(),
        parse: (String) -> T,
    ): Timed<T> {
        val cfg = config()
        val url: HttpUrl = base.newBuilder().apply {
            segments.forEach { addPathSegment(it) }
            extra.forEach { (k, v) -> addQueryParameter(k, v) }
            if (cfg.appKey.isNotBlank()) addQueryParameter("app_key", cfg.appKey.trim())
            if (bust && cfg.bypassCache) {
                addQueryParameter("cb", "${System.currentTimeMillis()}${Random.nextInt(1000, 9999)}")
            }
        }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json").build()

        val sent = elapsed()
        val response = http.newCall(request).await()
        val received = elapsed()
        response.use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                throw TflException.from(r.code, body, parseRetryAfter(r.header("Retry-After"), r.header("Date")))
            }
            val parsed = try {
                parse(body)
            } catch (e: Exception) {
                throw IOException("Unexpected response from TfL", e)
            }
            return Timed(
                body = parsed,
                sentElapsedMs = sent,
                receivedElapsedMs = received,
                serverDateMs = parseHttpDate(r.header("Date")),
                cacheAgeSeconds = r.header("Age")?.trim()?.toLongOrNull(),
            )
        }
    }

    companion object {
        fun parseHttpDate(value: String?): Long? = try {
            value?.let { ZonedDateTime.parse(it.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        } catch (e: Exception) {
            null
        }

        /** Retry-After is either delta-seconds or an HTTP date. */
        fun parseRetryAfter(value: String?, dateHeader: String?): Long? {
            val v = value?.trim() ?: return null
            v.toLongOrNull()?.let { return it.coerceAtLeast(0) }
            val at = parseHttpDate(v) ?: return null
            val now = parseHttpDate(dateHeader) ?: System.currentTimeMillis()
            return ((at - now) / 1000).coerceAtLeast(0)
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, _, _ -> response.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
