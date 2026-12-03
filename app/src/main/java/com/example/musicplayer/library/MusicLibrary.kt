package com.example.musicplayer.library

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.musicplayer.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

internal data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val fileName: String,
    val durationMs: Int,
    val art: Int,
    val uri: Uri? = null,
    val album: String = "",
    val albumArtist: String = "",
    val albumTagsRead: Boolean = true,
    val legacySource: Uri? = null,
    val sourceKey: String? = null
) {
    val playable: Boolean get() = uri != null
    val isBundledSample: Boolean get() = bundledTracks.any { (track, _) -> track.id == id }
}

internal const val UnknownArtist = "未知歌手"
private const val UntitledAudio = "未命名音频"

internal data class Playlist(val id: String, val name: String, val tracks: List<String> = emptyList())

private val bundledTracks = listOf(
    Track("morning", "晨雾", "本地音乐 · 试听曲", "晨雾.wav", 14000, 0) to R.raw.morning,
    Track("sea", "沿海公路", "本地音乐 · 试听曲", "沿海公路.wav", 16000, 1) to R.raw.coast,
    Track("night", "深夜电台", "本地音乐 · 试听曲", "深夜电台.wav", 12000, 2) to R.raw.night
)

internal const val FavoritesId = "favorites"

internal class MusicLibrary(context: Context) {
    private val preferences = context.getSharedPreferences("music_library", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val resources = context.resources
    private val audio = PrivateAudio(context)
    private val writes = Mutex()

    fun loadTracks(): List<Track> = preferences.readArray("tracks").objects().map { item ->
        val legacy = item.optString("uri").takeIf(String::isNotBlank)?.let(Uri::parse)
        val id = item.optString("id").ifBlank { requireNotNull(legacy).toString() }
        val local = audio.file(id).takeIf { it.isFile && it.length() > 0 }
        Track(
            id, item.getString("title"), item.getString("artist"),
            item.getString("fileName"), item.optInt("durationMs"), item.optInt("art"), local?.let(Uri::fromFile),
            album = item.optString("album"), albumArtist = item.optString("albumArtist"),
            albumTagsRead = item.optBoolean("albumTagsRead", item.has("album")),
            legacySource = legacy,
            sourceKey = item.optString("sourceKey").takeIf(String::isNotBlank) ?: legacy?.let(PrivateAudio::sourceKey)
        )
    }

    fun loadPlaylists(): List<Playlist> {
        if (!preferences.contains("playlists")) {
            return listOf(
                Playlist(FavoritesId, "我喜欢"),
                Playlist("demo-commute", "通勤路上", listOf("sea", "morning")),
                Playlist("demo-night", "夜间收听", listOf("night"))
            )
        }
        return preferences.readArray("playlists").objects().map { item ->
            val ids = item.getJSONArray("tracks")
            Playlist(item.getString("id"), item.getString("name"), List(ids.length(), ids::getString))
        }
    }

    fun savePlaylists(playlists: List<Playlist>) {
        preferences.edit().putString("playlists", playlists.json()).apply()
    }

    private fun saveTracks(
        tracks: List<Track>,
        playlists: List<Playlist>? = null,
        bundledTracksAdded: Boolean = false,
        wavTagsRefreshed: Boolean = false
    ) {
        val entries = tracks.map { track ->
            JSONObject().put("id", track.id).put("sourceKey", track.sourceKey)
                .put("uri", track.legacySource?.toString()).put("title", track.title)
                .put("artist", track.artist).put("fileName", track.fileName)
                .put("durationMs", track.durationMs).put("art", track.art)
                .put("album", track.album).put("albumArtist", track.albumArtist)
                .put("albumTagsRead", track.albumTagsRead)
        }
        val edit = preferences.edit().putString("tracks", JSONArray(entries).toString())
        if (playlists != null) edit.putString("playlists", playlists.json())
        if (bundledTracksAdded) edit.putBoolean("bundled_tracks_added", true).remove("removed_samples")
        if (wavTagsRefreshed) edit.putBoolean("wav_tags_refreshed", true)
        check(edit.commit()) {
            "Cannot save audio library"
        }
    }

    suspend fun addBundledTracks() = onDisk {
        if (preferences.getBoolean("bundled_tracks_added", false)) return@onDisk
        val tracks = loadTracks()
        val excludedIds = preferences.getStringSet("removed_samples", emptySet()).orEmpty() + tracks.map(Track::id)
        val added = bundledTracks.filterNot { (track, _) -> track.id in excludedIds }.map { (track, resource) ->
            val file = audio.copy(track.id) { resources.openRawResource(resource) }
            track.copy(uri = Uri.fromFile(file))
        }
        saveTracks(tracks + added, bundledTracksAdded = true)
    }

    suspend fun importTrack(source: Uri): ImportedTrack = onDisk {
        val key = PrivateAudio.sourceKey(source)
        val tracks = loadTracks()
        val existing = tracks.firstOrNull { it.sourceKey == key }
        if (existing?.playable == true) return@onDisk ImportedTrack(existing, added = false)
        val name = resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?: existing?.fileName ?: UntitledAudio
        val id = existing?.id ?: "local-$key"
        val track = readTrack(id, key, name, audio.copy(id, source))
        saveTracks(listOf(track) + tracks.filterNot { it.id == id })
        ImportedTrack(track, added = true)
    }

    suspend fun migrateAudio(): Int = onDisk {
        val tracks = loadTracks()
        val refreshWavTags = !preferences.getBoolean("wav_tags_refreshed", false)
        audio.removeUnindexed(tracks.mapTo(hashSetOf(), Track::id))
        val migrated = tracks.map { track ->
            val isWav = track.fileName.endsWith(".wav", ignoreCase = true)
            val source = track.legacySource
            if (source == null) {
                if (refreshWavTags && isWav && track.sourceKey != null && track.playable) {
                    return@map track.refreshTags(audio.file(track.id))
                }
                return@map track
            }
            try {
                val file = audio.copy(track.id, source)
                if (track.albumTagsRead && !isWav) track.copy(uri = Uri.fromFile(file), legacySource = null)
                else track.refreshTags(file)
            } catch (_: IOException) {
                track
            } catch (_: SecurityException) {
                track
            } catch (_: IllegalArgumentException) {
                track
            }
        }
        if (migrated != tracks || refreshWavTags) saveTracks(migrated, wavTagsRefreshed = refreshWavTags)
        migrated.count { !it.playable }
    }

    suspend fun removeTrack(trackId: String): Boolean = onDisk {
        val tracks = loadTracks()
        if (tracks.none { it.id == trackId } || !audio.delete(trackId)) return@onDisk false
        saveTracks(tracks.filterNot { it.id == trackId }, loadPlaylists().map {
            it.copy(tracks = it.tracks - trackId)
        })
        true
    }

    private suspend fun <T> onDisk(action: () -> T): T =
        withContext(Dispatchers.IO) { writes.withLock { action() } }

    private fun Track.refreshTags(file: File): Track {
        val updated = readTrack(id, sourceKey, fileName, file)
        return updated.copy(art = art, durationMs = updated.durationMs.takeIf { it > 0 } ?: durationMs)
    }

    private fun readTrack(id: String, sourceKey: String?, name: String, file: File): Track {
        val nameParts = name.substringBeforeLast('.').split(" - ", limit = 2)
        val fileTitle = nameParts.last().usableTag() ?: UntitledAudio
        val fileArtist = if (nameParts.size == 2) nameParts.first().usableTag() else null
        val wav = WavTags.read(file)
        var title = wav?.title ?: fileTitle
        var artist = wav?.artist ?: fileArtist ?: UnknownArtist
        var duration = 0
        var album = wav?.album.orEmpty()
        var albumArtist = wav?.albumArtist.orEmpty()
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(file.absolutePath)
            title = wav?.title ?: metadata.text(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: fileTitle
            artist = wav?.artist ?: metadata.text(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: fileArtist ?: UnknownArtist
            album = wav?.album ?: metadata.text(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            albumArtist = wav?.albumArtist ?: metadata.text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).orEmpty()
            duration = metadata.text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
        } catch (_: RuntimeException) {
            // Files without readable metadata still use their display names.
        } finally {
            metadata.release()
        }
        return Track(
            id, title, artist, name, duration, (name.hashCode() and Int.MAX_VALUE) % 3, Uri.fromFile(file),
            album = album, albumArtist = albumArtist, sourceKey = sourceKey
        )
    }

    private fun android.content.SharedPreferences.readArray(key: String) =
        JSONArray(getString(key, "[]") ?: "[]")

    private fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)

    private fun List<Playlist>.json() = JSONArray(map {
        JSONObject().put("id", it.id).put("name", it.name).put("tracks", JSONArray(it.tracks))
    }).toString()

    private fun MediaMetadataRetriever.text(key: Int): String? =
        extractMetadata(key)?.usableTag()
}

internal data class ImportedTrack(val track: Track, val added: Boolean)
