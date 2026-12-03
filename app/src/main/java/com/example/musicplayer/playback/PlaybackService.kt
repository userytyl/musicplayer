package com.example.musicplayer.playback

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.musicplayer.MainActivity
import com.example.musicplayer.MusicPlayerApplication
import com.example.musicplayer.R
import com.example.musicplayer.playback.effects.AudioEffectsRenderersFactory
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@UnstableApi
internal class PlaybackService : MediaSessionService() {
    private val app get() = application as MusicPlayerApplication
    private lateinit var player: ExoPlayer
    private val library get() = app.library
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val currentTrackId = MutableStateFlow<String?>(null)
    private var lastPlayedId: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val checkpointLoop = object : Runnable {
        override fun run() {
            checkpoint()
            handler.postDelayed(this, 3_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val effects = app.audioEffects.settings
        val renderers = AudioEffectsRenderersFactory(this) { effects.value.activePreset }
        player = ExoPlayer.Builder(this, renderers).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            shuffleModeEnabled = app.queues.shuffle
        }
        restoreQueue()
        player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    recordCompletedTrack(oldPosition.mediaItem?.mediaId)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) recordCompletedTrack(player.currentMediaItem?.mediaId)
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) app.queues.shuffle = player.shuffleModeEnabled
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) currentTrackId.value = player.currentMediaItem?.mediaId
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAYBACK_STATE_CHANGED)) {
                    checkpoint()
                }
                val id = player.currentMediaItem?.mediaId
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) lastPlayedId = null
                if (player.isPlaying && id != null && id != lastPlayedId) {
                    lastPlayedId = id
                    app.queues.trackPlayed(id, System.currentTimeMillis())
                }
            }
        })
        session = MediaSession.Builder(this, player).setSessionActivity(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        ).setCallback(Callbacks()).build()
        handler.postDelayed(checkpointLoop, 3_000)
        currentTrackId.value = player.currentMediaItem?.mediaId
        observeArtwork()
    }

    private fun recordCompletedTrack(id: String?) {
        if (id != null && id == lastPlayedId) app.queues.trackCompleted(id)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session.takeIf { controllerInfo.packageName == packageName || controllerInfo.isTrusted }

    override fun onDestroy() {
        handler.removeCallbacks(checkpointLoop)
        checkpoint()
        scope.cancel()
        session?.release()
        player.release()
        session = null
        super.onDestroy()
    }

    private fun restoreQueue() {
        val saved = app.queues.current ?: return
        if (saved.ids.isEmpty()) return
        val tracks = library.loadTracks().filter { it.playable }.associateBy { it.id }
        val items = saved.ids.mapNotNull { tracks[it]?.playableItem(saved.source) }
        if (items.isEmpty()) {
            app.queues.record(null)
            return
        }
        val restoredIndex = items.indexOfFirst { it.mediaId == saved.trackId }
        player.setMediaItems(items, restoredIndex.coerceAtLeast(0), if (restoredIndex >= 0) saved.position else 0)
    }

    private fun checkpoint() {
        val item = player.currentMediaItem
        if (item == null) {
            if (app.queues.current != null) app.queues.record(QueueCheckpoint(QueueSource.Library, emptyList(), null))
            return
        }
        val ids = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
        val position = if (player.playbackState == Player.STATE_ENDED) 0 else player.currentPosition.coerceAtLeast(0)
        app.queues.record(QueueCheckpoint(item.queueSource(), ids, item.mediaId, position))
    }

    private fun observeArtwork() {
        scope.launch {
            currentTrackId.combine(app.metadata.artworkRevision) { id, _ -> id }
                .collectLatest { id ->
                    if (id == null) return@collectLatest
                    val track = library.loadTracks().firstOrNull { it.id == id } ?: return@collectLatest
                    val bitmap = runCatching { app.metadata.artwork(track) }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                    val bytes = withContext(Dispatchers.Default) {
                        val source = bitmap ?: Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also {
                            getDrawable(R.drawable.media_artwork)?.apply {
                                setBounds(0, 0, 192, 192)
                                draw(Canvas(it))
                            }
                        }
                        val scale = minOf(1f, 320f / maxOf(source.width, source.height))
                        val thumbnail = if (scale == 1f) source else Bitmap.createScaledBitmap(source,
                            (source.width * scale).toInt().coerceAtLeast(1), (source.height * scale).toInt().coerceAtLeast(1), true)
                        ByteArrayOutputStream().use {
                            thumbnail.compress(Bitmap.CompressFormat.JPEG, 82, it)
                            it.toByteArray()
                        }
                    }
                    val item = player.currentMediaItem?.takeIf { it.mediaId == id } ?: return@collectLatest
                    val metadata = item.mediaMetadata.buildUpon().setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()
                    player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(metadata).build())
                }
        }
    }

    private inner class Callbacks : MediaSession.Callback {
        override fun onConnectAsync(
            session: MediaSession, controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.ConnectionResult> {
            val commands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
            if (controller.packageName != packageName) commands.remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
            return Futures.immediateFuture(MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailablePlayerCommands(commands.build()).build())
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            if (controller.packageName != packageName) return Futures.immediateFailedFuture(SecurityException())
            checkpoint()
            val tracks = library.loadTracks().filter { it.playable }.associateBy { it.id }
            val resolved = mediaItems.mapNotNull { item -> tracks[item.mediaId]?.playableItem(item.queueSource()) }
            return if (resolved.size == mediaItems.size) Futures.immediateFuture(resolved)
            else Futures.immediateFailedFuture(IllegalArgumentException("Track is no longer in the library"))
        }
    }
}
