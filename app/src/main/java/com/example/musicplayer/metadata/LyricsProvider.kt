package com.example.musicplayer.metadata

import com.example.musicplayer.library.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import kotlin.math.abs

internal data class LyricsMatch(
    val title: String,
    val artist: String,
    val album: String,
    val seconds: Double,
    val content: String,
    val synced: Boolean,
    val translation: String? = null,
    val wordTiming: String? = null
)

internal class LyricsProvider(
    private val netease: MetadataHttp,
    private val lrclib: MetadataHttp = MetadataHttp(1_350)
) {
    private val kugou = MetadataHttp(1_350)

    suspend fun search(
        track: Track, query: String, onMatches: (List<LyricsMatch>) -> Unit
    ): List<LyricsMatch> = lookup(track, query, automatic = false, enhancedOnly = false, onMatches)

    suspend fun exact(track: Track, enhancedOnly: Boolean): LyricsMatch? {
        if (track.knownArtist == null || track.durationMs <= 0) return null
        val matches = lookup(track, "", automatic = true, enhancedOnly = enhancedOnly)
        return matches.firstOrNull { it.synced } ?: matches.firstOrNull()
    }

    private suspend fun lookup(
        track: Track, query: String, automatic: Boolean, enhancedOnly: Boolean,
        onMatches: ((List<LyricsMatch>) -> Unit)? = null
    ): List<LyricsMatch> = coroutineScope {
        val published = mutableListOf<LyricsMatch>()
        val publishLock = Mutex()
        suspend fun publish(matches: List<LyricsMatch>) {
            if (onMatches == null || matches.isEmpty()) return
            publishLock.withLock {
                published.addAll(matches)
                onMatches(rankLyrics(track, published))
            }
        }

        val net = async {
            metadataLookup { searchNetease(track, query, automatic, enhancedOnly) { publish(listOf(it)) } }
        }
        val lrc = if (enhancedOnly) null else async {
            metadataLookup {
                searchLrclib(track, query).filter { !automatic || it.matchesTrack(track) }
            }.also { publish(it.getOrDefault(emptyList())) }
        }
        val responses = listOfNotNull(net.await(), lrc?.await())
        val matches = rankLyrics(track, responses.flatMap { it.getOrDefault(emptyList()) })
        if (!enhancedOnly && matches.none { it.synced }) {
            val fallback = metadataLookup { searchKugou(track, query) }
            fallback.getOrNull()?.let { return@coroutineScope listOf(it) + matches }
            if (automatic && matches.isEmpty()) fallback.getOrThrow()
        }
        if (matches.isEmpty()) responses.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        matches
    }

    private suspend fun searchKugou(track: Track, query: String): LyricsMatch? {
        val useTrack = query.isBlank()
        val keyword = query.trim().ifEmpty {
            val artist = track.leadArtist ?: return null
            "$artist - ${track.title}"
        }
        val client = mapOf("ver" to "1", "client" to "pc")
        val search = client + mapOf("man" to "yes", "keyword" to keyword)
        val params = if (useTrack && track.durationMs > 0) search + ("duration" to track.durationMs.toString()) else search
        val candidates = kugou.json("https://lyrics.kugou.com/search", params)
            ?.optJSONArray("candidates") ?: return null

        var downloads = 0
        var failure: Throwable? = null
        for (index in 0 until candidates.length()) {
            if (downloads == 2) break
            val item = candidates.optJSONObject(index) ?: continue
            val title = item.string("song") ?: continue
            val artist = item.string("singer") ?: continue
            val seconds = item.optLong("duration") / 1_000.0
            if (useTrack) {
                val sameTrack = if (track.durationMs > 0) {
                    matchesRecording(track, title, artist, seconds)
                } else {
                    title.metadataKey() == track.title.metadataKey() && artist.matchesCredits(track.artist)
                }
                if (!sameTrack) continue
            }
            val id = item.string("id") ?: continue
            val key = item.string("accesskey") ?: continue
            downloads++
            val request = client + mapOf("id" to id, "accesskey" to key, "fmt" to "lrc", "charset" to "utf8")
            val response = metadataLookup { kugou.json("https://lyrics.kugou.com/download", request) }
            if (failure == null) failure = response.exceptionOrNull()
            val encoded = response.getOrNull()?.string("content") ?: continue
            val content = try {
                Base64.getDecoder().decode(encoded).toString(Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                continue
            }
            if (Lrc.parse(content)?.lines?.any { it.text.isNotBlank() } == true) {
                return LyricsMatch(title, artist, "", seconds, content, synced = true)
            }
        }
        failure?.let { throw it }
        return null
    }

    private suspend fun searchLrclib(track: Track, query: String): List<LyricsMatch> {
        if (query.isNotBlank()) return searchLrclib(mapOf("q" to query.trim()))
        val title = mapOf("track_name" to track.title)
        val artist = track.knownArtist ?: return searchLrclib(title)
        val matches = searchLrclib(title + ("artist_name" to artist))
        if (matches.isNotEmpty()) return matches
        val lead = track.leadArtist?.takeUnless { it == artist }
        return searchLrclib(if (lead == null) title else title + ("artist_name" to lead))
    }

    private suspend fun searchLrclib(params: Map<String, String>): List<LyricsMatch> {
        val data = lrclib.get("https://lrclib.net/api/search", params, limit = 4_000_000) ?: return emptyList()
        val result = JSONArray(data.toString(Charsets.UTF_8))
        return (0 until result.length()).mapNotNull { result.optJSONObject(it)?.toMatch() }
    }

    private suspend fun searchNetease(
        track: Track, query: String, automatic: Boolean, enhancedOnly: Boolean,
        onMatch: suspend (LyricsMatch) -> Unit
    ): List<LyricsMatch> {
        val keyword = query.trim().ifEmpty { track.searchTerms() }
        val search = netease.json(
            "https://music.163.com/api/cloudsearch/pc",
            mapOf("s" to keyword, "type" to "1", "limit" to "10")
        ) ?: return emptyList()
        if (search.optInt("code", 200) != 200) throw IOException("NetEase Cloud Music search failed")
        val songs = search.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val candidates = (0 until songs.length()).mapNotNull { index ->
            val song = songs.optJSONObject(index) ?: return@mapNotNull null
            val id = song.optLong("id").takeIf { it > 0 } ?: return@mapNotNull null
            val name = song.string("name") ?: return@mapNotNull null
            val names = song.optJSONArray("ar") ?: return@mapNotNull null
            val songArtist = (0 until names.length()).mapNotNull { names.optJSONObject(it)?.string("name") }
                .joinToString(" / ")
            val duration = song.optLong("dt")
            val album = song.optJSONObject("al")?.optString("name").orEmpty()
            val sameRecording = matchesRecording(track, name, songArtist, duration / 1_000.0)
            if (automatic && !sameRecording) return@mapNotNull null
            SongCandidate(id, name, songArtist, album, duration, sameRecording)
        }.sortedWith(compareByDescending<SongCandidate> { it.sameRecording }
            .thenByDescending { track.album.isNotBlank() && it.album.metadataKey() == track.album.metadataKey() }
            .thenBy { abs(it.duration.toDouble() - track.durationMs) }).distinctBy(SongCandidate::id)

        val matches = mutableListOf<LyricsMatch>()
        var failure: Throwable? = null
        for (candidate in candidates.take(3)) {
            val result = metadataLookup { neteaseLyrics(candidate) }
            if (failure == null) failure = result.exceptionOrNull()
            val match = result.getOrNull() ?: continue
            if (enhancedOnly && match.translation == null && match.wordTiming == null) continue
            matches += match
            onMatch(match)
            if (automatic && match.wordTiming != null && match.translation != null &&
                (track.album.isBlank() || candidate.album.metadataKey() == track.album.metadataKey())) break
        }
        if (matches.isEmpty()) failure?.let { throw it }
        return matches
    }

    private suspend fun neteaseLyrics(candidate: SongCandidate): LyricsMatch? {
        val params = mapOf("id" to candidate.id.toString(), "lv" to "-1", "tv" to "-1")
        val current = metadataLookup {
            netease.json("https://music.163.com/api/song/lyric/v1", params + mapOf("yv" to "-1", "ytv" to "-1"))
                ?.toNeteaseMatch(candidate)
        }
        val match = current.getOrNull()
        if (match?.translation != null) return match

        val legacy = metadataLookup {
            netease.json("https://music.163.com/api/song/lyric", params)?.toNeteaseMatch(candidate)
        }
        val fallback = legacy.getOrNull()
        if (fallback?.translation != null) {
            if (fallback.wordTiming != null) return fallback
            val words = match?.wordTiming?.takeIf { raw ->
                Yrc.parse(raw)?.let { alignedTranslation(it, fallback.translation) } != null
            }
            return fallback.copy(wordTiming = words)
        }
        return match ?: fallback ?: current.getOrThrow() ?: legacy.getOrThrow()
    }

    private fun JSONObject.toNeteaseMatch(candidate: SongCandidate): LyricsMatch? {
        if (optInt("code", 200) != 200) throw IOException("NetEase Cloud Music lyrics failed")
        if (optBoolean("nolyric") || optBoolean("uncollected")) return null
        val original = optJSONObject("lrc")?.string("lyric")
        val lineLyrics = original?.let(Lrc::parse)
        val wordTiming = optJSONObject("yrc")?.string("lyric")
        val wordLyrics = wordTiming?.let(Yrc::parse)
        val content = original?.takeIf { lineLyrics != null } ?: wordLyrics?.text ?: return null
        val lineTranslation = optJSONObject("tlyric")?.string("lyric")
        val wordTranslation = optJSONObject("ytlrc")?.string("lyric")
        val translation = wordLyrics?.let {
            alignedTranslation(it, wordTranslation) ?: alignedTranslation(it, lineTranslation)
        }
        val fallbackTranslation = lineLyrics?.let { alignedTranslation(it, lineTranslation) }
        // Prefer a translated line-synced version over word timings without their translation.
        val useWords = wordLyrics != null && (translation != null || fallbackTranslation == null)
        return LyricsMatch(
            candidate.title, candidate.artist, candidate.album, candidate.duration / 1_000.0, content,
            synced = useWords || lineLyrics?.lines?.any { it.text.isNotBlank() } == true,
            translation = if (useWords) translation else fallbackTranslation,
            wordTiming = wordTiming.takeIf { useWords }
        )
    }

    private fun alignedTranslation(original: Lyrics, raw: String?): String? =
        raw?.takeIf {
            val translated = Lrc.parse(it) ?: return@takeIf false
            original.withTranslation(translated).lines.any { line ->
                line.translation?.any { character -> character in '\u3400'..'\u9FFF' } == true
            }
        }

    private suspend fun MetadataHttp.json(url: String, params: Map<String, String>): JSONObject? =
        get(url, params, limit = 1_000_000)?.let { JSONObject(it.toString(Charsets.UTF_8)) }

    private data class SongCandidate(
        val id: Long, val title: String, val artist: String, val album: String, val duration: Long,
        val sameRecording: Boolean
    )

    private fun JSONObject.toMatch(): LyricsMatch? {
        if (optBoolean("instrumental")) return null
        val timed = string("syncedLyrics")?.takeIf { Lrc.parse(it)?.lines?.any { line -> line.text.isNotBlank() } == true }
        val content = timed ?: string("plainLyrics")?.takeIf { Lrc.parse(it) != null } ?: return null
        return LyricsMatch(
            optString("trackName"), optString("artistName"), optString("albumName"),
            optDouble("duration", 0.0), content, timed != null
        )
    }

    private fun JSONObject.string(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)
}

private fun matchesRecording(track: Track, title: String, artist: String, seconds: Double): Boolean =
    title.metadataKey() == track.title.metadataKey() && artist.matchesCredits(track.artist) &&
        seconds > 0 && abs(seconds - track.durationMs / 1000.0) <= 3.0

private fun LyricsMatch.matchesTrack(track: Track): Boolean = matchesRecording(track, title, artist, seconds)

internal fun rankLyrics(track: Track, matches: List<LyricsMatch>): List<LyricsMatch> =
    matches.sortedWith(compareByDescending<LyricsMatch> { it.matchesTrack(track) }
        .thenByDescending { it.title.metadataKey() == track.title.metadataKey() && it.artist.matchesCredits(track.artist) }
        .thenByDescending { it.translation != null }
        .thenByDescending { track.album.isNotBlank() && it.album.metadataKey() == track.album.metadataKey() }
        .thenByDescending { it.synced }
        .thenByDescending { it.wordTiming != null }
        .thenBy { abs(it.seconds - track.durationMs / 1000.0) })
        .distinctBy { Triple(it.content, it.translation, it.wordTiming) }
