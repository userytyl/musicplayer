package com.example.musicplayer.metadata

import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

private const val MaxTagSize = 4 * 1024 * 1024

internal object EmbeddedLyrics {
    fun read(source: InputStream): String? {
        val stream = DataInputStream(source.buffered())
        stream.mark(8)
        val signature = stream.readBytesExactly(8)
        stream.reset()
        return when {
            signature.startsWith("ID3") -> readId3(stream)
            signature.startsWith("fLaC") -> readFlac(stream)
            integer(signature, 4, false) == 0x66747970 -> readM4a(stream)
            else -> null
        }
    }

    private fun readId3(input: DataInputStream): String? {
        val header = input.readBytesExactly(10)
        if (header.size != 10) return null
        val version = header[3].toInt()
        if (version !in 3..4) return null
        val size = integer(header, 6, true)
        if (size !in 1..MaxTagSize) return null
        val original = input.readBytesExactly(size)
        val flags = header[5].toInt()
        val content = if (version == 3 && (flags and 0x80) != 0) deunsynchronize(original) else original
        var position = if ((flags and 0x40) == 0 || content.size < 4) 0
        else integer(content, 0, version == 4) + if (version == 3) 4 else 0
        if (position < 0) return null
        var plain: String? = null
        while (position <= content.size - 10) {
            val name = String(content, position, 4, Charsets.US_ASCII)
            val length = integer(content, position + 4, version == 4)
            val format = content[position + 9].toInt()
            position += 10
            if (length <= 0 || length > content.size - position) break
            val unsupported = if (version == 4) format and 0x4D else format and 0xE0
            if (unsupported == 0 && (name == "USLT" || name == "SYLT")) {
                val data = content.copyOfRange(position, position + length)
                val body = if (version == 4 && ((flags and 0x80) != 0 || (format and 2) != 0)) {
                    deunsynchronize(data)
                } else data
                if (name == "SYLT") synchronizedText(body)?.let { return it }
                else if (plain == null) plain = unsynchronizedText(body)
            }
            position += length
        }
        return plain
    }

    private fun unsynchronizedText(bytes: ByteArray): String? {
        if (bytes.size < 5) return null
        val encoding = encoding(bytes[0]) ?: return null
        val start = terminator(bytes, 4, encoding) + encoding.width
        return if (start < bytes.size) decode(bytes, start, bytes.size, encoding, 4).trimEnd('\u0000') else null
    }

