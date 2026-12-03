package com.example.musicplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueCheckpointTest {
    private val queue = QueueCheckpoint(QueueSource.Library, listOf("one", "two", "three"), "two", 800)

    @Test
    fun deletingTheCurrentSongSelectsTheNextTrackAndClearsThePosition() {
        val updated = queue.without("two")
        assertEquals(listOf("one", "three"), updated.ids)
        assertEquals("three", updated.trackId)
        assertEquals(0L, updated.position)
    }

    @Test
    fun deletingAnEarlierSongKeepsTheCurrentTrackAndPosition() {
        val updated = queue.without("one")
        assertEquals("two", updated.trackId)
        assertEquals(800L, updated.position)
    }

    @Test
    fun deletingTheLastPlayingTrackLeavesNoResumeTrack() {
        assertNull(queue.copy(trackId = "three").without("three").trackId)
    }
}
