package com.example.musicplayer

import android.app.Application
import com.example.musicplayer.library.MusicLibrary
import com.example.musicplayer.metadata.TrackMetadata
import com.example.musicplayer.playback.QueueStore
import com.example.musicplayer.settings.AudioEffectsStore

internal class MusicPlayerApplication : Application() {
    val metadata by lazy { TrackMetadata(this) }
    val queues by lazy { QueueStore(this) }
    val library by lazy { MusicLibrary(this) }
    val audioEffects by lazy { AudioEffectsStore(this) }
}
