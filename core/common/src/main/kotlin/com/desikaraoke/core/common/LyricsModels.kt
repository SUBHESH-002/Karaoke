package com.desikaraoke.core.common

import kotlinx.serialization.Serializable

@Serializable
data class LyricWord(
    val text: String,
    val startSec: Double,
    val endSec: Double,
    val confidence: Float = 1.0f
)

@Serializable
data class LyricLine(
    val id: String,
    val text: String,
    val startSec: Double,
    val endSec: Double,
    val words: List<LyricWord> = emptyList()
)

@Serializable
data class KaraokeLyricsDocument(
    val songId: String,
    val languageCode: String,
    val preserveDialect: Boolean = true,
    val lines: List<LyricLine> = emptyList(),
    val updatedAtMs: Long = 0L
)

/**
 * Binary-search indexed timeline for O(log N) frame lookups during karaoke playback.
 */
class IndexedLyricsTimeline(
    val lines: List<LyricLine>
) {
    data class ActivePosition(
        val lineIndex: Int,
        val wordIndex: Int,
        val line: LyricLine?,
        val nextLine: LyricLine?,
        val word: LyricWord?,
        val wordProgress: Float
    )

    fun findAt(positionSec: Double): ActivePosition {
        if (lines.isEmpty()) {
            return ActivePosition(-1, -1, null, null, null, 0f)
        }

        // Binary search for the last line with startSec <= positionSec
        var low = 0
        var high = lines.lastIndex
        var candidate = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].startSec <= positionSec) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }

        if (candidate == -1) {
            return ActivePosition(-1, -1, null, lines.firstOrNull(), null, 0f)
        }

        val line = lines[candidate]
        if (positionSec > line.endSec + 0.35) {
            // Between lines: show next line preview
            val next = lines.getOrNull(candidate + 1)
            return ActivePosition(-1, -1, null, next, null, 0f)
        }

        val next = lines.getOrNull(candidate + 1)
        val words = line.words
        if (words.isEmpty()) {
            val lineDur = (line.endSec - line.startSec).coerceAtLeast(0.05)
            val progress = ((positionSec - line.startSec) / lineDur).toFloat().coerceIn(0f, 1f)
            return ActivePosition(candidate, -1, line, next, null, progress)
        }

        var wLow = 0
        var wHigh = words.lastIndex
        var wCandidate = -1
        while (wLow <= wHigh) {
            val mid = (wLow + wHigh) ushr 1
            if (words[mid].startSec <= positionSec) {
                wCandidate = mid
                wLow = mid + 1
            } else {
                wHigh = mid - 1
            }
        }

        val activeWord = if (wCandidate >= 0 && positionSec <= words[wCandidate].endSec + 0.15) {
            words[wCandidate]
        } else {
            null
        }
        val progress = if (activeWord != null) {
            val dur = (activeWord.endSec - activeWord.startSec).coerceAtLeast(0.05)
            ((positionSec - activeWord.startSec) / dur).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

        return ActivePosition(
            lineIndex = candidate,
            wordIndex = if (activeWord != null) wCandidate else -1,
            line = line,
            nextLine = next,
            word = activeWord,
            wordProgress = progress
        )
    }
}
