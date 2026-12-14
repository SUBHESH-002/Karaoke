package com.desikaraoke.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs
import kotlin.math.sin

class WavUtilsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun wavRoundTripAndResampleTo16kMono() {
        val file = tempFolder.newFile("test.wav")
        val frames = 4410 // 0.1s at 44100 Hz
        val samples = FloatArray(frames * 2) { i ->
            val frame = i / 2
            (0.5 * sin(2.0 * Math.PI * 440.0 * frame / 44100.0)).toFloat()
        }

        WavUtils.writeWavFloatPcm16(file, 44100, 2, samples)
        val read = WavUtils.readWav(file)

        assertEquals(44100, read.sampleRate)
        assertEquals(2, read.channels)
        assertEquals(frames, read.frameCount)
        assertTrue(abs(read.samples[100] - samples[100]) < 1e-3f)

        val mono16k = WavUtils.resampleInterleaved(read.samples, read.sampleRate, read.channels, 16000, 1)
        assertEquals(1600, mono16k.size)
    }
}
