package com.desikaraoke.core.ai

import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.LyricLine
import com.desikaraoke.core.media.WavUtils
import com.desikaraoke.core.storage.ModelStorage
import com.desikaraoke.nativewhisper.WhisperNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.coroutines.coroutineContext

@Serializable
private data class NativeWhisperSegment(
    val startSec: Double,
    val endSec: Double,
    val text: String
)

/**
 * Transcribes isolated vocals in streaming 30-second 16 kHz mono windows via whisper.cpp JNI
 * (capping PCM heap at < 2 MB), falling back to voiced-region slots if weights aren't installed.
 */
class WhisperTranscriber(
    private val modelStorage: ModelStorage,
    private val languageCorrector: BhojpuriLanguageCorrector,
    private val aligner: LyricsAligner,
    private val aiSettingsStore: AiSettingsStore? = null,
    private val cloudSttClient: CloudSttClient? = null
) : LyricsTranscriber {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribe(
        vocalsWav: File,
        language: KaraokeLanguage,
        modelId: String?,
        onProgress: (Float) -> Unit
    ): TranscriptionResult = withContext(Dispatchers.Default) {
        onProgress(0.05f)
        val aiCfg = aiSettingsStore?.snapshot()
        if (aiCfg != null && aiCfg.sttBackend != SttBackend.ON_DEVICE_WHISPER && cloudSttClient != null) {
            val apiKey = when (aiCfg.sttBackend) {
                SttBackend.CLOUD_GROQ -> aiCfg.groqApiKey
                SttBackend.CLOUD_OPENAI -> aiCfg.openAiApiKey
                SttBackend.CLOUD_GEMINI -> aiCfg.geminiApiKey
                SttBackend.ON_DEVICE_WHISPER -> ""
            }
            if (apiKey.isNotBlank()) {
                return@withContext cloudSttClient.transcribe(
                    audioWav = vocalsWav,
                    backend = aiCfg.sttBackend,
                    apiKey = apiKey,
                    language = language,
                    onProgress = onProgress
                )
            }
        }

        val info = WavUtils.readWavInfo(vocalsWav)
        val durationSec = info.durationSec.coerceAtLeast(1.0)

        val candidateFilenames = listOfNotNull(
            when (modelId) {
                "whisper-tiny-q5" -> "ggml-tiny-q5_1.bin"
                "whisper-base-q5" -> "ggml-base-q5_1.bin"
                "whisper-small-q5" -> "ggml-small-q5_1.bin"
                else -> null
            },
            "ggml-tiny-q5_1.bin",
            "ggml-base-q5_1.bin",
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
                    val windowFramesIn = info.sampleRate * 30 // 30s streaming chunks
                    val chunkBuf = FloatArray(windowFramesIn * info.channels)
                    val allLines = mutableListOf<LyricLine>()
                    var windowOffsetSec = 0.0
                    var lineCounter = 0

                    WavUtils.openWavFrameReader(vocalsWav).use { reader ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = reader.readFrames(chunkBuf, windowFramesIn)
                            if (read <= 0) break

                            val slice = if (read == windowFramesIn) chunkBuf else chunkBuf.copyOf(read * info.channels)
                            val pcm16k = WavUtils.resampleInterleaved(
                                input = slice,
                                inputSampleRate = info.sampleRate,
                                inputChannels = info.channels,
                                targetSampleRate = 16000,
                                targetChannels = 1
                            )

                            val rawJson = WhisperNative.transcribePcm16k(
                                contextPtr = ctx,
                                pcm16kMono = pcm16k,
                                languageCode = language.whisperCode,
                                initialPrompt = prompt,
                                threads = 4
                            )
                            val segments = runCatching {
                                json.decodeFromString<List<NativeWhisperSegment>>(rawJson)
                            }.getOrDefault(emptyList())

                            segments.forEach { seg ->
                                val clean = seg.text.trim()
                                if (clean.isNotBlank()) {
                                    allLines += aligner.buildTimedLine(
                                        id = "whisper_${lineCounter++}",
                                        text = clean,
                                        startSec = windowOffsetSec + seg.startSec,
                                        endSec = windowOffsetSec + seg.endSec
                                    )
                                }
                            }

                            windowOffsetSec += read.toDouble() / info.sampleRate
                            onProgress((0.2f + (windowOffsetSec / durationSec).toFloat() * 0.75f).coerceIn(0.2f, 0.95f))
                        }
                    }

                    if (allLines.isNotEmpty()) {
                        onProgress(1f)
                        return@withContext TranscriptionResult(
                            lines = allLines,
                            engineUsed = "whisper.cpp (${modelFile.name})",
                            isDraftPlaceholder = false
                        )
                    }
                } finally {
                    WhisperNative.freeContext(ctx)
                }
            }
        }

        // Offline VAD-guided draft segments (streaming, < 100 KB RAM)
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
                    endSec = durationSec.coerceAtLeast(4.0)
                )
            )
        }
        onProgress(1f)
        TranscriptionResult(
            lines = draftLines,
            engineUsed = if (modelFile == null) {
                "VAD Segmenter (download Whisper model for automatic ASR)"
            } else {
                "VAD Segmenter (no speech detected)"
            },
            isDraftPlaceholder = true
        )
    }
}
