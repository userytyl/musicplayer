package com.example.musicplayer.metadata

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.FileObserver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.importing.LibraryImporter
import com.example.musicplayer.library.MusicFolders
import com.example.musicplayer.library.MusicLibrary
import com.example.musicplayer.library.Track
import com.example.musicplayer.library.UnknownArtist
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class MetadataLookupTest {
    @Test
    fun reopeningTheGapListAfterRestartDoesNotOpenPreviouslyCheckedAudio() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audio = File.createTempFile("gap-index-", ".wav", context.cacheDir).apply { writeTaggedWave("Song") }
        val marker = File.createTempFile("gap-marker-", ".tmp", context.cacheDir)
        val song = track(audio.name).copy(uri = Uri.fromFile(audio))
        val missing = listOf(MetadataGap(song, lyrics = true, artwork = true))
        val repository = TrackMetadata(context)
        val opens = AtomicInteger()
        val delivered = CountDownLatch(1)
        val observer = object : FileObserver(context.cacheDir, FileObserver.OPEN) {
            override fun onEvent(event: Int, path: String?) {
                if (path == audio.name) opens.incrementAndGet()
                if (path == marker.name) delivered.countDown()
            }
        }
        try {
            assertEquals(missing, repository.missingMetadata(listOf(song)))
            observer.startWatching()
            val reopened = TrackMetadata(context)
            reopened.setLyricsDelay(song, 500)
            assertEquals(missing, reopened.missingMetadata(listOf(song)))
            marker.inputStream().close()
            assertTrue(delivered.await(3, TimeUnit.SECONDS))
            assertEquals("An indexed song should require no media reads", 0, opens.get())
        } finally {
            observer.stopWatching()
            repository.remove(song)
            marker.delete()
            audio.delete()
        }
    }

    @Test
    fun lrcLibResultsArriveWhileTheOtherProviderIsStillWaiting() = runBlocking {
        val release = CountDownLatch(1)
        val netease = http {
            check(release.await(5, TimeUnit.SECONDS))
            throw IOException("Provider failed")
        }
        val lrcLib = http {
            """[{"trackName":"Song","artistName":"Artist","duration":180,"syncedLyrics":"[00:01.00]A line"}]"""
        }
        val first = CompletableDeferred<List<LyricsMatch>>()
        val search = async { LyricsProvider(netease, lrcLib).search(track("early"), "") { first.complete(it) } }
        try {
            val partial = withTimeout(3_000) { first.await() }
            assertEquals("[00:01.00]A line", partial.single().content)
            assertFalse(search.isCompleted)
        } finally {
            release.countDown()
        }
        assertEquals(first.await(), search.await())
    }

    @Test
    fun neteaseKeepsOriginalLyricsAndContinuesAfterOneCandidateTimesOut() = runBlocking {
        val netease = http { url ->
            if (url.path.endsWith("/pc")) {
                """{"code":200,"result":{"songs":[
                    {"id":1,"name":"Song","ar":[{"name":"Artist"}],"dt":180000},
                    {"id":2,"name":"Song","ar":[{"name":"Artist"}],"dt":180000},
                    {"id":3,"name":"Song","ar":[{"name":"Artist"}],"dt":180000}
                ]}}"""
            } else if (url.path.endsWith("/lyric")) {
                throw IOException("Legacy lyrics endpoint unavailable")
            } else when (url.query.substringBefore('&')) {
                "id=1" -> """{"code":200,"lrc":{"lyric":"[00:01.00]Original line"}}"""
                "id=2" -> throw SocketTimeoutException()
                else -> """{"code":200,"lrc":{"lyric":"Another original line"}}"""
            }
        }
        val provider = LyricsProvider(netease, http { "[]" })
        val results = provider.search(track("candidates"), "Song Artist") {}
        assertEquals(listOf("[00:01.00]Original line", "Another original line"), results.map(LyricsMatch::content))
        assertNull(results.first().translation)
        assertFalse(results.last().synced)
    }

    @Test
    fun neteaseRecoversBilingualLyricsAndKeepsWordTimingWhenTheLegacyTranslationAligns() = runBlocking {
        val netease = http { url ->
            when (url.path) {
                "/api/cloudsearch/pc" -> """{"result":{"songs":[
                    {"id":1,"name":"Song","ar":[{"name":"Artist"}],"dt":180000,"al":{"name":"Other Release"}}
                ]}}"""
                "/api/song/lyric/v1" -> """{
                    "lrc":{"lyric":"[00:01.00]On we go"},
                    "yrc":{"lyric":"[1000,500](1000,250,0)On (1250,250,0)we go"}
                }"""
                "/api/song/lyric" -> """{
                    "lrc":{"lyric":"[00:01.00]On we go"},"tlyric":{"lyric":"[00:01.00]繼續前行"}
                }"""
                else -> error("Unexpected URL: $url")
            }
        }
        val lrcLib = http {
            """[{"trackName":"Song","artistName":"Artist","duration":180,"albumName":"Local Release",
                "syncedLyrics":"[00:01.00]On we go"}]"""
        }
        val provider = LyricsProvider(netease, lrcLib)
        val track = track("bilingual").copy(album = "Local Release")

        val matches = provider.search(track, "") {}
        assertEquals(listOf("Other Release", "Local Release"), matches.map(LyricsMatch::album))
        val preferred = requireNotNull(provider.exact(track, enhancedOnly = false))
        assertEquals(matches.first(), preferred)
        val line = requireNotNull(PlaybackLyricsParser().parse(preferred.content, preferred.translation, preferred.wordTiming))
            .lines.single()
        assertEquals("继续前行", line.translation)
        assertEquals(2, line.words.size)
    }

    @Test
    fun playbackUpgradesCachedOnlineLyricsAndReadsTheTranslationAfterReload() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audio = File.createTempFile("metadata-test-", ".wav", context.cacheDir).apply { writeText("audio") }
        val track = track(audio.name).copy(uri = Uri.fromFile(audio))
        val netease = http { url ->
            if (url.path.endsWith("/pc")) {
                """{"result":{"songs":[{"id":1,"name":"Song","ar":[{"name":"Artist"}],"dt":180000}]}}"""
            } else """{"lrc":{"lyric":"[00:01.00]First line"},"tlyric":{"lyric":"[00:01.00]第一句"}}"""
        }
        val lrcLib = http {
            """[{"trackName":"Song","artistName":"Artist","duration":180,"syncedLyrics":"[00:01.00]First line"}]"""
        }
        val repository = TrackMetadata(context, lyricsProvider = LyricsProvider(http { "{}" }, lrcLib))
        try {
            repository.fillMissing(listOf(track), artwork = false)
            assertEquals(LyricLine(1000, "First line"), repository.lyrics(track).lyrics?.lines?.single())
            repository.setLyricsDelay(track, 250)

            val upgrade = TrackMetadata(context, lyricsProvider = LyricsProvider(netease, lrcLib))
            assertTrue(upgrade.autoLyrics(track))
            val saved = TrackMetadata(context).lyrics(track)
            assertEquals(LyricLine(1000, "First line", "第一句"), saved.lyrics?.lines?.single())
            assertEquals(250, saved.delayMs)
        } finally {
            repository.remove(track)
            audio.delete()
        }
    }

    @Test
    fun batchDoesNotQueueSongsWithReadableLocalArtworkAndLyrics() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = TrackMetadata(context)
        val audio = File.createTempFile("metadata-test-", ".wav", context.cacheDir).apply { writeText("audio") }
        val cover = File.createTempFile("metadata-test-", ".png", context.cacheDir)
        val lyrics = File.createTempFile("metadata-test-", ".lrc", context.cacheDir).apply {
            writeText("[00:01.00]Local lyrics")
        }
        val track = track(audio.name).copy(artist = UnknownArtist, uri = Uri.fromFile(audio))
        try {
            val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            cover.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            repository.setArtwork(track, Uri.fromFile(cover))
            repository.setLyrics(track, Uri.fromFile(lyrics))

            val progress = mutableListOf<Pair<Int, Int>>()
            val first = repository.fillMissing(listOf(track)) { done, total -> progress += done to total }
            val second = repository.fillMissing(listOf(track)) { done, total -> progress += done to total }
            assertEquals(MetadataBatchResult(pendingSongs = 0), first)
            assertEquals(first, second)
            assertEquals(listOf(0 to 0, 0 to 0), progress)
        } finally {
            repository.remove(track)
            audio.delete()
            cover.delete()
            lyrics.delete()
        }
    }

    @Test
    fun importingAutoFillsEnabledFieldAndReportsTheRemainingGaps() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val downloads = AtomicInteger()
        val lyricSearches = AtomicInteger()
        val neteaseArtwork = http {
            """{"code":200,"result":{"songs":[
                {"name":"Another recording","ar":[{"name":"Artist"}],"dt":2000,
                    "al":{"id":1,"name":"Other","picUrl":"https://p1.music.126.net/other.jpg"}},
                {"name":"First Song (Live)","ar":[{"name":"Guest"}],"dt":42000,
                    "al":{"id":2,"name":"Live","picUrl":"https://p1.music.126.net/best.jpg"}}
            ]}}"""
        }
        val qq = http { """{"code":0,"data":{"song":{"list":[]}}}""" }
        val images = binaryHttp { url ->
            assertEquals("/best.jpg", url.path)
            downloads.incrementAndGet()
            val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.RED)
            ByteArrayOutputStream().apply {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, this)
                bitmap.recycle()
            }.toByteArray()
        }
        val lrclib = http {
            lyricSearches.incrementAndGet()
            """[{"trackName":"Second Song","artistName":"Artist","duration":2,
                "syncedLyrics":"[00:01.00]Imported lyrics"}]"""
        }
        val repository = TrackMetadata(
            context,
            lyricsProvider = LyricsProvider(http { """{"code":200,"result":{"songs":[]}}""" }, lrclib),
            artworkProvider = ArtworkProvider(neteaseArtwork, qq, images)
        )
        val library = MusicLibrary(context)
        val importer = LibraryImporter(library, MusicFolders(context.contentResolver), repository)
        val sources = listOf("First Song", "Second Song").map { title ->
            File.createTempFile("metadata-import-", ".wav", context.cacheDir).apply { writeTaggedWave(title) }
        }
        val imported = mutableListOf<Track>()
        try {
            val artworkTrack = importer.files(listOf(Uri.fromFile(sources[0])), autoLyrics = false, autoArtwork = true)
                .tracks.single().also { imported += it }
            withTimeout(10_000) { repository.importFills.first { it == 0 } }
            assertNotNull(repository.artwork(artworkTrack))
            assertEquals(1, downloads.get())
            assertEquals(0, lyricSearches.get())

            val lyricsTrack = importer.files(listOf(Uri.fromFile(sources[1])), autoLyrics = true, autoArtwork = false)
                .tracks.single().also { imported += it }
            withTimeout(10_000) { repository.importFills.first { it == 0 } }
            assertEquals("Imported lyrics", repository.lyrics(lyricsTrack).lyrics?.text)
            assertTrue(lyricSearches.get() > 0)
            assertEquals(1, downloads.get())
            assertEquals(
                listOf(MetadataGap(artworkTrack, lyrics = true, artwork = false),
                    MetadataGap(lyricsTrack, lyrics = false, artwork = true)),
                repository.missingMetadata(imported)
            )
        } finally {
            imported.forEach { track ->
                library.removeTrack(track.id)
                repository.remove(track)
            }
            sources.forEach { it.delete() }
        }
    }

    private fun File.writeTaggedWave(title: String) {
        val format = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(1)
            putShort(1)
            putInt(8_000)
            putInt(16_000)
            putShort(2)
            putShort(16)
        }.array()
        val info = "INFO".encodeToByteArray() +
            chunk("INAM", title.encodeToByteArray() + 0.toByte()) +
            chunk("IART", "Artist".encodeToByteArray() + 0.toByte())
        writeBytes(chunk("RIFF", "WAVE".encodeToByteArray() + chunk("fmt ", format) +
            chunk("data", ByteArray(32_000)) + chunk("LIST", info)))
    }

    private fun chunk(id: String, bytes: ByteArray): ByteArray =
        id.encodeToByteArray() + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.size).array() +
            bytes + ByteArray(bytes.size % 2)

    private fun track(id: String) = Track(id, "Song", "Artist", "song.wav", 180_000, 0)

    private fun http(body: (URL) -> String) = binaryHttp { body(it).encodeToByteArray() }

    private fun binaryHttp(body: (URL) -> ByteArray) = MetadataHttp(0) { url ->
        object : HttpURLConnection(url) {
            private val payload by lazy { body(url) }
            override fun getResponseCode(): Int {
                payload
                return 200
            }
            override fun getInputStream() = ByteArrayInputStream(payload)
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
        }
    }
}
