package com.desikaraoke.core.ai

import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.KaraokeLyricsDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class LrcCodecAndFftTest {

    @Test
    fun enhancedLrcRoundTripPreservesHindiAndWordTimestamps() {
        val aligner = LyricsAligner()
        val line = aligner.buildTimedLine(
            id = "0",
            text = "दिल मेरा चुराया क्यों",
            startSec = 1.25,
            endSec = 3.65
        )
        val doc = KaraokeLyricsDocument(
            songId = "song1",
            languageCode = KaraokeLanguage.HINDI_DEVANAGARI.code,
            preserveDialect = false,
            lines = listOf(line)
        )

        val encoded = LrcCodec.toEnhancedLrc(doc)
        val decoded = LrcCodec.parseLrc("song1", encoded)

        assertEquals(1, decoded.lines.size)
        assertEquals("दिल मेरा चुराया क्यों", decoded.lines[0].text)
        assertEquals(4, decoded.lines[0].words.size)
        assertEquals("दिल", decoded.lines[0].words[0].text)
        assertTrue(abs(decoded.lines[0].words[0].startSec - 1.25) < 0.02)
    }

    @Test
    fun mixedRadix6144FftRoundTripIsAccurate() {
        val n = 6144
        val orig = FloatArray(n) { i -> sin(2.0 * Math.PI * 17.0 * i / n).toFloat() }
        val real = orig.copyOf()
        val imag = FloatArray(n)

        FftUtils.fft(real, imag, inverse = false)
        FftUtils.fft(real, imag, inverse = true)

        var maxErr = 0f
        for (i in 0 until n) {
            val err = abs(real[i] - orig[i])
            if (err > maxErr) maxErr = err
        }
        assertTrue("Expected max reconstruction error < 1e-4, got $maxErr", maxErr < 1e-4f)
    }

    @Test
    fun alignTextLinesMapsAcrossVoicedRegions() {
        val aligner = LyricsAligner()
        val regions = listOf(
            LyricsAligner.VoicedRegion(2.0, 5.0),
            LyricsAligner.VoicedRegion(10.0, 14.0)
        )
        val aligned = aligner.alignTextLinesToRegions(
            textLines = listOf("हमार दिल के रानी बाड़ू", "तोहार बिना जियरा ना लागे"),
            regions = regions,
            totalDurationSec = 18.0
        )

        assertEquals(2, aligned.size)
        assertTrue(aligned[0].startSec >= 2.0)
        assertTrue(aligned[1].endSec <= 14.5)
        assertTrue(aligned[0].words.isNotEmpty())
    }
}
