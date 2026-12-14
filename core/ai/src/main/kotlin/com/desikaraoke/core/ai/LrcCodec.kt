package com.desikaraoke.core.ai

import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.KaraokeLyricsDocument
import com.desikaraoke.core.common.LyricLine
import com.desikaraoke.core.common.LyricWord
import java.util.Locale
import kotlin.math.floor

/**
 * Parses and exports Standard LRC, Enhanced LRC (word-level <mm:ss.xx> tags), and plain TXT.
 */
object LrcCodec {

    private val lineTimestampRegex = Regex("^\\[(\\d{2}):(\\d{2})\\.(\\d{2,3})](.*)$")
    private val wordTagRegex = Regex("<(\\d{2}):(\\d{2})\\.(\\d{2,3})>([^<]+)")

    fun toPlainText(lines: List<LyricLine>): String {
        return lines.joinToString("\n") { it.text.trim() }
    }

    fun toEnhancedLrc(document: KaraokeLyricsDocument): String {
        val sb = StringBuilder()
        sb.appendLine("[la:${document.languageCode}]")
        sb.appendLine("[re:DesiKaraoke AI]")
        document.lines.forEach { line ->
            val lineTs = formatTimestamp(line.startSec)
            if (line.words.isEmpty()) {
                sb.appendLine("[$lineTs]${line.text}")
            } else {
                val wordsPart = line.words.joinToString(" ") { w ->
                    "<${formatTimestamp(w.startSec)}>${w.text}"
                }
                sb.appendLine("[$lineTs]$wordsPart")
            }
        }
        return sb.toString()
    }

    fun toStandardLrc(lines: List<LyricLine>): String {
        return lines.joinToString("\n") { line ->
            "[${formatTimestamp(line.startSec)}]${line.text}"
        }
    }

    fun parseLrc(songId: String, lrcContent: String): KaraokeLyricsDocument {
        val parsedLines = mutableListOf<LyricLine>()
        var languageCode = KaraokeLanguage.HINDI_DEVANAGARI.code

        val rawLines = lrcContent.lines()
        rawLines.forEachIndexed { idx, raw ->
            val trimmed = raw.trim()
            if (trimmed.startsWith("[la:", ignoreCase = true) && trimmed.endsWith("]")) {
                languageCode = trimmed.substring(4, trimmed.length - 1).trim()
                return@forEachIndexed
            }
            val match = lineTimestampRegex.matchEntire(trimmed) ?: return@forEachIndexed
            val startSec = parseTimestamp(match.groupValues[1], match.groupValues[2], match.groupValues[3])
            val body = match.groupValues[4].trim()

            val wordMatches = wordTagRegex.findAll(body).toList()
            if (wordMatches.isNotEmpty()) {
                val words = wordMatches.mapIndexed { wIdx, wm ->
                    val wStart = parseTimestamp(wm.groupValues[1], wm.groupValues[2], wm.groupValues[3])
                    val nextStart = wordMatches.getOrNull(wIdx + 1)?.let { next ->
                        parseTimestamp(next.groupValues[1], next.groupValues[2], next.groupValues[3])
                    } ?: (wStart + 0.45)
                    LyricWord(
                        text = wm.groupValues[4].trim(),
                        startSec = wStart,
                        endSec = nextStart.coerceAtLeast(wStart + 0.1)
                    )
                }
                parsedLines += LyricLine(
                    id = "lrc_$idx",
                    text = words.joinToString(" ") { it.text },
                    startSec = startSec,
                    endSec = words.last().endSec,
                    words = words
                )
            } else if (body.isNotBlank()) {
                parsedLines += LyricLine(
                    id = "lrc_$idx",
                    text = body,
                    startSec = startSec,
                    endSec = startSec + 3.0,
                    words = emptyList()
                )
            }
        }

        // Refine line endSec using next line's startSec when no word tags existed
        val refined = parsedLines.mapIndexed { idx, line ->
            val nextStart = parsedLines.getOrNull(idx + 1)?.startSec
            val endSec = if (line.words.isNotEmpty()) {
                line.words.last().endSec
            } else if (nextStart != null && nextStart > line.startSec) {
                (nextStart - 0.1).coerceAtLeast(line.startSec + 0.4)
            } else {
                line.endSec
            }
            line.copy(endSec = endSec)
        }

        return KaraokeLyricsDocument(
            songId = songId,
            languageCode = languageCode,
            lines = refined,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun formatTimestamp(seconds: Double): String {
        val safe = seconds.coerceAtLeast(0.0)
        val mins = floor(safe / 60.0).toInt()
        val secs = floor(safe % 60.0).toInt()
        val hundredths = ((safe - floor(safe)) * 100.0).toInt().coerceIn(0, 99)
        return String.format(Locale.US, "%02d:%02d.%02d", mins, secs, hundredths)
    }

    private fun parseTimestamp(mm: String, ss: String, frac: String): Double {
        val minutes = mm.toDoubleOrNull() ?: 0.0
        val seconds = ss.toDoubleOrNull() ?: 0.0
        val fractional = if (frac.length == 3) {
            (frac.toDoubleOrNull() ?: 0.0) / 1000.0
        } else {
            (frac.toDoubleOrNull() ?: 0.0) / 100.0
        }
        return minutes * 60.0 + seconds + fractional
    }
}
