package com.example.musicplayer.importing

import android.net.Uri
import com.example.musicplayer.library.FolderTrack
import com.example.musicplayer.library.MusicFolders
import com.example.musicplayer.library.MusicLibrary
import com.example.musicplayer.library.PrivateAudio
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.TrackMetadata
import com.example.musicplayer.metadata.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ImportBatch(val tracks: List<Track>, val failed: Int, val existing: Int)

internal class LibraryImporter(
    private val library: MusicLibrary,
    private val folders: MusicFolders,
    private val metadata: TrackMetadata
) {
    suspend fun files(uris: List<Uri>, autoLyrics: Boolean, autoArtwork: Boolean): ImportBatch = import(
        uris.distinctBy(PrivateAudio::sourceKey).asSequence().map { FolderTrack(it, null, null) },
        autoLyrics, autoArtwork
    )

    suspend fun folder(uri: Uri, autoLyrics: Boolean, autoArtwork: Boolean): ImportBatch =
        import(folders.scan(uri), autoLyrics, autoArtwork)

    private suspend fun import(files: Sequence<FolderTrack>, autoLyrics: Boolean, autoArtwork: Boolean): ImportBatch =
        withContext(Dispatchers.IO) {
            val added = mutableListOf<Track>()
            val checked = linkedMapOf<String, Track>()
            var existing = 0
            var failed = 0
            try {
                for (file in files) {
                    val result = runCatching { library.importTrack(file.audio) }
                        .rethrowCancellation().onFailure { failed++ }.getOrNull() ?: continue
                    if (result.added) added += result.track else existing++
                    metadata.addSidecars(result.track, file.lyrics, file.artwork)
                    checked[result.track.id] = result.track
                }
            } finally {
                metadata.fillAfterImport(checked.values.toList(), autoLyrics, autoArtwork)
            }
            ImportBatch(added, failed, existing)
        }
}
