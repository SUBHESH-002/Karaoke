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

    @Test
    fun streamResampleAndNormalizeConverts48kMonoTo44kStereo() {
        val input = tempFolder.newFile("in48k.wav")
        val output = tempFolder.newFile("out44k.wav")
        val frames = 48000 // 1s at 48 kHz mono
        val samples = FloatArray(frames) { i ->
            (0.99 * sin(2.0 * Math.PI * 440.0 * i / 48000.0)).toFloat()
        }
        WavUtils.writeWavFloatPcm16(input, 48000, 1, samples)

        WavUtils.streamResampleAndNormalize(input, output, 44100, 2, targetPeak = 0.90f)
        val info = WavUtils.readWavInfo(output)
        assertEquals(44100, info.sampleRate)
        assertEquals(2, info.channels)
        assertTrue(info.totalFrames in 44000L..44200L)
    }

    @Test
    fun streamingMixCombinesInstrumentalAndMic() {
        val inst = tempFolder.newFile("inst.wav")
        val mic = tempFolder.newFile("mic.wav")
        val out = tempFolder.newFile("mix.wav")

        val instSamples = FloatArray(4410 * 2) { 0.3f }
        val micSamples = FloatArray(4410) { 0.2f }
        WavUtils.writeWavFloatPcm16(inst, 44100, 2, instSamples)
        WavUtils.writeWavFloatPcm16(mic, 44100, 1, micSamples)

        WavUtils.mixWavFiles(inst, mic, out, instrumentalGain = 1.0f, micGain = 1.0f)
        val mixed = WavUtils.readWav(out)
        assertEquals(44100, mixed.sampleRate)
        assertEquals(2, mixed.channels)
        assertEquals(4410, mixed.frameCount)
        assertTrue(abs(mixed.samples[10] - 0.5f) < 0.02f)
    }
}
