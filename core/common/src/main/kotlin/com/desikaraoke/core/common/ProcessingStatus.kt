package com.desikaraoke.core.common

enum class ProcessingStatus(val label: String, val isTerminal: Boolean = false) {
    IMPORTED("Imported"),
    EXTRACTING_AUDIO("Extracting Audio"),
    AUDIO_READY("Audio Ready"),
    SEPARATING("Separating Vocals"),
    STEMS_READY("Stems Ready"),
    TRANSCRIBING("Generating Lyrics"),
    TRANSCRIPT_READY("Transcript Ready"),
    ALIGNING("Aligning Timestamps"),
    KARAOKE_READY("Karaoke Ready", isTerminal = true),
    FAILED("Failed", isTerminal = true),
    CANCELLED("Cancelled", isTerminal = true);

    companion object {
        fun fromString(value: String?): ProcessingStatus {
            return entries.firstOrNull { it.name == value } ?: IMPORTED
        }
    }
}

enum class KaraokeLanguage(
    val code: String,
    val displayName: String,
    val whisperCode: String,
    val preserveDialect: Boolean
) {
    AUTO("auto", "Auto Detect", "auto", false),
    HINDI_DEVANAGARI("hi", "Hindi (Devanagari)", "hi", false),
    BHOJPURI_DEVANAGARI("bho", "Bhojpuri (Devanagari)", "hi", true),
    BHOJPURI_ROMAN("bho-Latn", "Bhojpuri (Roman)", "hi", true),
    HINGLISH("hi-Latn", "Hinglish", "hi", true);

    companion object {
        fun fromCode(code: String?): KaraokeLanguage {
            return entries.firstOrNull { it.code == code } ?: HINDI_DEVANAGARI
        }
    }
}

enum class SeparationQuality(val id: String, val label: String, val description: String) {
    FAST("fast", "Fast (MDX-Net / DSP)", "Optimized for mobile speed and 3-4 GB RAM devices"),
    BALANCED("balanced", "Balanced (MDX-Net HQ)", "Higher overlap window for cleaner vocal removal"),
    HIGH_QUALITY("high_quality", "High Quality (HTDemucs)", "Heavy 4-stem architecture (requires 6 GB+ RAM)")
}

enum class TranscriptionQuality(val id: String, val label: String, val modelId: String) {
    LIGHTWEIGHT("lightweight", "Lightweight (Whisper Tiny)", "whisper-tiny-q5"),
    BALANCED("balanced", "Balanced (Whisper Base)", "whisper-base-q5"),
    HIGH_QUALITY("high_quality", "High Quality (Whisper Small)", "whisper-small-q5")
}
