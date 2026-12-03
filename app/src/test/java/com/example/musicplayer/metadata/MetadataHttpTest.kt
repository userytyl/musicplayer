package com.example.musicplayer.metadata

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

class MetadataHttpTest {
    @Test
    fun timeoutIsRetriedOnceWithTheSameEncodedQuery() = runBlocking {
        val calls = AtomicInteger()
        val http = MetadataHttp(0) { url ->
            assertEquals("q=%E6%AD%8C%20%2B%20%26", url.query)
            response(url) {
                if (calls.incrementAndGet() == 1) throw SocketTimeoutException()
                200
            }
        }
        assertEquals("ok", http.get("https://example.test/search", mapOf("q" to "歌 + &"))?.decodeToString())
        assertEquals(2, calls.get())
    }

    @Test
    fun retryAfterDateBlocksFurtherCallsToTheSameProvider() = runBlocking {
        val calls = AtomicInteger()
        val date = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(30).format(DateTimeFormatter.RFC_1123_DATE_TIME)
        val http = MetadataHttp(0) { url ->
            calls.incrementAndGet()
            response(url, retryAfter = date) { 429 }
        }
        for (path in listOf("search", "lyrics")) {
            val result = metadataLookup { http.get("https://example.test/$path") }
            assertTrue((result.exceptionOrNull() as? MetadataBackoffException)?.waitMs?.let { it > 20_000 } == true)
        }
        assertEquals(1, calls.get())
    }

    @Test
    fun missingResourceDoesNotTriggerAnotherRequest() = runBlocking {
        val calls = AtomicInteger()
        val http = MetadataHttp(0) { url ->
            calls.incrementAndGet()
            response(url) { 404 }
        }
        assertNull(http.get("https://example.test/cover"))
        assertEquals(1, calls.get())
    }

    private fun response(url: URL, retryAfter: String? = null, status: () -> Int) =
        object : HttpURLConnection(url) {
            override fun getResponseCode() = status()
            override fun getHeaderField(name: String?) = retryAfter.takeIf { name == "Retry-After" }
            override fun getInputStream() = ByteArrayInputStream("ok".encodeToByteArray())
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
        }
}
