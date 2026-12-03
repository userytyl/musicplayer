package com.example.musicplayer.metadata

import com.example.musicplayer.library.Track
import com.example.musicplayer.library.UnknownArtist
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs

internal data class ArtworkMatch(
    val id: String, val album: String, val artist: String, val date: String = "",
    val title: String = "", val source: String = "MusicBrainz", val durationMs: Int = 0,
    val imageUrl: String? = null
)

internal class ArtworkProvider(
    private val netease: MetadataHttp,
    private val qqMusic: MetadataHttp = MetadataHttp(400),
    private val neteaseImages: MetadataHttp = MetadataHttp(150)
) {
    private val musicBrainz = MetadataHttp(1_050)
    private val archive = MetadataHttp(300)
    private val qqImages = MetadataHttp(150)

    suspend fun search(track: Track, query: String): List<ArtworkMatch> =
        lookup(track, query) { it.takeIf(List<ArtworkMatch>::isNotEmpty) }.orEmpty()

    suspend fun <T : Any> findCover(track: Track, download: suspend (ArtworkMatch) -> T?): Pair<ArtworkMatch, T>? {
        val attempted = mutableSetOf<String>()
        return lookup(track, "") { ranked ->
            var failure: Throwable? = null
            for (match in ranked.asSequence().filter { it.id !in attempted }.take(3)) {
                attempted += match.id
                val image = metadataLookup { download(match) }
                image.getOrNull()?.let { return@lookup match to it }
                if (failure == null) failure = image.exceptionOrNull()
            }
            failure?.let { throw it }
            null
        }
    }

    private suspend fun <T : Any> lookup(
        track: Track, query: String, select: suspend (List<ArtworkMatch>) -> T?
    ): T? {
        var failure: Throwable? = null
        suspend fun visit(results: List<Result<List<ArtworkMatch>>>): T? {
            val matches = results.flatMap { result ->
                if (failure == null) failure = result.exceptionOrNull()
                result.getOrDefault(emptyList())
            }
            if (matches.isEmpty()) return null
            val result = metadataLookup { select(rankArtwork(track, matches)) }
            if (failure == null) failure = result.exceptionOrNull()
            return result.getOrNull()
        }

        val albumArtist = track.albumArtist.ifBlank { track.leadArtist.orEmpty() }
        val keywords = if (query.isNotBlank()) listOf(query.trim()) else buildList {
            add(track.searchTerms())
            if (track.album.isNotBlank()) add("${track.album} $albumArtist".trim())
            add(track.title.trim())
        }
        for (keyword in keywords.filter(String::isNotBlank).distinct()) {
            visit(domesticMatches(keyword))?.let { return it }
        }
        visit(listOf(metadataLookup { internationalMatches(track, query) }))?.let { return it }
        failure?.let { throw it }
        return null
    }

    private suspend fun internationalMatches(track: Track, query: String = ""): List<ArtworkMatch> {
        val artist = track.albumArtist.ifBlank { track.artist }
        val releaseQuery = when {
            query.isNotBlank() -> {
                val parts = query.trim().split(" / ", limit = 2)
                "release:${literal(parts.first())}" +
                    if (parts.size == 2 && parts.last().isNotBlank()) " AND artist:${literal(parts.last())}" else ""
            }
            track.album.isNotBlank() -> "release:${literal(track.album)}" +
                if (artist != UnknownArtist) " AND artist:${literal(artist)}" else ""
            else -> return fromRecording(track)
        }
        val releases = request("release", releaseQuery)?.optJSONArray("releases") ?: return emptyList()
        val title = query.trim().substringBefore(" / ").ifBlank { track.album }
        return releases.matches(artist).sortedByDescending { it.album.equals(title, true) }
    }

    suspend fun image(match: ArtworkMatch, thumbnail: Boolean): ByteArray? {
        val size = if (thumbnail) 250 else 500
        match.imageUrl?.let { url ->
            return neteaseImages.get(url, mapOf("param" to "${size}y$size"), limit = 4_000_000)
        }
        if (match.source == "QQ音乐") {
            val id = match.id.removePrefix("qq:")
            val qqSize = if (thumbnail) 150 else 500
            return qqImages.get(
                "https://y.gtimg.cn/music/photo_new/T002R${qqSize}x${qqSize}M000$id.jpg", limit = 4_000_000
            )
        }
        return archive.get("https://coverartarchive.org/release/${match.id}/front-$size", limit = 4_000_000)
    }

    private suspend fun domesticMatches(keyword: String): List<Result<List<ArtworkMatch>>> = coroutineScope {
        val qq = async { metadataLookup { searchQq(keyword) } }
        val net = async { metadataLookup { searchNetease(keyword) } }
        listOf(qq.await(), net.await())
    }

    private suspend fun searchQq(keyword: String): List<ArtworkMatch> {
        val response = qqMusic.get(
            "https://c.y.qq.com/soso/fcgi-bin/client_search_cp",
            mapOf("w" to keyword, "p" to "1", "n" to "12", "format" to "json")
        )?.let { JSONObject(it.toString(Charsets.UTF_8)) } ?: return emptyList()
        if (response.optInt("code", -1) != 0) throw IOException("QQ Music search failed")
        return response.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list").objects().mapNotNull { song ->
            val albumId = song.optString("albummid")
            val title = song.optString("songname")
            if (!QqAlbumId.matches(albumId) || title.isBlank()) return@mapNotNull null
            ArtworkMatch(
                id = "qq:$albumId", album = song.optString("albumname"),
                artist = song.optJSONArray("singer").artists(), title = title, source = "QQ音乐",
                durationMs = song.optInt("interval").coerceIn(0, Int.MAX_VALUE / 1_000) * 1_000
            )
        }
    }

    private suspend fun searchNetease(keyword: String): List<ArtworkMatch> {
        val response = netease.get(
            "https://music.163.com/api/cloudsearch/pc",
            mapOf("s" to keyword, "type" to "1", "limit" to "12")
        )?.let { JSONObject(it.toString(Charsets.UTF_8)) } ?: return emptyList()
        if (response.optInt("code", -1) != 200) throw IOException("NetEase Cloud Music search failed")
        return response.optJSONObject("result")?.optJSONArray("songs").objects().mapNotNull { song ->
            val album = song.optJSONObject("al") ?: return@mapNotNull null
            val url = album.optString("picUrl").replaceFirst("http://", "https://")
            val title = song.optString("name")
            if (!NeteaseImage.matches(url) || title.isBlank()) return@mapNotNull null
            ArtworkMatch(
                id = "netease:${album.optLong("id")}:${url.substringAfterLast('/')}",
                album = album.optString("name"), artist = song.optJSONArray("ar").artists(),
                title = title, source = "网易云音乐", durationMs = song.optInt("dt"), imageUrl = url
            )
        }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

    private fun JSONArray?.artists(): String =
        objects().mapNotNull { it.optString("name").takeIf(String::isNotBlank) }.joinToString(" / ")

    private suspend fun fromRecording(track: Track): List<ArtworkMatch> {
        val query = "recording:${literal(track.title)}" +
            if (track.artist != UnknownArtist) " AND artist:${literal(track.artist)}" else ""
        val recordings = request("recording", query)?.optJSONArray("recordings") ?: return emptyList()
        return (0 until recordings.length()).flatMap { index ->
            val recording = recordings.getJSONObject(index)
            val artist = recording.artist().ifBlank { track.artist }
            recording.optJSONArray("releases")?.matches(artist).orEmpty().map {
                it.copy(title = recording.optString("title"), durationMs = recording.optInt("length"))
            }
        }
    }

    private suspend fun request(entity: String, query: String): JSONObject? =
        musicBrainz.get("https://musicbrainz.org/ws/2/$entity", mapOf("query" to query, "fmt" to "json", "limit" to "8"))
            ?.let { JSONObject(it.toString(Charsets.UTF_8)) }

    private fun JSONArray.matches(fallbackArtist: String): List<ArtworkMatch> =
        (0 until length()).mapNotNull { index ->
            val release = getJSONObject(index)
            val id = release.optString("id")
            if (!ReleaseId.matches(id)) null else ArtworkMatch(
                id, release.optString("title"), release.artist().ifBlank { fallbackArtist }, release.optString("date")
            )
        }

    private fun JSONObject.artist(): String {
        val credits = optJSONArray("artist-credit") ?: return ""
        return (0 until credits.length()).joinToString("") { index ->
            val credit = credits.optJSONObject(index) ?: return@joinToString ""
            credit.optString("name").ifBlank { credit.optJSONObject("artist")?.optString("name").orEmpty() } +
                credit.optString("joinphrase")
        }.trim()
    }

    private fun literal(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private companion object {
        val QqAlbumId = Regex("[a-zA-Z0-9]{8,20}")
        val NeteaseImage = Regex("""https://[a-zA-Z0-9-]+\.music\.126\.net/[a-zA-Z0-9_=/.-]+""")
        val ReleaseId = Regex("[a-fA-F0-9-]{36}")
    }
}

internal fun rankArtwork(track: Track, matches: List<ArtworkMatch>): List<ArtworkMatch> =
    matches.sortedWith(compareByDescending<ArtworkMatch> { it.matchesAlbum(track) }
        .thenByDescending { it.relevance(track) }
        .thenBy { it.durationDifference(track) })
        .distinctBy(ArtworkMatch::id)

internal fun ArtworkMatch.matchesAlbum(track: Track): Boolean {
    val albumKey = track.album.metadataKey()
    val albumArtist = track.albumArtist.ifBlank { track.knownArtist.orEmpty() }
    return albumKey.isNotEmpty() && album.metadataKey() == albumKey && artist.matchesCredits(albumArtist)
}

private fun ArtworkMatch.relevance(track: Track): Int {
    val artistMatch = track.knownArtist?.let {
        if (artist.matchesCredits(it)) 2 else artist.similarity(it)
    } ?: 0
    return 6 * title.similarity(track.title) + 3 * album.similarity(track.album) + 2 * artistMatch
}

private fun String.similarity(other: String): Int {
    val first = metadataKey()
    val second = other.metadataKey()
    return when {
        first.isEmpty() || second.isEmpty() -> 0
        first == second -> 2
        minOf(first.length, second.length) >= 2 && (first.contains(second) || second.contains(first)) -> 1
        else -> 0
    }
}

private fun ArtworkMatch.durationDifference(track: Track): Long =
    if (track.durationMs > 0 && durationMs > 0) abs(track.durationMs.toLong() - durationMs) else Long.MAX_VALUE
