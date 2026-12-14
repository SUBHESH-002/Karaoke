package com.desikaraoke.core.ai

import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.storage.SongStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class DialectVocabulary(
    val language: String = "bho",
    val vocabulary: List<String> = DEFAULT_BHOJPURI_WORDS,
    val commonCorrections: Map<String, String> = DEFAULT_CORRECTIONS
) {
    companion object {
        val DEFAULT_BHOJPURI_WORDS = listOf(
            "हमार", "तोहार", "बाड़ू", "हउ", "काहे", "रउआ", "मोर", "तोहर",
            "सजनवा", "जियरा", "नयनवा", "चुनरी", "पिया", "गोरी", "सइयां", "बलम",
            "कइसन", "अइसन", "बानी", "रहल", "लागेला", "दिलवा", "मनवा", "प्यार"
        )

        val DEFAULT_CORRECTIONS = mapOf(
            "हमारा" to "हमार",
            "तुम्हारा" to "तोहार",
            "बाडू" to "बाड़ू",
            "राउआ" to "रउआ",
            "सैयां" to "सइयां"
        )
    }
}

data class LexiconSuggestion(
    val lineIndex: Int,
    val originalWord: String,
    val suggestedWord: String,
    val reason: String
)

/**
 * Manages the user-editable Hindi/Bhojpuri dialect lexicon.
 * Acts as a non-destructive correction aid & Whisper prompt seeder rather than blind auto-overwrite.
 */
class BhojpuriLanguageCorrector(private val songStorage: SongStorage) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    fun loadVocabulary(): DialectVocabulary {
        val file = songStorage.bhojpuriVocabularyFile()
        if (!file.exists()) {
            val defaults = DialectVocabulary()
            saveVocabulary(defaults)
            return defaults
        }
        return runCatching {
            json.decodeFromString<DialectVocabulary>(file.readText(Charsets.UTF_8))
        }.getOrElse { DialectVocabulary() }
    }

    fun saveVocabulary(vocab: DialectVocabulary) {
        val file = songStorage.bhojpuriVocabularyFile()
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(vocab), Charsets.UTF_8)
    }

    fun buildWhisperInitialPrompt(language: KaraokeLanguage): String {
        val vocab = loadVocabulary()
        return when (language) {
            KaraokeLanguage.BHOJPURI_DEVANAGARI ->
                "भोजपुरी गीत के बोल: ${vocab.vocabulary.take(16).joinToString(" ")}"
            KaraokeLanguage.BHOJPURI_ROMAN ->
                "Bhojpuri song lyrics in Roman script: hamar tohar badu raua saiyan piya"
            KaraokeLanguage.HINGLISH ->
                "Hindi and English Hinglish song lyrics: dil mera pyar zindagi"
            KaraokeLanguage.HINDI_DEVANAGARI ->
                "हिंदी गीत के बोल देवनागरी में:"
            KaraokeLanguage.AUTO -> ""
        }
    }

    /**
     * Suggests regional Bhojpuri alternatives without mutating text automatically unless
     * explicitly requested by the user in the Lyrics Editor.
     */
    fun findSuggestions(lines: List<String>, language: KaraokeLanguage): List<LexiconSuggestion> {
        if (!language.preserveDialect) return emptyList()
        val vocab = loadVocabulary()
        val suggestions = mutableListOf<LexiconSuggestion>()

        lines.forEachIndexed { lineIdx, line ->
            val tokens = line.split(Regex("\\s+")).filter { it.isNotBlank() }
            tokens.forEach { token ->
                val clean = token.trim(',', '.', '!', '?', '।')
                val direct = vocab.commonCorrections[clean]
                if (direct != null && direct != clean) {
                    suggestions += LexiconSuggestion(
                        lineIndex = lineIdx,
                        originalWord = clean,
                        suggestedWord = direct,
                        reason = "Bhojpuri lexicon match"
                    )
                } else if (clean.length >= 3) {
                    val closest = vocab.vocabulary.firstOrNull { target ->
                        target != clean && levenshtein(clean, target) == 1
                    }
                    if (closest != null) {
                        suggestions += LexiconSuggestion(
                            lineIndex = lineIdx,
                            originalWord = clean,
                            suggestedWord = closest,
                            reason = "Close Bhojpuri vocabulary term"
                        )
                    }
                }
            }
        }
        return suggestions
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val cur = dp[j]
                dp[j] = if (a[i - 1] == b[j - 1]) {
                    prev
                } else {
                    1 + minOf(prev, dp[j], dp[j - 1])
                }
                prev = cur
            }
        }
        return dp[b.length]
    }
}
