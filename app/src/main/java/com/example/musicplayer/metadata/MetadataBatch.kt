package com.example.musicplayer.metadata

import com.example.musicplayer.library.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

internal data class MetadataGap(val track: Track, val lyrics: Boolean, val artwork: Boolean)

internal enum class MetadataFill { Added, Present, NotFound }

internal data class MetadataBatchResult(
    val pendingSongs: Int,
    val lyricsAdded: Int = 0,
    val artworkAdded: Int = 0,
    val notFound: Int = 0,
    val failures: Int = 0
)

internal suspend fun fillMetadataBatch(
    pending: List<MetadataGap>,
    fillLyrics: suspend (Track) -> MetadataFill,
    fillArtwork: suspend (Track) -> MetadataFill,
    onProgress: (completed: Int, total: Int) -> Unit
): MetadataBatchResult = coroutineScope {
    val workers = minOf(3, pending.size)
    val next = AtomicInteger()
    val progressLock = Mutex()
    var completed = 0
    var lyricsAdded = 0
    var artworkAdded = 0
    var notFound = 0
    var failures = 0
    onProgress(0, pending.size)
    List(workers) {
        async {
            while (true) {
                val gap = pending.getOrNull(next.getAndIncrement()) ?: break
                val result = coroutineScope {
                    val lyrics = if (gap.lyrics) async {
                        runCatching { fillLyrics(gap.track) }.rethrowCancellation()
                    } else null
                    val artwork = if (gap.artwork) runCatching { fillArtwork(gap.track) }.rethrowCancellation() else null
                    TrackFill(lyrics?.await(), artwork)
                }
                progressLock.withLock {
                    if (result.lyrics?.getOrNull() == MetadataFill.Added) lyricsAdded++
                    if (result.artwork?.getOrNull() == MetadataFill.Added) artworkAdded++
                    for (item in listOfNotNull(result.lyrics, result.artwork)) {
                        if (item.isFailure) failures++
                        else if (item.getOrNull() == MetadataFill.NotFound) notFound++
                    }
                    onProgress(++completed, pending.size)
                }
            }
        }
    }.awaitAll()
    MetadataBatchResult(pending.size, lyricsAdded, artworkAdded, notFound, failures)
}

private data class TrackFill(val lyrics: Result<MetadataFill>?, val artwork: Result<MetadataFill>?)
