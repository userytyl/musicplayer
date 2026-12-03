package com.example.musicplayer.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class WavTagsTest {
    @Test
    fun readsChineseInfoAfterAudioAndSkipsPadding() {
        val info = "INFO".toByteArray() +
            chunk("INAM", "秋夜".toByteArray(Charsets.UTF_8) + 0.toByte()) +
            chunk("IART", "歌手甲".toByteArray(charset("GB18030")) + 0.toByte()) +
            chunk("IPRD", "??".toByteArray() + 0.toByte())
        val wave = chunk("RIFF", "WAVE".toByteArray() + chunk("data", ByteArray(7)) + chunk("LIST", info))

        assertEquals(WavTags(title = "秋夜", artist = "歌手甲"), readFixture(wave))
        assertNull("??-??".usableTag())
    }

    @Test
    fun usesId3TitleAndFillsMissingArtistFromInfo() {
        val title = byteArrayOf(3) + "原始标题".toByteArray(Charsets.UTF_8)
        val frame = "TIT2".toByteArray() + byteArrayOf(0, 0, 0, title.size.toByte(), 0, 0) + title
        val tag = "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, 0, frame.size.toByte()) + frame
        val info = "INFO".toByteArray() + chunk("IART", "歌手乙".toByteArray(Charsets.UTF_8))
        val wave = chunk("RIFF", "WAVE".toByteArray() + chunk("id3 ", tag) + chunk("LIST", info))

        assertEquals(WavTags(title = "原始标题", artist = "歌手乙"), readFixture(wave))
    }

    private fun readFixture(bytes: ByteArray): WavTags? {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("wav-tags", ".wav", context.cacheDir)
        return try {
            file.writeBytes(bytes)
            WavTags.read(file)
        } finally {
            file.delete()
        }
    }

    private fun chunk(id: String, data: ByteArray): ByteArray =
        id.toByteArray(Charsets.US_ASCII) +
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(data.size).array() +
            data + ByteArray(data.size % 2)
}
