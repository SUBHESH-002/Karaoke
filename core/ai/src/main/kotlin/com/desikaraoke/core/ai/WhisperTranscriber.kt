package com.desikaraoke.core.ai

import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.LyricLine
import com.desikaraoke.core.media.WavUtils
import com.desikaraoke.core.storage.ModelStorage
import com.desikaraoke.nativewhisper.WhisperNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class NativeWhisperSegment(
    val startSec: Double,
    val endSec: Double,
    val text: String
)

/**
 * Transcribes isolated vocals via whisper.cpp JNI when compiled & model checkpoint is downloaded,
 * and falls back to voiced-region lyric slot generation when running without downloaded Whisper weights.
 */
class WhisperTranscriber(
    private val modelStorage: ModelStorage,
    private val languageCorrector: BhojpuriLanguageCorrector,
    private val aligner: LyricsAligner
) : LyricsTranscriber {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribe(
        vocalsWav: File,
        language: KaraokeLanguage,
        modelId: String?,
        onProgress: (Float) -> Unit
    ): TranscriptionResult = withContext(Dispatchers.Default) {
        onProgress(0.1f)
        val audio = WavUtils.readWav(vocalsWav)
        val pcm16k = WavUtils.resampleInterleaved(
            input = audio.samples,
            inputSampleRate = audio.sampleRate,
            inputChannels = audio.channels,
            targetSampleRate = 16000,
            targetChannels = 1
        )
        onProgress(0.25f)

        val candidateFilenames = listOfNotNull(
            when (modelId) {
                "whisper-tiny-q5" -> "ggml-tiny-q5_1.bin"
                "whisper-base-q5" -> "ggml-base-q5_1.bin"
                "whisper-small-q5" -> "ggml-small-q5_1.bin"
                else -> null
            },
            "ggml-base-q5_1.bin",
            "ggml-tiny-q5_1.bin",
            "ggml-small-q5_1.bin"
        ).distinct()

        val modelFile = candidateFilenames
            .map { modelStorage.modelFile("transcription", it) }
            .firstOrNull { it.exists() && it.length() > 1024L }

        if (WhisperNative.isWhisperCompiled() && modelFile != null) {
            val ctx = WhisperNative.initContext(modelFile.absolutePath)
            if (ctx != 0L) {
                try {
                    val prompt = languageCorrector.buildWhisperInitialPrompt(language)
                    val rawJson = WhisperNative.transcribePcm16k(
                        contextPtr = ctx,
                        pcm16kMono = pcm16k,
                        languageCode = language.whisperCode,
                        initialPrompt = prompt,
                        threads = 4
                    )
                    onProgress(0.85f)
                    val segments = runCatching {
                        json.decodeFromString<List<NativeWhisperSegment>>(rawJson)
                    }.getOrDefault(emptyList())

                    if (segments.isNotEmpty()) {
                        val lines = segments.mapIndexedNotNull { idx, seg ->
                            val clean = seg.text.trim()
                            if (clean.isBlank()) null
                            else aligner.buildTimedLine(
                                id = "whisper_$idx",
                                text = clean,
                                startSec = seg.startSec,
                                endSec = seg.endSec
                            )
                        }
                        onProgress(1f)
                        return@withContext TranscriptionResult(
                            lines = lines,
                            engineUsed = "whisper.cpp (${modelFile.name})",
                            isDraftPlaceholder = false
                        )
                    }
                } finally {
                    WhisperNative.freeContext(ctx)
                }
            }
        }

        // Offline VAD-guided draft segments (ready for pasting/editing lyrics)
        val regions = aligner.detectVoicedRegions(vocalsWav)
        onProgress(0.85f)
        val draftLines = if (regions.isNotEmpty()) {
            regions.mapIndexed { idx, region ->
                val placeholderText = when (language) {
                    KaraokeLanguage.HINDI_DEVANAGARI -> "पंक्ति ${idx + 1} (बोल संपादित करें)"
                    KaraokeLanguage.BHOJPURI_DEVANAGARI -> "बोल ${idx + 1} (संपादित करीं)"
                    else -> "Verse line ${idx + 1} (tap or paste lyrics)"
                }
                aligner.buildTimedLine(
                    id = "vad_$idx",
                    text = placeholderText,
                    startSec = region.startSec,
                    endSec = region.endSec
                )
            }
        } else {
            listOf(
                aligner.buildTimedLine(
                    id = "vad_0",
                    text = "Paste or type lyrics in the Editor",
                    startSec = 0.5,
                    endSec = audio.durationSec.coerceAtLeast(4.0)
                )
            )
        }
        onProgress(1f)
        TranscriptionResult(
            lines = draftLines,
            engineUsed = if (modelFile == null) {
                "VAD Segmenter (download Whisper model for automatic ASR)"
            } else {
                "VAD Segmenter (native whisper.cpp binary not compiled yet)"
            },
            isDraftPlaceholder = true
        )
    }
}
