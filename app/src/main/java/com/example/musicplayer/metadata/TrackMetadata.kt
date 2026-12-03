package com.example.musicplayer.metadata

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.AtomicFile
import android.util.LruCache
import com.example.musicplayer.library.Track
import com.example.musicplayer.library.UnknownArtist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal data class TrackLyrics(val lyrics: Lyrics?, val delayMs: Int)

internal data class TrackArtwork(val bitmap: Bitmap?) {
    companion object {
        val Missing = TrackArtwork(null)
    }
}

internal class TrackMetadata(
    context: Context,
    netease: MetadataHttp = MetadataHttp(400),
    private val lyricsProvider: LyricsProvider = LyricsProvider(netease),
    private val artworkProvider: ArtworkProvider = ArtworkProvider(netease)
) {
    private val appContext = context.applicationContext
    private val resolver = context.contentResolver
    private val directory = File(context.filesDir, "track_metadata")
    private val preferences = context.getSharedPreferences("lyrics_timing", Context.MODE_PRIVATE)
    private val playbackLyricsParser = PlaybackLyricsParser()
    private val local = Mutex()
    private val batches = Mutex()
    private val gapIndex by lazy { MetadataGapIndex(appContext) }
    private val displayedGaps = MutableStateFlow<Result<MetadataGapSummary>?>(null)
    val libraryGaps = displayedGaps.asStateFlow()
    private val importScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val runningImportFills = MutableStateFlow(0)
    val importFills = runningImportFills.asStateFlow()
    private val lyricsAttempts = ConcurrentHashMap.newKeySet<String>()
    private val artworkAttempts = ConcurrentHashMap.newKeySet<String>()
    private val lyricsLocks = Array(32) { Mutex() }
    private val artworkLocks = Array(32) { Mutex() }
    private data class ArtworkKey(val trackId: String, val uri: Uri?, val album: String?)

    private val memoryArtwork = object : LruCache<ArtworkKey, TrackArtwork>(16 * 1024 * 1024) {
        override fun sizeOf(key: ArtworkKey, value: TrackArtwork): Int =
            maxOf(value.bitmap?.byteCount ?: 0, 4 * 1024)
    }
    private val missingEmbeddedCover = mutableSetOf<String>()
    private val embeddedLyrics = LruCache<String, String>(60)
    val artworkRevision = MutableStateFlow(0)
    val lyricsRevision = MutableStateFlow(0)

    suspend fun lyrics(track: Track): TrackLyrics = onDisk {
        val key = track.id.key()
        TrackLyrics(readPlaybackLyrics(track, key), preferences.getInt(key, 0))
    }

    fun cachedArtwork(track: Track): TrackArtwork? = memoryArtwork.get(track.artworkKey())

    suspend fun artwork(track: Track): Bitmap? {
        val artworkKey = track.artworkKey()
        val artwork = memoryArtwork.get(artworkKey) ?: onDisk { readArtwork(track, track.id.key(), artworkKey) }
        return artwork.bitmap
    }

    suspend fun addSidecars(track: Track, lyricsUri: Uri?, artworkUri: Uri?) {
        if (lyricsUri != null) runCatching {
            onDisk { saveLyrics(track) { writeLyrics(track.id.key(), "folder-lyrics", readText(lyricsUri)) } }
        }.rethrowCancellation()
        if (artworkUri != null) runCatching {
            onDisk {
                val key = track.id.key()
                recordWrite(track, MetadataField.Artwork) {
                    writeCover(file(key, "folder-cover"), readBytes(artworkUri, 12_000_000))
                }
                invalidateArtwork(track.id)
                artworkRevision.update { it + 1 }
            }
        }.rethrowCancellation()
    }

    suspend fun setLyrics(track: Track, uri: Uri) = onDisk {
        saveLyrics(track) {
            writeLyrics(track.id.key(), "lyrics", readText(uri))
            AtomicFile(file(track.id.key(), "bilingual-lyrics")).delete()
        }
    }

    suspend fun setLyrics(track: Track, match: LyricsMatch) = onDisk {
        val key = track.id.key()
        saveLyrics(track) {
            if (match.translation != null || match.wordTiming != null) writeEnhancedLyrics(key, match)
            else {
                writeLyrics(key, "lyrics", match.content)
                AtomicFile(file(key, "bilingual-lyrics")).delete()
            }
        }
    }

    fun setLyricsDelay(track: Track, delayMs: Int) {
        preferences.edit().putInt(track.id.key(), delayMs.coerceIn(-10_000, 10_000)).apply()
        lyricsRevision.update { it + 1 }
    }

    suspend fun setArtwork(track: Track, uri: Uri) = onDisk {
        val key = track.id.key()
        val bitmap = recordWrite(track, MetadataField.Artwork) {
            writeCover(file(key, "cover"), readBytes(uri, 12_000_000))
        }
        publishArtwork(track.artworkKey(), bitmap)
    }

    suspend fun setArtwork(track: Track, match: ArtworkMatch) {
        val bitmap = downloadArtwork(match) ?: throw IOException("No artwork for this release")
        onDisk {
            if (!track.audioAvailable()) throw IOException("Track is no longer in the library")
            val key = track.id.key()
            val artworkKey = track.artworkKey()
            val album = artworkKey.album?.takeIf { match.matchesAlbum(track) }
            recordWrite(track, MetadataField.Artwork) { writeCover(file(key, "cover"), bitmap) }
            try {
                if (album != null) recordWrite(track, MetadataField.Artwork, album) { writeCover(albumCoverFile(album), bitmap) }
            } finally {
                publishArtwork(artworkKey, bitmap, album)
            }
        }
    }

    suspend fun findLyrics(track: Track, query: String, onMatches: (List<LyricsMatch>) -> Unit) =
        lyricsProvider.search(track, query, onMatches)

    suspend fun findArtwork(track: Track, query: String) = artworkProvider.search(track, query)

    suspend fun previewArtwork(match: ArtworkMatch): Bitmap? {
        val bytes = artworkProvider.image(match, true) ?: return null
        return withContext(Dispatchers.IO) { decodeCover(bytes) }
    }

    suspend fun refreshLibraryGaps(tracks: List<Track>) {
        displayedGaps.value = null
        try {
            val available = indexTracks(tracks, lyrics = true, artwork = true)
            // Publish under the writer lock so a save during the initial scan cannot be lost.
            onDisk {
                displayedGaps.value = Result.success(MetadataGapSummary(indexedGaps(available, lyrics = true, artwork = true)))
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            displayedGaps.value = Result.failure(error)
        }
    }

    suspend fun missingMetadata(tracks: List<Track>, lyrics: Boolean = true, artwork: Boolean = true): List<MetadataGap> {
        val available = indexTracks(tracks, lyrics, artwork)
        return onDisk { indexedGaps(available, lyrics, artwork) }
    }

    private suspend fun indexTracks(tracks: List<Track>, lyrics: Boolean, artwork: Boolean): List<Track> =
        withContext(Dispatchers.IO) {
            val candidates = tracks.filter { it.playable && !it.isBundledSample }
            val existing = local.withLock { gapIndex.entries(candidates.map(Track::id)) }
            candidates.filter { track ->
                ensureActive()
                val source = track.sourceStamp() ?: return@filter false
                val album = track.albumKey()
                val cached = existing[track.id]
                if (cached == null || cached.source != source || cached.album != album ||
                    (lyrics && cached.lyrics == null) || (artwork && cached.artwork == null)) {
                    // Yield the disk lock between songs so playback and imports can use it.
                    return@filter local.withLock {
                        val latestSource = track.sourceStamp() ?: return@withLock false
                        val current = gapIndex.entries(listOf(track.id))[track.id]
                        val state = baseline(track, current, latestSource, album)
                        val key = track.id.key()
                        val checked = state.copy(
                            lyrics = state.lyrics ?: if (lyrics) readPlaybackLyrics(track, key) != null else null,
                            artwork = state.artwork ?: if (artwork) readArtwork(track, key).bitmap != null else null
                        )
                        if (checked != current) gapIndex.save(track.id, checked)
                        true
                    }
                }
                true
            }
        }

    private fun indexedGaps(tracks: List<Track>, lyrics: Boolean, artwork: Boolean): List<MetadataGap> {
        val entries = gapIndex.entries(tracks.map(Track::id))
        return tracks.mapNotNull { track ->
            val state = entries[track.id] ?: return@mapNotNull null
            val needsLyrics = lyrics && state.lyrics != true
            val needsArtwork = artwork && state.artwork != true
            if (needsLyrics || needsArtwork) MetadataGap(track, needsLyrics, needsArtwork) else null
        }
    }

    suspend fun fillMissing(
        tracks: List<Track>, lyrics: Boolean = true, artwork: Boolean = true,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): MetadataBatchResult = batches.withLock {
        val pending = missingMetadata(tracks, lyrics, artwork)
        fillMetadataBatch(pending, { fillLyrics(it, upgradeOnline = false) }, ::fillArtwork, onProgress)
    }

    fun fillAfterImport(tracks: List<Track>, lyrics: Boolean, artwork: Boolean) {
        if (tracks.isEmpty() || (!lyrics && !artwork)) return
        runningImportFills.update { it + 1 }
        importScope.launch {
            try {
                runCatching { fillMissing(tracks, lyrics, artwork) }.rethrowCancellation()
            } finally {
                runningImportFills.update { it - 1 }
            }
        }
    }

    suspend fun autoLyrics(track: Track): Boolean = fillOnPlayback(track, lyricsAttempts) {
        fillLyrics(track, upgradeOnline = true)
    }

    suspend fun autoArtwork(track: Track): Boolean = fillOnPlayback(track, artworkAttempts) {
        fillArtwork(track)
    }

    private suspend fun fillOnPlayback(
        track: Track, attempts: MutableSet<String>, fill: suspend () -> MetadataFill
    ): Boolean {
        if (!track.playable || track.isBundledSample || !attempts.add(track.id)) return false
        return try {
            fill() == MetadataFill.Added
        } catch (error: Exception) {
            attempts.remove(track.id)
            throw error
        }
    }

    private suspend fun fillLyrics(track: Track, upgradeOnline: Boolean): MetadataFill {
        val key = track.id.key()
        return lyricsLocks[key.hashCode().mod(lyricsLocks.size)].withLock {
            val current = onDisk {
                if (!track.audioAvailable() || readEnhancedLyrics(key) != null || localLyricText(track, key) != null) {
                    return@onDisk null
                }
                val online = readValidLyrics(key, "online-lyrics")
                if (online != null && !upgradeOnline) null else online.orEmpty()
            } ?: return@withLock MetadataFill.Present
            val hasSyncedLyrics = Lrc.parse(current)?.lines?.any { it.text.isNotBlank() } == true
            val match = lyricsProvider.exact(track, enhancedOnly = hasSyncedLyrics)
                ?.takeIf { current.isEmpty() || it.synced }
                ?: return@withLock MetadataFill.NotFound
            onDisk {
                if (!track.audioAvailable() || readEnhancedLyrics(key) != null || localLyricText(track, key) != null ||
                    readValidLyrics(key, "online-lyrics").orEmpty() != current
                ) {
                    return@onDisk MetadataFill.Present
                }
                saveLyrics(track) {
                    if (match.translation != null || match.wordTiming != null) writeEnhancedLyrics(key, match)
                    else writeLyrics(key, "online-lyrics", match.content)
                }
                MetadataFill.Added
            }
        }
    }

    private suspend fun fillArtwork(track: Track): MetadataFill {
        val key = track.id.key()
        val artworkKey = track.artworkKey()
        val album = artworkKey.album
        // Tracks with the same album wait for its shared artwork before starting another lookup.
        return artworkLocks[(album ?: key).hashCode().mod(artworkLocks.size)].withLock {
            if (onDisk { !track.audioAvailable() || readArtwork(track, key, artworkKey).bitmap != null }) {
                return@withLock MetadataFill.Present
            }
            val (match, bitmap) = artworkProvider.findCover(track, ::downloadArtwork)
                ?: return@withLock MetadataFill.NotFound
            onDisk {
                if (!track.audioAvailable() || readArtwork(track, key, artworkKey).bitmap != null) {
                    return@onDisk MetadataFill.Present
                }
                val sharedAlbum = album?.takeIf { match.matchesAlbum(track) }
                val cover = if (sharedAlbum == null) file(key, "online-cover") else albumCoverFile(sharedAlbum)
                recordWrite(track, MetadataField.Artwork, sharedAlbum) { writeCover(cover, bitmap) }
                publishArtwork(artworkKey, bitmap, sharedAlbum)
                MetadataFill.Added
            }
        }
    }

    private suspend fun downloadArtwork(match: ArtworkMatch): Bitmap? {
        var failure: Throwable? = null
        for (thumbnail in listOf(false, true)) {
            val result = metadataLookup {
                val bytes = artworkProvider.image(match, thumbnail) ?: return@metadataLookup null
                withContext(Dispatchers.IO) { decodeCover(bytes) }
            }
            result.getOrNull()?.let { return it }
            if (failure == null) failure = result.exceptionOrNull()
        }
        failure?.let { throw it }
        return null
    }

    suspend fun remove(track: Track) = onDisk {
        val key = track.id.key()
        gapIndex.remove(track.id)
        displayedGaps.value = displayedGaps.value?.map { summary ->
            MetadataGapSummary(summary.gaps.filterNot { it.track.id == track.id })
        }
        listOf("cover", "embedded-cover", "folder-cover", "online-cover", "lyrics", "folder-lyrics", "online-lyrics", "bilingual-lyrics").forEach {
            AtomicFile(file(key, it)).delete()
        }
        invalidateArtwork(track.id)
        embeddedLyrics.remove(key)
        missingEmbeddedCover.remove(key)
        artworkAttempts.remove(track.id)
        lyricsAttempts.remove(track.id)
        preferences.edit().remove(key).apply()
    }

    private fun readArtwork(track: Track, key: String, artworkKey: ArtworkKey = track.artworkKey()): TrackArtwork {
        memoryArtwork.get(artworkKey)?.let { return it }
        val bitmap = readCover(file(key, "cover")) ?: readCover(file(key, "embedded-cover"))
            ?: readEmbeddedCover(track, key)
            ?: readCover(file(key, "folder-cover"))
            ?: artworkKey.album?.let { readCover(albumCoverFile(it)) }
            ?: readCover(file(key, "online-cover"))
        val artwork = bitmap?.let(::TrackArtwork) ?: TrackArtwork.Missing
        memoryArtwork.put(artworkKey, artwork)
        return artwork
    }

    private fun invalidateArtwork(trackId: String, album: String? = null) {
        memoryArtwork.snapshot().keys.forEach { key ->
            if (key.trackId == trackId || (album != null && key.album == album)) memoryArtwork.remove(key)
        }
    }

    private fun publishArtwork(key: ArtworkKey, bitmap: Bitmap, sharedAlbum: String? = null) {
        invalidateArtwork(key.trackId, sharedAlbum)
        memoryArtwork.put(key, TrackArtwork(bitmap))
        artworkRevision.update { it + 1 }
    }

    private fun readPlaybackLyrics(track: Track, key: String): Lyrics? =
        readEnhancedLyrics(key) ?: (localLyricText(track, key) ?: readValidLyrics(key, "online-lyrics"))
            ?.let(playbackLyricsParser::parse)

    private fun readEnhancedLyrics(key: String): Lyrics? =
        readLyricFile(file(key, "bilingual-lyrics"))?.let { content ->
            runCatching {
                val data = org.json.JSONObject(content)
                playbackLyricsParser.parse(
                    data.getString("original"),
                    data.optString("translation").takeIf(String::isNotBlank),
                    data.optString("wordTiming").takeIf(String::isNotBlank)
                )
            }.getOrNull()
        }

    private fun writeEnhancedLyrics(key: String, match: LyricsMatch) {
        val lyrics = playbackLyricsParser.parse(match.content, match.translation, match.wordTiming)
        if (lyrics?.lines?.none { it.translation != null || it.words.isNotEmpty() } != false) {
            throw IOException("No synchronized lyrics")
        }
        val data = org.json.JSONObject().put("original", match.content)
            .put("translation", match.translation).put("wordTiming", match.wordTiming)
        write(file(key, "bilingual-lyrics")) { it.write(data.toString().toByteArray(Charsets.UTF_8)) }
    }

    private fun localLyricText(track: Track, key: String): String? {
        readValidLyrics(key, "lyrics")?.let { return it }
        val embedded = embeddedLyrics(track, key)
        if (embedded != null && Lrc.parse(embedded)?.lines?.isNotEmpty() == true) return embedded
        return readValidLyrics(key, "folder-lyrics") ?: embedded
    }

    private fun readValidLyrics(key: String, suffix: String): String? =
        readLyricFile(file(key, suffix))?.takeIf { Lrc.parse(it) != null }

    private fun saveLyrics(track: Track, write: () -> Unit) {
        recordWrite(track, MetadataField.Lyrics, write = write)
        lyricsRevision.update { it + 1 }
    }

    private fun <T> recordWrite(track: Track, field: MetadataField, sharedAlbum: String? = null, write: () -> T): T {
        val source = track.sourceStamp()
        if (source == null || track.isBundledSample) return write()
        val current = gapIndex.entries(listOf(track.id))[track.id]
        val state = baseline(track, current, source, track.albumKey())
        if (state != current) gapIndex.save(track.id, state)
        return gapIndex.recording(track.id, field, sharedAlbum, onPresent = {
            displayedGaps.value = displayedGaps.value?.map { summary ->
                summary.filled(field) { gap ->
                    gap.track.id == track.id || (sharedAlbum != null && gap.track.albumKey() == sharedAlbum)
                }
            }
        }, write = write)
    }

    private fun baseline(track: Track, current: IndexedMetadata?, source: String, album: String?): IndexedMetadata {
        if (current == null) return IndexedMetadata(source, album)
        if (current.source != source) {
            val key = track.id.key()
            AtomicFile(file(key, "embedded-cover")).delete()
            embeddedLyrics.remove(key)
            missingEmbeddedCover.remove(key)
            invalidateArtwork(track.id)
            lyricsAttempts.remove(track.id)
            artworkAttempts.remove(track.id)
            return IndexedMetadata(source, album)
        }
        return if (current.album == album) current else current.copy(album = album, artwork = null)
    }

    private fun Track.sourceStamp(): String? {
        val source = uri ?: return null
        if (source.scheme != "file") return source.toString()
        val audio = source.path?.let(::File)?.takeIf { it.isFile } ?: return null
        return "$source\n${audio.length()}\n${audio.lastModified()}"
    }

    private fun Track.audioAvailable(): Boolean {
        val source = uri ?: return false
        return source.scheme != "file" || source.path?.let { File(it).isFile } == true
    }

    private fun embeddedLyrics(track: Track, key: String): String? {
        val uri = track.uri ?: return null
        val cached = embeddedLyrics.get(key)
        if (cached != null) return cached.ifBlank { null }
        val raw = runCatching { resolver.openInputStream(uri)?.use(EmbeddedLyrics::read) }.getOrNull()
            ?.takeIf { Lrc.parse(it) != null }
        embeddedLyrics.put(key, raw.orEmpty())
        return raw
    }

    private fun readEmbeddedCover(track: Track, key: String): Bitmap? {
        val uri = track.uri ?: return null
        if (key in missingEmbeddedCover) return null
        val result = runCatching {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(appContext, uri)
                reader.embeddedPicture?.let { bytes ->
                    if (bytes.size > 12_000_000) return@let null
                    writeCover(file(key, "embedded-cover"), bytes)
                }
            } finally {
                reader.release()
            }
        }.getOrNull()
        if (result == null) missingEmbeddedCover += key
        return result
    }

    private suspend fun <T> onDisk(block: () -> T): T =
        withContext(Dispatchers.IO) { local.withLock { block() } }

    private fun writeLyrics(key: String, suffix: String, content: String) {
        if (Lrc.parse(content) == null) throw IOException("Empty lyrics")
        write(file(key, suffix)) { it.write(content.toByteArray(Charsets.UTF_8)) }
    }

    private fun readText(uri: Uri): String {
        val bytes = readBytes(uri, 1_000_000)
        if (bytes.size >= 2 && ((bytes[0] == (-1).toByte() && bytes[1] == (-2).toByte()) ||
                (bytes[0] == (-2).toByte() && bytes[1] == (-1).toByte()))) {
            return bytes.toString(Charsets.UTF_16)
        }
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            bytes.toString(charset("GB18030"))
        }
    }

    private fun readBytes(uri: Uri, limit: Int) =
        resolver.openInputStream(uri)?.use { it.readBounded(limit) } ?: throw IOException("Cannot read document")

    private fun readLyricFile(file: File): String? =
        runCatching { AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrNull()

    private fun readCover(file: File): Bitmap? =
        runCatching { AtomicFile(file).openRead().use { BitmapFactory.decodeStream(it) } }.getOrNull()

    private fun writeCover(file: File, bytes: ByteArray): Bitmap {
        val bitmap = decodeCover(bytes) ?: throw IOException("Unsupported artwork")
        writeCover(file, bitmap)
        return bitmap
    }

    private fun writeCover(file: File, bitmap: Bitmap) {
        write(file) { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, output)) throw IOException("Cannot save artwork")
        }
    }

    private fun decodeCover(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 960) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun write(file: File, content: (java.io.FileOutputStream) -> Unit) {
        val target = AtomicFile(file)
        val stream = target.startWrite()
        try {
            content(stream)
            target.finishWrite(stream)
        } catch (error: Exception) {
            target.failWrite(stream)
            throw error
        }
    }

    private fun file(key: String, suffix: String) = File(directory, "$key.$suffix")

    private fun albumCoverFile(album: String) = file(album.key(), "album-cover")

    private fun Track.artworkKey() = ArtworkKey(id, uri, albumKey())

    private fun Track.albumKey(): String? {
        val artist = albumArtist.ifBlank { this.artist }
        return if (album.isBlank() || artist == UnknownArtist) null
            else "${artist.lowercase(Locale.ROOT)}\n${album.lowercase(Locale.ROOT)}"
    }

    private fun String.key(): String = MessageDigest.getInstance("SHA-256").digest(toByteArray())
        .joinToString("") { "%02x".format(Locale.ROOT, it) }
}

internal fun <T> Result<T>.rethrowCancellation(): Result<T> = onFailure {
    if (it is kotlinx.coroutines.CancellationException) throw it
}
