package com.example.musicplayer.metadata

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.time.TimeSource

internal class MetadataBackoffException(val waitMs: Long) : IOException("Metadata provider is busy")

internal class MetadataHttp(
    private val intervalMs: Long,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {
    private val mutex = Mutex()
    private val clock = TimeSource.Monotonic.markNow()
    private var nextRequestAt = 0L
    private var retryAt = 0L

    suspend fun get(base: String, params: Map<String, String> = emptyMap(), limit: Int = 2_000_000): ByteArray? {
        val query = if (params.isEmpty()) "" else params.entries.joinToString(
            separator = "&", prefix = if ('?' in base) "&" else "?"
        ) { (name, value) -> "${name.queryPart()}=${value.queryPart()}" }
        val url = URL(base + query)
        return try {
            request(url, limit)
        } catch (error: IOException) {
            val wait = when (error) {
                is MetadataBackoffException -> error.waitMs.takeIf { it <= 2_000 } ?: throw error
                is RetryableStatus, is SocketTimeoutException, is SocketException -> 300
                else -> throw error
            }
            delay(wait + Random.nextLong(50, 151))
            request(url, limit)
        }
    }

    private suspend fun request(url: URL, limit: Int): ByteArray? =
        mutex.withLock {
            val now = elapsedMs()
            if (retryAt > now) throw MetadataBackoffException(retryAt - now)
            delay((nextRequestAt - now).coerceAtLeast(0))
            withContext(Dispatchers.IO) {
                nextRequestAt = elapsedMs() + intervalMs
                val connection = openConnection(url)
                connection.connectTimeout = 6_000
                connection.readTimeout = 8_000
                connection.setRequestProperty("User-Agent", "LocalMusicPlayer/1.0 (com.example.musicplayer)")
                try {
                    when (val status = connection.responseCode) {
                        200 -> connection.inputStream.use { it.readBounded(limit) }
                        404 -> null
                        429, 503 -> {
                            val nowMs = elapsedMs()
                            val wait = retryAfterMillis(connection.getHeaderField("Retry-After"))
                                ?: if (status == 429) 30_000L else 1_250L
                            val backoff = wait.coerceIn(500, Long.MAX_VALUE - nowMs)
                            retryAt = nowMs + backoff
                            throw MetadataBackoffException(backoff)
                        }
                        408, 500, 502, 504 -> throw RetryableStatus(status)
                        else -> throw IOException("Metadata request failed with HTTP $status")
                    }
                } finally {
                    connection.disconnect()
                }
            }
        }

    private fun elapsedMs(): Long = clock.elapsedNow().inWholeMilliseconds

    private class RetryableStatus(status: Int) : IOException("Metadata request failed with HTTP $status")
}

private fun String.queryPart(): String = URLEncoder.encode(this, "UTF-8").replace("+", "%20")

private fun retryAfterMillis(header: String?): Long? {
    val value = header?.trim() ?: return null
    value.toLongOrNull()?.takeIf { it >= 0 }?.let { return TimeUnit.SECONDS.toMillis(it) }
    return try {
        val date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        java.time.Duration.between(Instant.now(), date).toMillis().coerceAtLeast(0)
    } catch (_: DateTimeParseException) {
        null
    }
}

internal suspend fun <T> metadataLookup(request: suspend () -> T): Result<T> =
    try {
        Result.success(request())
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: JSONException) {
        Result.failure(IOException("Unexpected metadata response", error))
    }

internal fun InputStream.readBounded(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val read = read(buffer)
        if (read < 0) return output.toByteArray()
        if (read > limit - output.size()) throw IOException("Metadata exceeds the supported size")
        output.write(buffer, 0, read)
    }
}
