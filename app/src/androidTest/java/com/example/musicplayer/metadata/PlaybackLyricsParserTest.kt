package com.example.musicplayer.metadata

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackLyricsParserTest {
    private val parser = PlaybackLyricsParser()

    @Test
    fun simplifiesChineseWithoutChangingLrcTiming() {
        val lyrics = requireNotNull(parser.parse("[offset:100]\n[00:01.00][00:03.00]這裡沒有風\n[00:05.00]Hello"))

        assertEquals(
            listOf(LyricLine(900, "这里没有风"), LyricLine(2_900, "这里没有风"), LyricLine(4_900, "Hello")),
            lyrics.lines
        )
        assertEquals("这里没有风\nHello", lyrics.text)
    }

    @Test
    fun preservesJapaneseKanjiAndKana() {
        val text = "風の歌\n時間"

        assertEquals(text, parser.parse(text)?.text)
    }

    @Test
    fun pairsOriginalAndSimplifiedTranslationAtTheSameTime() {
        val lyrics = requireNotNull(parser.parse(
            "[00:01.00]風が吹く\n[00:03.00]歩いていく\n[00:05.00]夢",
            "[00:01.02]風吹過\n[00:03.00]繼續前行\n[00:09.00]這句沒有原文"
        ))

        assertEquals(
            listOf(
                LyricLine(1_000, "風が吹く", "风吹过"),
                LyricLine(3_000, "歩いていく", "继续前行"),
                LyricLine(5_000, "夢")
            ),
            lyrics.lines
        )
        assertEquals(1, lyrics.lineAt(3_300, 250))
    }

    @Test
    fun keepsWordTimingsAndUsesTranslationFromTheSameTimeline() {
        val lyrics = requireNotNull(parser.parse(
            "[00:01.00]We'll go\n[00:04.00]With you",
            "[00:01.30]我們走吧\n[00:04.00]和你一起",
            "[1300,800](1300,250,0)We'll (1550,550,0)go\n[4000,600](4000,200,0)With (4200,400,0)you"
        ))

        assertEquals("We'll go", lyrics.lines.first().text)
        assertEquals("我们走吧", lyrics.lines.first().translation)
        assertEquals(listOf(LyricWord(1300, 1550, 0, 6), LyricWord(1550, 2100, 6, 8)), lyrics.lines.first().words)
        assertEquals(-1, lyrics.lineAt(1_399, 100))
        assertEquals(0, lyrics.lineAt(1_400, 100))
    }

    @Test
    fun usesLineTimingWhenWordTimingIsMissing() {
        val lyrics = requireNotNull(parser.parse("[00:02.25]原文", wordTiming = "{invalid}"))

        assertEquals(listOf(LyricLine(2_250, "原文")), lyrics.lines)
    }
}
