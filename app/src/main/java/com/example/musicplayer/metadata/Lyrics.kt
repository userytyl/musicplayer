package com.example.musicplayer.metadata

import android.icu.text.Transliterator
import kotlin.math.abs

internal data class LyricLine(
    val timeMs: Int,
    val text: String,
    val translation: String? = null,
    val words: List<LyricWord> = emptyList()
)

internal data class LyricWord(val startMs: Int, val endMs: Int, val start: Int, val end: Int)

internal data class Lyrics(val lines: List<LyricLine>, val text: String) {
    fun lineAt(positionMs: Int, delayMs: Int): Int {
        val index = lines.binarySearchBy(positionMs - delayMs, selector = LyricLine::timeMs)
        return if (index >= 0) index else -index - 2
    }
}

internal class PlaybackLyricsParser {
    private val simplified by lazy { Transliterator.getInstance("Traditional-Simplified") }
    private val japaneseKana = Regex("[ぁ-ゖァ-ヺㇰ-ㇿｦ-ﾝ]")

    fun parse(raw: String, translation: String? = null, wordTiming: String? = null): Lyrics? {
        val text = if (japaneseKana.containsMatchIn(raw)) raw else simplified.transliterate(raw)
        val original = wordTiming?.let {
            Yrc.parse(if (japaneseKana.containsMatchIn(it)) it else simplified.transliterate(it))
        } ?: Lrc.parse(text) ?: return null
        val translated = translation?.let { Lrc.parse(simplified.transliterate(it)) } ?: return original
        return original.withTranslation(translated)
    }
}

internal fun Lyrics.withTranslation(translated: Lyrics): Lyrics {
    val translatedLines = translated.lines.filter { it.text.isNotBlank() }
    if (lines.isEmpty() || translatedLines.isEmpty()) return this
    // A slightly different rounding of the same timestamp must not move a translation to the next lyric.
    val byOriginalTime = translatedLines.mapNotNull { line ->
        val index = lines.binarySearchBy(line.timeMs, selector = LyricLine::timeMs)
        val nearest = if (index >= 0) lines[index] else {
            listOfNotNull(lines.getOrNull(-index - 2), lines.getOrNull(-index - 1))
                .minByOrNull { abs(it.timeMs - line.timeMs) }
        }
        nearest?.takeIf { it.text.isNotBlank() && abs(it.timeMs - line.timeMs) <= 200 && it.text != line.text }
            ?.let { it.timeMs to line }
    }.groupBy({ it.first }, { it.second })
    return copy(lines = lines.map { line ->
        val translation = byOriginalTime[line.timeMs]?.minByOrNull { abs(it.timeMs - line.timeMs) }?.text
        line.copy(translation = translation)
    })
}

internal object Lrc {
    private val timestamp = Regex("""\[(\d{1,4}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val leadingTimestamps = Regex("""^(?:\[\d{1,4}:\d{1,2}(?:[.:]\d{1,3})?])+""")
    private val tag = Regex("""^\[[a-zA-Z]+:.*]$""")
    private val offset = Regex("""(?im)^\s*\[offset:([+-]?\d+)]""")

    fun parse(raw: String): Lyrics? {
        val input = raw.removePrefix("\uFEFF").trim()
        val shift = offset.find(input)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(-600_000, 600_000) ?: 0
        val timed = mutableListOf<LyricLine>()
        val plain = mutableListOf<String>()
        input.lineSequence().map(String::trim).forEach { line ->
            val prefix = leadingTimestamps.find(line)?.value
            val text = if (prefix == null) line else line.removePrefix(prefix).trim()
            if (prefix != null) {
                timestamp.findAll(prefix).forEach { stamp ->
                    val (minutes, seconds, fraction) = stamp.destructured
                    val ms = minutes.toInt() * 60_000 + seconds.toInt() * 1_000 + fraction.padEnd(3, '0').toInt()
                    timed += LyricLine((ms - shift).coerceAtLeast(0), text)
                }
            }
            if (!tag.matches(line)) plain += text
        }
        val text = plain.joinToString("\n").trim()
        if (text.isEmpty()) return null
        return Lyrics(timed.sortedBy(LyricLine::timeMs).groupBy(LyricLine::timeMs).map { (time, lines) ->
            LyricLine(time, lines.map(LyricLine::text).distinct().joinToString("\n").trim())
        }, text)
    }
}
