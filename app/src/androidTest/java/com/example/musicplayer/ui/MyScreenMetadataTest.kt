package com.example.musicplayer.ui

import android.app.UiAutomation
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.MetadataGap
import com.example.musicplayer.metadata.MetadataGapSummary
import com.example.musicplayer.settings.PlayerSettings
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MyScreenMetadataTest {
    @Test
    fun listsEachMissingFieldAndUpdatesWhenMetadataIsFilled() {
        val missingArtwork = Track("cover", "Cover Test", "Artist A", "a.wav", 0, 0)
        val missingLyrics = Track("lyrics", "Lyrics Test", "Artist B", "b.wav", 0, 1)
        val gaps = mutableStateOf(
            listOf(MetadataGap(missingArtwork, lyrics = false, artwork = true),
                MetadataGap(missingLyrics, lyrics = true, artwork = false))
        )
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MusicPlayerTheme(darkTheme = false) {
                        MyScreen(
                            settings = PlayerSettings(), songs = 2, playlists = 0, favorites = 0, batchStatus = null,
                            fillingImports = false, missingMetadata = Result.success(MetadataGapSummary(gaps.value)), modifier = Modifier,
                            onSettings = {}, onFavorites = {}, onImport = {}, onFill = {}
                        )
                    }
                }
            }

            automation.scrollToText("Cover Test")
            assertTrue(automation.rootInActiveWindow.hasVisibleText("缺封面"))
            automation.scrollToText("Lyrics Test")
            assertTrue(automation.rootInActiveWindow.hasVisibleText("缺歌词"))

            scenario.onActivity { gaps.value = emptyList() }
            automation.scrollToText("已导入歌曲的封面和歌词都已齐全")
            assertTrue(!automation.rootInActiveWindow.hasVisibleText("Lyrics Test"))
        }
    }

    private fun UiAutomation.scrollToText(text: String) {
        repeat(8) {
            waitForIdle(250, 3_000)
            val root = rootInActiveWindow ?: return@repeat
            if (root.hasVisibleText(text)) return
            val scroll = root.nodes().firstOrNull { it.isScrollable } ?: return@repeat
            val down = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
            if (down in scroll.actionList) scroll.performAction(down.id)
            else scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        }
        val root = rootInActiveWindow
        val visible = root?.nodes()?.filter { it.isVisibleToUser }?.mapNotNull { it.text }?.toList()
        fail("No visible text: $text (window ${root?.packageName}, text: $visible)")
    }

    private fun AccessibilityNodeInfo.hasVisibleText(text: String): Boolean =
        nodes().any { it.isVisibleToUser && it.text?.toString() == text }

    private fun AccessibilityNodeInfo.nodes(): Sequence<AccessibilityNodeInfo> = sequence {
        yield(this@nodes)
        for (index in 0 until childCount) {
            getChild(index)?.let { yieldAll(it.nodes()) }
        }
    }
}
