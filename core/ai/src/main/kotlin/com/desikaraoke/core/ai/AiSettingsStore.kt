package com.desikaraoke.core.ai

import android.content.Context

enum class SeparationBackend(val id: String, val label: String, val subtitle: String) {
    ON_DEVICE_MDX(
        id = "mdx",
        label = "On-Device AI (MDX-Net)",
        subtitle = "UVR MDX-Net Karaoke 2 (~53 MB), runs offline inside < 2 GB RAM"
    ),
    DSP_FAST(
        id = "dsp",
        label = "Instant DSP Mode",
        subtitle = "Zero-download center-vocal remover (< 1 MB RAM)"
    );

    companion object {
        fun fromId(id: String?): SeparationBackend = entries.firstOrNull { it.id == id } ?: ON_DEVICE_MDX
    }
}

enum class SttBackend(val id: String, val label: String, val subtitle: String) {
    ON_DEVICE_WHISPER(
        id = "local_whisper",
        label = "On-Device Whisper (Offline)",
        subtitle = "Whisper.cpp GGML (~31-57 MB), runs locally inside < 2 GB RAM"
    ),
    CLOUD_GROQ(
        id = "groq",
        label = "Groq Whisper Large-v3 (API Key)",
        subtitle = "Fast cloud STT with word timestamps & strong Hindi/Bhojpuri accuracy"
    ),
    CLOUD_OPENAI(
        id = "openai",
        label = "OpenAI Whisper (API Key)",
        subtitle = "OpenAI whisper-1 transcription with word-level timestamps"
    ),
    CLOUD_GEMINI(
        id = "gemini",
        label = "Gemini 2.5 Flash (API Key)",
        subtitle = "Multimodal audio-to-lyrics with timestamps (great for Hindi & Bhojpuri)"
    );

    companion object {
        fun fromId(id: String?): SttBackend = entries.firstOrNull { it.id == id } ?: ON_DEVICE_WHISPER
    }
}

data class AiConfigSnapshot(
    val separationBackend: SeparationBackend,
    val sttBackend: SttBackend,
    val autoDownloadOnKaraoke: Boolean,
    val groqApiKey: String,
    val openAiApiKey: String,
    val geminiApiKey: String
)

class AiSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("desikaraoke_ai_config", Context.MODE_PRIVATE)

    fun snapshot(): AiConfigSnapshot = AiConfigSnapshot(
        separationBackend = SeparationBackend.fromId(prefs.getString("sep_backend", null)),
        sttBackend = SttBackend.fromId(prefs.getString("stt_backend", null)),
        autoDownloadOnKaraoke = prefs.getBoolean("auto_download_models", true),
        groqApiKey = prefs.getString("groq_api_key", "") ?: "",
        openAiApiKey = prefs.getString("openai_api_key", "") ?: "",
        geminiApiKey = prefs.getString("gemini_api_key", "") ?: ""
    )

    fun setSeparationBackend(backend: SeparationBackend) {
        prefs.edit().putString("sep_backend", backend.id).apply()
    }

    fun setSttBackend(backend: SttBackend) {
        prefs.edit().putString("stt_backend", backend.id).apply()
    }

    fun setAutoDownloadOnKaraoke(enabled: Boolean) {
        prefs.edit().putBoolean("auto_download_models", enabled).apply()
    }

    fun setGroqApiKey(key: String) {
        prefs.edit().putString("groq_api_key", key.trim()).apply()
    }

    fun setOpenAiApiKey(key: String) {
        prefs.edit().putString("openai_api_key", key.trim()).apply()
    }

    fun setGeminiApiKey(key: String) {
        prefs.edit().putString("gemini_api_key", key.trim()).apply()
    }
}
