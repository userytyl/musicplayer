package com.example.musicplayer.metadata

internal object Yrc {
    private val lineHeader = Regex("""^\[(\d+),\d+]""")
    private val wordHeader = Regex("""\((\d+),(\d+),\d+\)""")

    fun parse(raw: String): Lyrics? {
        val lines = raw.lineSequence().mapNotNull(::parseLine)
            .distinctBy(LyricLine::timeMs).sortedBy(LyricLine::timeMs).toList()
        if (lines.none { it.words.size > 1 }) return null
        return Lyrics(lines, lines.joinToString("\n", transform = LyricLine::text))
    }

    private fun parseLine(line: String): LyricLine? {
        val trimmed = line.trimStart()
        val header = lineHeader.find(trimmed) ?: return null
        val startMs = header.groupValues[1].toIntOrNull() ?: return null
        val body = trimmed.substring(header.range.last + 1)
        val markers = wordHeader.findAll(body).toList()
        if (markers.isEmpty()) return LyricLine(startMs, body.trim())

        val text = StringBuilder(body.substring(0, markers.first().range.first))
        val words = markers.mapIndexedNotNull { index, marker ->
            val start = text.length
            val next = markers.getOrNull(index + 1)?.range?.first ?: body.length
            text.append(body, marker.range.last + 1, next)
            val startTime = marker.groupValues[1].toIntOrNull() ?: return@mapIndexedNotNull null
            val length = marker.groupValues[2].toIntOrNull() ?: return@mapIndexedNotNull null
            if (text.length == start || length > Int.MAX_VALUE - startTime) return@mapIndexedNotNull null
            LyricWord(startTime, startTime + length, start, text.length)
        }
        return LyricLine(startMs, text.toString(), words = words)
    }
}
