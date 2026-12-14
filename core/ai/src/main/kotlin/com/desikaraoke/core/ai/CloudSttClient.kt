package com.desikaraoke.core.ai

import android.util.Base64
import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.LyricLine
import com.desikaraoke.core.common.LyricWord
import com.desikaraoke.core.media.WavUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

@Serializable
private data class WhisperApiWord(
    val word: String = "",
    val start: Double = 0.0,
    val end: Double = 0.0
)

@Serializable
private data class WhisperApiSegment(
    val id: Int = 0,
    val start: Double = 0.0,
    val end: Double = 0.0,
    val text: String = ""
)

@Serializable
private data class WhisperVerboseResponse(
    val text: String = "",
    val segments: List<WhisperApiSegment> = emptyList(),
    val words: List<WhisperApiWord> = emptyList()
)

@Serializable
private data class GeminiLyricItem(
    val startSec: Double = 0.0,
    val endSec: Double = 0.0,
    val text: String = ""
)

/**
 * Zero-dependency HTTP client for optional API-key speech-to-text (Groq Whisper, OpenAI Whisper, Gemini 2.5 Flash)
 * with word/segment timestamp extraction for Hindi, Bhojpuri, and English songs.
 */
class CloudSttClient(
    private val aligner: LyricsAligner,
    private val languageCorrector: BhojpuriLanguageCorrector
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun transcribe(
        audioWav: File,
        backend: SttBackend,
        apiKey: String,
        language: KaraokeLanguage,
        onProgress: (Float) -> Unit
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Please add your ${backend.label} API key in Models & API settings." }
        onProgress(0.15f)

        // Downsample to compact 16 kHz mono WAV (~1.9 MB/min) so uploads fit comfortably under API limits
        val temp16kWav = File(audioWav.parentFile, "_cloud_stt_16k.wav")
        try {
            WavUtils.streamResampleAndNormalize(
                inputWav = audioWav,
                outputWav = temp16kWav,
                targetSampleRate = 16000,
                targetChannels = 1
            )
            onProgress(0.40f)

            return@withContext when (backend) {
                SttBackend.CLOUD_GROQ -> callWhisperCompatibleEndpoint(
                    endpoint = "https://api.groq.com/openai/v1/audio/transcriptions",
                    model = "whisper-large-v3",
                    apiKey = apiKey,
                    wavFile = temp16kWav,
                    language = language,
                    engineLabel = "Groq Whisper Large-v3",
                    onProgress = onProgress
                )
                SttBackend.CLOUD_OPENAI -> callWhisperCompatibleEndpoint(
                    endpoint = "https://api.openai.com/v1/audio/transcriptions",
                    model = "whisper-1",
                    apiKey = apiKey,
                    wavFile = temp16kWav,
                    language = language,
                    engineLabel = "OpenAI Whisper",
                    onProgress = onProgress
                )
                SttBackend.CLOUD_GEMINI -> callGeminiAudioTranscription(
                    apiKey = apiKey,
                    wavFile = temp16kWav,
                    language = language,
                    onProgress = onProgress
                )
                SttBackend.ON_DEVICE_WHISPER -> error("CloudSttClient called with local backend")
            }
        } finally {
            if (temp16kWav.exists()) temp16kWav.delete()
        }
    }

    private fun callWhisperCompatibleEndpoint(
        endpoint: String,
        model: String,
        apiKey: String,
        wavFile: File,
        language: KaraokeLanguage,
        engineLabel: String,
        onProgress: (Float) -> Unit
    ): TranscriptionResult {
        val boundary = "----DesiKaraoke${UUID.randomUUID()}"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }

        val prompt = languageCorrector.buildWhisperInitialPrompt(language)
        try {
            DataOutputStream(conn.outputStream).use { out ->
                fun writeField(name: String, value: String) {
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                    out.write(value.toByteArray(Charsets.UTF_8))
                    out.writeBytes("\r\n")
                }

                writeField("model", model)
                writeField("response_format", "verbose_json")
                writeField("timestamp_granularities[]", "word")
                writeField("timestamp_granularities[]", "segment")
                if (language.whisperCode != "auto") {
                    writeField("language", language.whisperCode)
                }
                if (prompt.isNotBlank()) {
                    writeField("prompt", prompt)
                }

                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n")
                out.writeBytes("Content-Type: audio/wav\r\n\r\n")
                wavFile.inputStream().use { input -> input.copyTo(out) }
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }

            onProgress(0.80f)
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            require(code in 200..299) { "$engineLabel HTTP $code: ${responseText.take(240)}" }

            val parsed = json.decodeFromString<WhisperVerboseResponse>(responseText)
            val lines = mapVerboseResponseToLines(parsed)
            onProgress(1f)
            return TranscriptionResult(
                lines = lines,
                engineUsed = engineLabel,
                isDraftPlaceholder = false
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun mapVerboseResponseToLines(parsed: WhisperVerboseResponse): List<LyricLine> {
        if (parsed.segments.isEmpty()) {
            val clean = parsed.text.trim()
            if (clean.isBlank()) return emptyList()
            return listOf(aligner.buildTimedLine("cloud_0", clean, 0.5, 5.0))
        }

        val allWords = parsed.words
        return parsed.segments.mapIndexedNotNull { idx, seg ->
            val clean = seg.text.trim()
            if (clean.isBlank()) return@mapIndexedNotNull null

            val segWords = allWords.filter { w ->
                w.start >= seg.start - 0.15 && w.end <= seg.end + 0.25 && w.word.isNotBlank()
            }.map { w ->
                LyricWord(
                    text = w.word.trim(),
                    startSec = w.start.coerceAtLeast(0.0),
                    endSec = w.end.coerceAtLeast(w.start + 0.08)
                )
            }

            if (segWords.isNotEmpty()) {
                LyricLine(
                    id = "cloud_$idx",
                    text = clean,
                    startSec = seg.start,
                    endSec = seg.end.coerceAtLeast(seg.start + 0.3),
                    words = segWords
                )
            } else {
                aligner.buildTimedLine("cloud_$idx", clean, seg.start, seg.end)
            }
        }
    }

    private fun callGeminiAudioTranscription(
        apiKey: String,
        wavFile: File,
        language: KaraokeLanguage,
        onProgress: (Float) -> Unit
    ): TranscriptionResult {
        val wavBytes = wavFile.readBytes()
        require(wavBytes.size <= 18 * 1024 * 1024) {
            "Audio too large for inline Gemini upload (>18 MB). Use Groq/OpenAI or on-device Whisper."
        }
        val b64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)

        val instruction = buildString {
            append("Transcribe the singing lyrics from this audio accurately with timestamps in seconds. ")
            append("Target language/script: ${language.displayName}. ")
            if (language.preserveDialect) {
                append("Preserve original regional Bhojpuri/Hinglish words without converting them to standard Hindi. ")
            }
            append("Return ONLY a JSON array of objects with exact keys: startSec (number), endSec (number), text (string).")
        }

        val body = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", instruction) })
                        add(buildJsonObject {
                            put("inline_data", buildJsonObject {
                                put("mime_type", "audio/wav")
                                put("data", b64)
                            })
                        })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseMimeType", "application/json")
                put("temperature", 0.1)
            })
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("Content-Type", "application/json")
        }

        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            onProgress(0.80f)
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            require(code in 200..299) { "Gemini HTTP $code: ${resp.take(240)}" }

            val root = json.parseToJsonElement(resp).jsonObject
            val candidateText = root["candidates"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("text")?.jsonPrimitive?.content
                ?.trim()
                ?: "[]"

            val cleanedJson = candidateText
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()

            val items = json.decodeFromString<List<GeminiLyricItem>>(cleanedJson)
            val lines = items.mapIndexedNotNull { idx, item ->
                val clean = item.text.trim()
                if (clean.isBlank()) null
                else aligner.buildTimedLine(
                    id = "gemini_$idx",
                    text = clean,
                    startSec = item.startSec.coerceAtLeast(0.0),
                    endSec = item.endSec.coerceAtLeast(item.startSec + 0.4)
                )
            }
            onProgress(1f)
            return TranscriptionResult(
                lines = lines,
                engineUsed = "Gemini 2.5 Flash",
                isDraftPlaceholder = false
            )
        } finally {
            conn.disconnect()
        }
    }
}
