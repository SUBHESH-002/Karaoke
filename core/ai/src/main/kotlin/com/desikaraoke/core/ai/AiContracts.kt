package com.desikaraoke.core.ai

import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.LyricLine
import java.io.File

data class SeparationResult(
    val vocals: File,
    val instrumental: File,
    val engineUsed: String
)

interface VocalSeparator {
    suspend fun separate(
        input: File,
        outputDirectory: File,
        onProgress: (Float) -> Unit
    ): SeparationResult
}

data class TranscriptionSegment(
    val startSec: Double,
    val endSec: Double,
    val text: String
)

data class TranscriptionResult(
    val lines: List<LyricLine>,
    val engineUsed: String,
    val isDraftPlaceholder: Boolean
)

interface LyricsTranscriber {
    suspend fun transcribe(
        vocalsWav: File,
        language: KaraokeLanguage,
        modelId: String?,
        onProgress: (Float) -> Unit
    ): TranscriptionResult
}
