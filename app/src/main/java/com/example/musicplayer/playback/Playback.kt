package com.example.musicplayer.playback

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.musicplayer.library.Track

internal enum class QueueAddResult { Added, AlreadyQueued, Unavailable }

@UnstableApi
internal class Playback(
    private val context: Context, initial: List<Track>, private val store: QueueStore, private val onError: () -> Unit
) {
    private var tracks = initial.filter(Track::playable).associateBy(Track::id)
    private var client: MediaController? = null
    private var connection: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var showInitialQueue = store.current == null

    var track by mutableStateOf(tracks.values.firstOrNull().takeIf { showInitialQueue })
        private set
    var playing by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var position by mutableIntStateOf(0)
        private set
    var duration by mutableIntStateOf(track?.durationMs ?: 0)
        private set
    var queue by mutableStateOf(if (showInitialQueue) tracks.values.toList() else emptyList())
        private set
    var source by mutableStateOf(QueueSource.Library)
        private set
    var shuffle by mutableStateOf(store.shuffle)
        private set

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                updateQueue(player)
            }
            refreshPosition()
        }

        override fun onPlayerError(error: PlaybackException) = onError()
    }

    fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        connection = future
        future.addListener({
            if (connection === future) {
                runCatching { future.get() }.onSuccess { controller ->
                    client = controller
                    controller.addListener(listener)
                    updateQueue(controller)
                    refreshPosition()
                    ready = true
                }.onFailure { onError() }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun play(selected: Track, queue: List<Track>, source: QueueSource, positionMs: Long = 0) {
        val controller = client ?: return
        val index = queue.indexOfFirst { it.id == selected.id }
        if (index < 0) return
        showInitialQueue = false
        val sameQueue = this.source.id == source.id && this.queue.map(Track::id) == queue.map(Track::id)
        if (sameQueue && controller.mediaItemCount == queue.size) {
            controller.seekTo(index, positionMs)
        } else {
            controller.setMediaItems(queue.map { queuedMediaItem(it.id, source) }, index, positionMs)
        }
        if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
        controller.play()
    }

    fun toggle() {
        val controller = client ?: return
        val selected = track ?: return
        when {
            controller.mediaItemCount == 0 -> play(selected, queue, source)
            controller.playWhenReady && controller.playbackState != Player.STATE_ENDED -> controller.pause()
            else -> {
                if (controller.playbackState == Player.STATE_ENDED) controller.seekToDefaultPosition()
                if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                controller.play()
            }
        }
    }

    fun seek(milliseconds: Int) {
        val controller = client ?: return
        val target = milliseconds.coerceIn(0, duration.coerceAtLeast(0)).toLong()
        if (controller.mediaItemCount == 0) {
            val selected = track ?: return
            val index = queue.indexOfFirst { it.id == selected.id }.coerceAtLeast(0)
            controller.setMediaItems(queue.map { queuedMediaItem(it.id, source) }, index, target)
            controller.prepare()
        } else controller.seekTo(target)
    }

    fun skip(offset: Int) {
        val controller = client ?: return
        if (controller.mediaItemCount == 0) {
            val next = queue.getOrNull(queue.indexOfFirst { it.id == track?.id } + offset) ?: return
            play(next, queue, source)
        } else if (offset < 0 && controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        } else if (offset > 0 && controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        } else return
        if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
        controller.play()
    }

    fun toggleShuffle() {
        val controller = client ?: return
        controller.shuffleModeEnabled = !controller.shuffleModeEnabled
    }

    fun refreshPosition() {
        val controller = client ?: return
        shuffle = controller.shuffleModeEnabled
        playing = controller.playWhenReady && controller.playbackState != Player.STATE_ENDED
        position = currentPositionMs()
        val measured = controller.duration
        duration = if (measured >= 0) measured.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else track?.durationMs ?: 0
    }

    fun currentPositionMs(): Int = client?.currentPosition?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: position

    fun refreshTracks(updated: List<Track>) {
        tracks = updated.filter(Track::playable).associateBy(Track::id)
        val controller = client
        if (controller != null) updateQueue(controller)
        else {
            queue = if (showInitialQueue) tracks.values.toList() else emptyList()
            track = queue.firstOrNull { it.id == track?.id } ?: queue.firstOrNull()
        }
    }

    fun addToQueue(song: Track): QueueAddResult {
        val controller = client ?: return QueueAddResult.Unavailable
        val playable = tracks[song.id] ?: return QueueAddResult.Unavailable
        if (!controller.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return QueueAddResult.Unavailable
        val count = controller.mediaItemCount
        if ((0 until count).any { controller.getMediaItemAt(it).mediaId == song.id }) {
            return QueueAddResult.AlreadyQueued
        }
        // Before the first play, the library shown in the UI is only a preview of the default queue.
        if (count == 0) {
            controller.pause()
            setPausedQueue(listOf(playable))
        } else {
            if (controller.playbackState == Player.STATE_ENDED) controller.pause()
            controller.addMediaItem(queuedMediaItem(song.id, source))
        }
        return QueueAddResult.Added
    }

    fun remove(id: String) {
        val controller = client ?: return
        val index = (0 until controller.mediaItemCount).firstOrNull { controller.getMediaItemAt(it).mediaId == id }
        if (index != null) {
            if (index == controller.currentMediaItemIndex && index == controller.mediaItemCount - 1) {
                controller.pause()
            }
            controller.removeMediaItem(index)
        } else if (showInitialQueue) {
            setPausedQueue(queue.filterNot { it.id == id })
        }
    }

    fun clear() {
        val controller = client ?: return
        showInitialQueue = false
        if (controller.mediaItemCount == 0) {
            store.record(QueueCheckpoint(QueueSource.Library, emptyList(), null))
            updateQueue(controller)
            refreshPosition()
        } else {
            controller.pause()
            controller.clearMediaItems()
        }
    }

    private fun setPausedQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) {
            clear()
            return
        }
        val controller = client ?: return
        showInitialQueue = false
        val index = tracks.indexOfFirst { it.id == track?.id }.coerceAtLeast(0)
        controller.setMediaItems(tracks.map { queuedMediaItem(it.id, source) }, index, 0)
    }

    fun release() {
        client?.removeListener(listener)
        connection?.let(MediaController::releaseFuture)
        client = null
        connection = null
    }

    private fun updateQueue(player: Player) {
        if (player.mediaItemCount == 0) {
            source = QueueSource.Library
            queue = if (showInitialQueue) tracks.values.toList() else emptyList()
            track = queue.firstOrNull()
        } else {
            showInitialQueue = false
            source = player.currentMediaItem?.queueSource() ?: QueueSource.Library
            queue = (0 until player.mediaItemCount).mapNotNull { index ->
                tracks[player.getMediaItemAt(index).mediaId]
            }
            track = tracks[player.currentMediaItem?.mediaId]
        }
    }
}
