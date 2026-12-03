package com.example.musicplayer.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.R
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.TrackMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MusicArtworkTest {
    @Test
    fun reopeningPageUsesCachedCoverInFirstComposition() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cover = File.createTempFile("page-cover-", ".png", context.cacheDir)
        val track = Track(
            cover.name, "Cover test", "Artist", "morning.wav", 0, 0,
            Uri.parse("android.resource://${context.packageName}/${R.raw.morning}")
        )
        val repository = TrackMetadata(context)
        val pageOpen = mutableStateOf(true)
        val firstBitmaps = Channel<Bitmap?>(Channel.UNLIMITED)
        val displayedBitmap = CompletableDeferred<Bitmap>()
        val pageClosed = CompletableDeferred<Unit>()

        try {
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            cover.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            runBlocking { TrackMetadata(context).setArtwork(track, Uri.fromFile(cover)) }

            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalTrackMetadata provides repository) {
                            if (pageOpen.value) {
                                val artwork = rememberTrackArtwork(track)
                                TrackCover(track, Modifier.size(48.dp), 8.dp, artwork = artwork)
                                DisposableEffect(Unit) {
                                    firstBitmaps.trySend(artwork?.bitmap)
                                    onDispose { pageClosed.complete(Unit) }
                                }
                                SideEffect { artwork?.bitmap?.let { displayedBitmap.complete(it) } }
                            }
                        }
                    }
                }

                runBlocking {
                    withTimeout(10_000) {
                        assertNull(firstBitmaps.receive())
                        val loadedBitmap = displayedBitmap.await()
                        scenario.onActivity { pageOpen.value = false }
                        pageClosed.await()
                        scenario.onActivity { pageOpen.value = true }
                        assertSame(loadedBitmap, firstBitmaps.receive())
                    }
                }
            }
        } finally {
            runBlocking { repository.remove(track) }
            cover.delete()
        }
    }
}
