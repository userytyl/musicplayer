package com.example.musicplayer.library

import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.Id3Decoder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

internal data class WavTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null
) {
    companion object {
        fun read(file: File): WavTags? = try {
            RandomAccessFile(file, "r").use { input ->
                if (input.length() < 12 || input.readFourCc() != "RIFF") return@use null
                val end = minOf(input.readChunkSize() + 8, input.length())
                if (input.readFourCc() != "WAVE" || end < 12) return@use null

                val info = mutableMapOf<String, String>()
                var id3: WavTags? = null
                input.forEachChunk(end) { name, size ->
                    when (name) {
                        "LIST" -> if (size >= 4 && input.readFourCc() == "INFO") {
                            val listEnd = input.filePointer + size - 4
                            input.forEachChunk(listEnd) { tag, length ->
                                if (tag in InfoFields && length in 1..16_384) {
                                    val bytes = input.readBytes(length.toInt())
                                    decodeInfo(bytes)?.let { info.putIfAbsent(tag, it) }
                                }
                            }
                        }
                        "id3 ", "ID3 " -> if (id3 == null && size in 10..MaxId3Size) {
                            id3 = readId3(input.readBytes(size.toInt()))
                        }
                    }
                }
                WavTags(id3?.title ?: info["INAM"], id3?.artist ?: info["IART"], id3?.album ?: info["IPRD"], id3?.albumArtist)
            }
        } catch (_: IOException) {
            null
        }

        @OptIn(UnstableApi::class)
        private fun readId3(bytes: ByteArray): WavTags? = try {
            val metadata = Id3Decoder { _, first, _, _, _ -> first == 'T'.code }.decode(bytes, bytes.size)
            metadata?.let {
                val builder = MediaMetadata.Builder()
                for (index in 0 until it.length()) it[index].populateMediaMetadata(builder)
                val tags = builder.build()
                WavTags(
                    tags.title?.toString()?.usableTag(), tags.artist?.toString()?.usableTag(),
                    tags.albumTitle?.toString()?.usableTag(), tags.albumArtist?.toString()?.usableTag()
                )
            }
        } catch (_: RuntimeException) {
            null
        }

        private fun decodeInfo(bytes: ByteArray): String? {
            if ((bytes.getOrNull(0) == 0xFF.toByte() && bytes.getOrNull(1) == 0xFE.toByte()) ||
                (bytes.getOrNull(0) == 0xFE.toByte() && bytes.getOrNull(1) == 0xFF.toByte())) {
                return bytes.toString(Charsets.UTF_16).trimEnd('\u0000').usableTag()
            }
            val end = bytes.indexOf(0).takeIf { it >= 0 } ?: bytes.size
            val text = decode(bytes, end, Charsets.UTF_8)
                ?: decode(bytes, end, charset("GB18030"))
                ?: String(bytes, 0, end, charset("windows-1252"))
            return text.removePrefix("\uFEFF").usableTag()
        }

        private fun decode(bytes: ByteArray, end: Int, charset: java.nio.charset.Charset): String? = try {
            charset.newDecoder().decode(ByteBuffer.wrap(bytes, 0, end)).toString()
        } catch (_: CharacterCodingException) {
            null
        }

        private val InfoFields = setOf("INAM", "IART", "IPRD")
        private const val MaxId3Size = 8L * 1024 * 1024
    }
}

private inline fun RandomAccessFile.forEachChunk(end: Long, read: (String, Long) -> Unit) {
    while (end - filePointer >= 8) {
        val name = readFourCc()
        val bytes = readChunkSize()
        val next = filePointer + bytes
        if (next > end) return
        read(name, bytes)
        seek(next + (bytes and 1L))
    }
}

private fun RandomAccessFile.readBytes(count: Int): ByteArray = ByteArray(count).also { readFully(it) }
private fun RandomAccessFile.readFourCc(): String = readBytes(4).toString(Charsets.US_ASCII)
private fun RandomAccessFile.readChunkSize(): Long = Integer.toUnsignedLong(Integer.reverseBytes(readInt()))

internal fun String.usableTag(): String? = trim().takeIf { value ->
    value.isNotEmpty() && !(value.any { it in "?？�" } &&
        value.all { it in "?？�-–—" || it.isWhitespace() })
}
