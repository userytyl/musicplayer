package com.example.musicplayer.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class LyricsTest {
    @Test
    fun readsRepeatedTimestampsTranslationsAndOffsets() {
        val result = requireNotNull(Lrc.parse("""
            [offset:+200]
            [00:02.05][00:04.100]第一句
            [00:02.05]翻译
            [00:05]
        """.trimIndent()))

        assertEquals(listOf(1850, 3900, 4800), result.lines.map(LyricLine::timeMs))
        assertEquals("第一句\n翻译", result.lines[0].text)
        assertEquals(-1, result.lineAt(2000, 250))
        assertEquals(0, result.lineAt(2100, 250))
        assertEquals(2, result.lineAt(5000, 0))
    }

    @Test
    fun preservesPlainLyricsAndRejectsMetadataOnly() {
        val result = requireNotNull(Lrc.parse("[ti:测试]\n一句\n下一句"))
        assertEquals(emptyList<LyricLine>(), result.lines)
        assertEquals("一句\n下一句", result.text)
        assertNull(Lrc.parse("[ti:测试]\n[ar:作者]"))
    }

    @Test
    fun readsEmbeddedId3Text() {
        val body = byteArrayOf(3) + "chi".toByteArray() + byteArrayOf(0) + "本地歌词".toByteArray()
        val frame = "USLT".toByteArray() + byteArrayOf(0, 0, 0, body.size.toByte(), 0, 0) + body
        val tag = "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0, 0, 0, frame.size.toByte()) + frame

        assertEquals("本地歌词", EmbeddedLyrics.read(ByteArrayInputStream(tag)))
    }
}
