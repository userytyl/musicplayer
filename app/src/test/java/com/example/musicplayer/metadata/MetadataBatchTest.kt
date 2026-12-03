package com.example.musicplayer.metadata

import com.example.musicplayer.library.Track
import com.example.musicplayer.library.UnknownArtist
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class MetadataBatchTest {
    @Test
    fun onlyMissingFieldsAreQueuedAndThreeSongsCanBeInFlight() = runBlocking {
        val pending = listOf(
            MetadataGap(track("a"), lyrics = true, artwork = true),
            MetadataGap(track("b"), lyrics = false, artwork = true),
            MetadataGap(track("c"), lyrics = true, artwork = true),
            MetadataGap(track("d"), lyrics = true, artwork = false),
            MetadataGap(track("e"), lyrics = false, artwork = true)
        )
        val artCalls = mutableListOf<String>()
        val lyricCalls = mutableListOf<String>()
        val progress = mutableListOf<Int>()
        val firstThree = CompletableDeferred<Unit>()
        var activeArtwork = 0
        var peakArtwork = 0
        val result = withTimeout(5_000) {
            fillMetadataBatch(pending, fillLyrics = { track ->
                lyricCalls += track.id
                when (track.id) {
                    "c" -> MetadataFill.NotFound
                    "d" -> throw IOException("Offline")
                    else -> MetadataFill.Added
                }
            }, fillArtwork = { track ->
                artCalls += track.id
                activeArtwork++
                peakArtwork = maxOf(peakArtwork, activeArtwork)
                if (activeArtwork == 3) firstThree.complete(Unit)
                firstThree.await()
                activeArtwork--
                if (track.id == "e") MetadataFill.Present else MetadataFill.Added
            }) { processed, total ->
                assertEquals(pending.size, total)
                progress += processed
            }
        }

        assertEquals(3, peakArtwork)
        assertEquals(listOf("a", "b", "c", "e"), artCalls.sorted())
        assertEquals(listOf("a", "c", "d"), lyricCalls.sorted())
        assertEquals((0..pending.size).toList(), progress)
        assertEquals(MetadataBatchResult(5, lyricsAdded = 1, artworkAdded = 3, notFound = 1, failures = 1), result)
    }

    @Test
    fun artworkRankingPrefersTaggedAlbumAndUsesPartialTitleWithoutArtist() {
        val track = track("local").copy(title = "Ｍｙ Song", artist = "Artist / Guest", album = "Original")
        val compilation = ArtworkMatch("1", "Compilation", "Guest、Artist",
            title = "My Song", durationMs = 180_000)
        val original = compilation.copy(id = "2", album = "Original", durationMs = 0)
        val wrong = compilation.copy(id = "3", artist = "Someone Else")
        val candidates = rankArtwork(track, listOf(compilation, wrong, original))

        assertEquals(listOf(original, compilation, wrong), candidates)
        val untitledAlbum = track.copy(artist = UnknownArtist, album = "", durationMs = 180_000)
        val alternateRecording = original.copy(title = "My Song (Live)", durationMs = 210_000)
        val unrelated = wrong.copy(title = "Different recording")
        assertEquals(alternateRecording, rankArtwork(untitledAlbum, listOf(unrelated, alternateRecording)).first())
    }

    private fun track(id: String) = Track(id, "Song", "Artist", "song.mp3", 180_000, 0)
}