    private fun synchronizedText(bytes: ByteArray): String? {
        if (bytes.size < 8 || bytes[4].toInt() != 2) return null
        val encoding = encoding(bytes[0]) ?: return null
        var start = terminator(bytes, 6, encoding) + encoding.width
        val lines = mutableListOf<String>()
        while (start < bytes.size) {
            val end = terminator(bytes, start, encoding)
            val stamp = end + encoding.width
            if (stamp > bytes.size - 4) break
            val time = integer(bytes, stamp, false)
            if (time >= 0) {
                val text = decode(bytes, start, end, encoding, 6).trim()
                val sec = (time / 1000 % 60).toString().padStart(2, '0')
                val ms = (time % 1000).toString().padStart(3, '0')
                if (text.isNotEmpty()) lines += "[${time / 60000}:$sec.$ms]$text"
            }
            start = stamp + 4
        }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private fun readFlac(input: DataInputStream): String? {
        input.skipBytesExactly(4)
        do {
            val block = input.read()
            if (block < 0) return null
            val size = (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
            if ((block and 0x7F) == 4 && size in 8..MaxTagSize) {
                val data = ByteBuffer.wrap(input.readBytesExactly(size)).order(ByteOrder.LITTLE_ENDIAN)
                if (data.remaining() < 8) return null
                val vendorSize = data.int
                if (vendorSize !in 0..(data.remaining() - 4)) return null
                data.position(data.position() + vendorSize)
                val count = data.int
                var plain: String? = null
                repeat(count.coerceIn(0, data.remaining() / 4)) {
                    if (data.remaining() < 4) return plain
                    val length = data.int
                    if (length !in 0..data.remaining()) return plain
                    val entry = ByteArray(length).also { data.get(it) }.toString(Charsets.UTF_8)
                    val field = entry.substringBefore('=').uppercase()
                    if (field == "SYNCEDLYRICS") return entry.substringAfter('=', "")
                    if (field == "LYRICS" || field == "UNSYNCEDLYRICS") plain = entry.substringAfter('=', "")
                }
                return plain
            }
            input.skipBytesExactly(size)
        } while ((block and 0x80) == 0)
        return null
    }

    private fun readM4a(input: DataInputStream): String? {
        val movie = findAtom(input, Long.MAX_VALUE, 0x6D6F6F76) ?: return null // moov
        val userData = findAtom(input, movie, 0x75647461) ?: return null // udta
        val metadata = findAtom(input, userData, 0x6D657461) ?: return null // meta
        if (metadata < 4) return null
        input.skipBytesExactly(4)
        val items = findAtom(input, metadata - 4, 0x696C7374) ?: return null // ilst
        val lyrics = findAtom(input, items, 0xA96C7972.toInt()) ?: return null // ©lyr
        val data = findAtom(input, lyrics, 0x64617461) ?: return null
        if (data !in 9L..MaxTagSize.toLong()) return null
        val type = input.readInt() and 0xFFFFFF
        input.readInt() // locale
        return when (type) {
            1 -> input.readBytesExactly(data.toInt() - 8).toString(Charsets.UTF_8)
            2 -> input.readBytesExactly(data.toInt() - 8).toString(Charsets.UTF_16BE)
            else -> return null
        }.trimEnd('\u0000')
    }

    private fun findAtom(input: DataInputStream, available: Long, target: Int): Long? {
        var remaining = available
        while (remaining >= 8) {
            val size = input.readInt().toLong() and 0xFFFFFFFFL
            val name = input.readInt()
            val headerSize = if (size == 1L) 16 else 8
            if (remaining < headerSize) return null
            val total = if (size == 1L) input.readLong() else size
            if (total < headerSize || total > remaining) return null
            val payload = total - headerSize
            if (name == target) return payload
            var toSkip = payload
            while (toSkip > 0) {
                val chunk = minOf(toSkip, Int.MAX_VALUE.toLong()).toInt()
                input.skipBytesExactly(chunk)
                toSkip -= chunk
            }
            remaining -= total
        }
        return null
    }

    private fun ByteArray.startsWith(value: String): Boolean =
        size >= value.length && String(this, 0, value.length, Charsets.US_ASCII) == value

    private fun DataInputStream.readBytesExactly(size: Int): ByteArray =
        ByteArray(size).also { readFully(it) }

    private fun DataInputStream.skipBytesExactly(size: Int) {
        if (skipBytes(size) != size) throw java.io.EOFException()
    }

    private fun integer(bytes: ByteArray, start: Int, syncSafe: Boolean): Int {
        val width = if (syncSafe) 7 else 8
        val mask = if (syncSafe) 127 else 255
        return (start until start + 4).fold(0) { number, index -> (number shl width) or (bytes[index].toInt() and mask) }
    }

    private fun deunsynchronize(bytes: ByteArray): ByteArray {
        val result = ByteArray(bytes.size)
        var written = 0
        var i = 0
        while (i < bytes.size) {
            val value = bytes[i++]
            result[written++] = value
            if (value.toInt() == -1 && i < bytes.size && bytes[i].toInt() == 0) i++
        }
        return result.copyOf(written)
    }

    private data class Encoding(val charset: Charset, val width: Int = 1)

    private fun encoding(value: Byte): Encoding? = when (value.toInt()) {
        0 -> Encoding(Charsets.ISO_8859_1)
        1 -> Encoding(Charsets.UTF_16, 2)
        2 -> Encoding(Charsets.UTF_16BE, 2)
        3 -> Encoding(Charsets.UTF_8)
        else -> null
    }

    private fun terminator(bytes: ByteArray, start: Int, encoding: Encoding): Int {
        var i = start
        while (i <= bytes.size - encoding.width) {
            if (bytes[i].toInt() == 0 && (encoding.width == 1 || bytes[i + 1].toInt() == 0)) return i
            i += encoding.width
        }
        return bytes.size
    }

    private fun decode(bytes: ByteArray, start: Int, end: Int, encoding: Encoding, descriptor: Int): String {
        val hasBom = end - start >= 2 && (bytes[start].toInt() and 0xFF) in 0xFE..0xFF &&
            (bytes[start + 1].toInt() and 0xFF) in 0xFE..0xFF
        val littleEndian = bytes.getOrNull(descriptor)?.toInt() == -1 && bytes.getOrNull(descriptor + 1)?.toInt() == -2
        val charset = if (encoding.charset == Charsets.UTF_16 && !hasBom && littleEndian) Charsets.UTF_16LE else encoding.charset
        return String(bytes, start, end - start, charset)
    }
}
