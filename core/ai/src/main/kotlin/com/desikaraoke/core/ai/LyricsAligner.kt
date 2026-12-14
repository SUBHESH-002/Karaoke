package com.desikaraoke.core.ai

import com.desikaraoke.core.common.LyricLine
import com.desikaraoke.core.common.LyricWord
import com.desikaraoke.core.media.WavUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

/**
 * Aligns lyric text lines & words against the isolated vocal track's voice-activity energy envelope,
 * streaming the WAV file in small chunks to avoid heap spikes on long tracks.
 */
class LyricsAligner {

    data class VoicedRegion(val startSec: Double, val endSec: Double)

    suspend fun alignLinesToVocals(
        rawLyricsText: String,
        vocalsWav: File,
        fallbackDurationSec: Double
    ): List<LyricLine> = withContext(Dispatchers.Default) {
        val textLines = rawLyricsText
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (textLines.isEmpty()) return@withContext emptyList()

        val regions = if (vocalsWav.exists()) {
            detectVoicedRegions(vocalsWav)
        } else {
            emptyList()
        }

        val totalDur = if (vocalsWav.exists()) {
            runCatching { WavUtils.readWavInfo(vocalsWav).durationSec }.getOrDefault(fallbackDurationSec)
        } else fallbackDurationSec.coerceAtLeast(10.0)

        alignTextLinesToRegions(textLines, regions, totalDur)
    }

    fun alignTextLinesToRegions(
        textLines: List<String>,
        regions: List<VoicedRegion>,
        totalDurationSec: Double
    ): List<LyricLine> {
        if (textLines.isEmpty()) return emptyList()

        val usableRegions = if (regions.isNotEmpty()) {
            regions
        } else {
            val startOffset = (totalDurationSec * 0.05).coerceAtMost(2.0)
            val endOffset = (totalDurationSec - 0.5).coerceAtLeast(startOffset + 2.0)
            listOf(VoicedRegion(startOffset, endOffset))
        }

        val totalRegionDuration = usableRegions.sumOf { (it.endSec - it.startSec).coerceAtLeast(0.4) }
        val totalChars = textLines.sumOf { it.length.coerceAtLeast(1) }.toDouble()

        val mappedLines = mutableListOf<LyricLine>()
        var cumulativeRegionCursor = 0.0

        textLines.forEachIndexed { idx, lineText ->
            val lineWeight = (lineText.length.coerceAtLeast(1) / totalChars) * totalRegionDuration
            val startMap = mapCompressedTimeToAudio(cumulativeRegionCursor, usableRegions)
            val endMap = mapCompressedTimeToAudio(
                (cumulativeRegionCursor + lineWeight).coerceAtMost(totalRegionDuration),
                usableRegions
            ).coerceAtLeast(startMap + 0.5)

            mappedLines += buildTimedLine(
                id = "line_$idx",
                text = lineText,
                startSec = startMap,
                endSec = endMap
            )
            cumulativeRegionCursor += lineWeight
        }

        return mappedLines
    }

    fun buildTimedLine(id: String, text: String, startSec: Double, endSec: Double): LyricLine {
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) {
            return LyricLine(id = id, text = text, startSec = startSec, endSec = endSec, words = emptyList())
        }

        val totalSpan = (endSec - startSec).coerceAtLeast(0.2 * tokens.size)
        val totalWeight = tokens.sumOf { it.length.coerceAtLeast(1) }.toDouble()

        var cursor = startSec
        val words = tokens.map { word ->
            val share = (word.length.coerceAtLeast(1) / totalWeight) * totalSpan
            val wStart = cursor
            val wEnd = (cursor + share).coerceAtLeast(wStart + 0.08)
            cursor = wEnd
            LyricWord(
                text = word,
                startSec = wStart,
                endSec = wEnd
            )
        }
        return LyricLine(
            id = id,
            text = text,
            startSec = words.first().startSec,
            endSec = words.last().endSec,
            words = words
        )
    }

    fun detectVoicedRegions(vocalsWav: File): List<VoicedRegion> {
        val info = WavUtils.readWavInfo(vocalsWav)
        val windowFrames = (info.sampleRate * 0.05).toInt().coerceAtLeast(1) // 50 ms
        val inBuf = FloatArray(windowFrames * info.channels)
        val energies = ArrayList<Float>((info.totalFrames / windowFrames).toInt().coerceAtLeast(16))
        var maxRms = 0f

        WavUtils.openWavFrameReader(vocalsWav).use { reader ->
            while (true) {
                val read = reader.readFrames(inBuf, windowFrames)
                if (read <= 0) break
                var sumSq = 0.0
                for (f in 0 until read) {
                    var mono = 0f
                    for (c in 0 until info.channels) {
                        mono += inBuf[f * info.channels + c]
                    }
                    mono /= info.channels
                    sumSq += mono * mono
                }
                val rms = sqrt(sumSq / read).toFloat()
                energies += rms
                if (rms > maxRms) maxRms = rms
            }
        }

        if (energies.isEmpty()) return emptyList()

        val threshold = (maxRms * 0.14f).coerceAtLeast(0.012f)
        val rawRegions = mutableListOf<VoicedRegion>()
        var activeStart = -1

        for (f in energies.indices) {
            val isVoiced = energies[f] >= threshold
            if (isVoiced && activeStart == -1) {
                activeStart = f
            } else if (!isVoiced && activeStart != -1) {
                val s = activeStart * 0.05
                val e = f * 0.05
                if (e - s >= 0.35) rawRegions += VoicedRegion(s, e)
                activeStart = -1
            }
        }
        if (activeStart != -1) {
            val s = activeStart * 0.05
            val e = energies.size * 0.05
            if (e - s >= 0.35) rawRegions += VoicedRegion(s, e)
        }

        val merged = mutableListOf<VoicedRegion>()
        for (r in rawRegions) {
            val last = merged.lastOrNull()
            if (last != null && r.startSec - last.endSec < 0.8) {
                merged[merged.lastIndex] = VoicedRegion(last.startSec, r.endSec)
            } else {
                merged += r
            }
        }
        return merged
    }

    private fun mapCompressedTimeToAudio(
        compressedSec: Double,
        regions: List<VoicedRegion>
    ): Double {
        var remaining = compressedSec
        for (r in regions) {
            val dur = (r.endSec - r.startSec).coerceAtLeast(0.4)
            if (remaining <= dur) {
                return r.startSec + remaining
            }
            remaining -= dur
        }
        return regions.last().endSec
    }
}
