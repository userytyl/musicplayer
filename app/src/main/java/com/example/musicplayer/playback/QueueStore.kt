package com.example.musicplayer.playback

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal data class QueueSource(val id: String, val name: String) {
    companion object {
        val Library = QueueSource("library", "全部歌曲")
        val Recent = QueueSource("recent", "已播歌曲")
    }
}

internal data class QueueCheckpoint(
    val source: QueueSource,
    val ids: List<String>,
    val trackId: String?,
    val position: Long = 0
) {
    fun without(id: String): QueueCheckpoint {
        val remaining = ids.filterNot { it == id }
        if (id != trackId) return copy(ids = remaining)
        return copy(ids = remaining, trackId = remaining.getOrNull(ids.indexOf(id)), position = 0)
    }
}

internal data class PlayedTrack(val id: String, val playedAt: Long)

internal data class PlaybackHistory(
    val tracks: List<PlayedTrack> = emptyList(),
    val queues: List<QueueCheckpoint> = emptyList(),
    val completedTrackIds: List<String> = emptyList()
)

internal class QueueStore(context: Context) {
    private val preferences = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    var current: QueueCheckpoint? = readQueue("current")
        private set
    private val played = MutableStateFlow(loadHistory())
    val history = played.asStateFlow()
    var shuffle: Boolean
        get() = preferences.getBoolean("shuffle", false)
        set(value) { preferences.edit().putBoolean("shuffle", value).apply() }

    fun record(queue: QueueCheckpoint?) {
        if (current == queue) return
        val old = current
        if (old != null && old.ids.isNotEmpty() && old.source != QueueSource.Recent &&
            (old.source != queue?.source || queue.ids.isEmpty()) &&
            played.value.queues.any { it.source.id == old.source.id }) {
            updateHistory(played.value.copy(queues = played.value.queues.map {
                if (it.source.id == old.source.id) old else it
            }))
        }
        current = queue
        saveCurrent()
    }

    fun trackPlayed(id: String, at: Long) {
        val last = played.value
        val queue = current?.takeUnless { it.source == QueueSource.Recent || it.trackId != id }
        val queues = if (queue == null) last.queues
        else (listOf(queue) + last.queues.filterNot { it.source.id == queue.source.id }).take(12)
        val tracks = (listOf(PlayedTrack(id, at)) + last.tracks.filterNot { it.id == id }).take(500)
        updateHistory(last.copy(tracks = tracks, queues = queues))
    }

    fun trackCompleted(id: String) {
        val last = played.value
        val completed = (listOf(id) + last.completedTrackIds.filterNot { it == id }).take(500)
        updateHistory(last.copy(completedTrackIds = completed))
    }

    fun forgetTrack(id: String) {
        current = current?.without(id)
        saveCurrent()
        val last = played.value
        updateHistory(last.copy(
            tracks = last.tracks.filterNot { it.id == id },
            queues = last.queues.map { it.without(id) }.filter { it.ids.isNotEmpty() },
            completedTrackIds = last.completedTrackIds.filterNot { it == id }
        ))
    }

    fun forgetQueue(sourceId: String) {
        updateHistory(played.value.copy(queues = played.value.queues.filterNot { it.source.id == sourceId }))
    }

    private fun loadHistory(): PlaybackHistory {
        val tracks = runCatching {
            val array = JSONArray(preferences.getString("played_tracks", "[]"))
            List(array.length()) { index ->
                val value = array.getJSONObject(index)
                PlayedTrack(value.getString("id"), value.getLong("at"))
            }
        }.getOrDefault(emptyList())
        val queues = runCatching {
            val saved = preferences.getString("played_queues", null)
            if (saved == null) listOfNotNull(readQueue("previous")?.takeIf { it.ids.isNotEmpty() })
            else {
                val array = JSONArray(saved)
                List(array.length()) { index -> array.getJSONObject(index).checkpoint() }
            }
        }.getOrDefault(emptyList())
        val completed = runCatching {
            val array = JSONArray(preferences.getString("completed_tracks", "[]"))
            List(array.length(), array::getString)
        }.getOrDefault(emptyList())
        return PlaybackHistory(tracks, queues, completed)
    }

    private fun readQueue(key: String): QueueCheckpoint? = runCatching {
        JSONObject(preferences.getString(key, null) ?: return null).checkpoint()
    }.getOrNull()

    private fun JSONObject.checkpoint(): QueueCheckpoint {
        val ids = getJSONArray("tracks")
        return QueueCheckpoint(
            QueueSource(getString("source"), getString("name")),
            List(ids.length(), ids::getString),
            if (isNull("track")) null else getString("track"),
            optLong("position").coerceAtLeast(0)
        )
    }

    private fun saveCurrent() {
        preferences.edit().putString("current", current?.json()?.toString()).apply()
    }

    private fun updateHistory(value: PlaybackHistory) {
        if (played.value == value) return
        played.value = value
        preferences.edit()
            .putString("completed_tracks", JSONArray(value.completedTrackIds).toString())
            .putString("played_queues", JSONArray(value.queues.map { it.json() }).toString())
            .putString("played_tracks", JSONArray(value.tracks.map {
                JSONObject().put("id", it.id).put("at", it.playedAt)
            }).toString())
            .apply()
    }

    private fun QueueCheckpoint.json(): JSONObject = JSONObject()
        .put("source", source.id).put("name", source.name)
        .put("tracks", JSONArray(ids)).put("track", trackId ?: JSONObject.NULL).put("position", position)
}
