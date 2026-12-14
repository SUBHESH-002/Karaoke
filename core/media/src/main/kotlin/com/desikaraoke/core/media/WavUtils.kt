package com.desikaraoke.core.media

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class WavAudioData(
    val sampleRate: Int,
    val channels: Int,
    val samples: FloatArray // interleaved [-1f, 1f]
) {
    val frameCount: Int get() = if (channels > 0) samples.size / channels else 0
    val durationSec: Double get() = if (sampleRate > 0) frameCount.toDouble() / sampleRate else 0.0
}

object WavUtils {

    fun writePcm16Header(
        raf: RandomAccessFile,
        sampleRate: Int,
        channels: Int,
        dataBytes: Long
    ) {
        val byteRate = sampleRate.toLong() * channels * 2L
        val blockAlign = (channels * 2).toShort()
        val totalDataLen = dataBytes + 36L

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM fmt chunk size
        header.putShort(1) // PCM format
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate.toInt())
        header.putShort(blockAlign)
        header.putShort(16) // bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

        raf.seek(0)
        raf.write(header.array())
    }

    fun writeWavFloatPcm16(
        file: File,
        sampleRate: Int,
        channels: Int,
        interleavedSamples: FloatArray
    ) {
        file.parentFile?.mkdirs()
        val dataBytes = interleavedSamples.size.toLong() * 2L
        BufferedOutputStream(FileOutputStream(file), 64 * 1024).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            val byteRate = sampleRate.toLong() * channels * 2L
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt((dataBytes + 36L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)
            header.putShort(channels.toShort())
            header.putInt(sampleRate)
            header.putInt(byteRate.toInt())
            header.putShort((channels * 2).toShort())
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            out.write(header.array())

            val chunkSize = 8192
            val buf = ByteBuffer.allocate(chunkSize * 2).order(ByteOrder.LITTLE_ENDIAN)
            var idx = 0
            while (idx < interleavedSamples.size) {
                buf.clear()
                val end = min(idx + chunkSize, interleavedSamples.size)
                for (i in idx until end) {
                    val clamped = interleavedSamples[i].coerceIn(-1f, 1f)
                    val pcm = (clamped * 32767f).toInt().toShort()
                    buf.putShort(pcm)
                }
                out.write(buf.array(), 0, buf.position())
                idx = end
            }
        }
    }

    fun readWav(file: File): WavAudioData {
        BufferedInputStream(FileInputStream(file), 64 * 1024).use { input ->
            val riff = ByteArray(12)
            if (input.read(riff) != 12) error("Invalid WAV header")
            val riffId = String(riff, 0, 4, Charsets.US_ASCII)
            val waveId = String(riff, 8, 4, Charsets.US_ASCII)
            require(riffId == "RIFF" && waveId == "WAVE") { "Not a RIFF/WAVE file" }

            var audioFormat = 1
            var channels = 2
            var sampleRate = 44100
            var bitsPerSample = 16
            var dataBytes: ByteArray? = null

            val chunkHeader = ByteArray(8)
            while (input.read(chunkHeader) == 8) {
                val bb = ByteBuffer.wrap(chunkHeader).order(ByteOrder.LITTLE_ENDIAN)
                val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val chunkSize = bb.getInt(4).toLong() and 0xFFFFFFFFL
                when (chunkId) {
                    "fmt " -> {
                        val fmt = ByteArray(chunkSize.toInt())
                        readFully(input, fmt)
                        val fmtBuf = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        audioFormat = fmtBuf.getShort(0).toInt() and 0xFFFF
                        channels = fmtBuf.getShort(2).toInt() and 0xFFFF
                        sampleRate = fmtBuf.getInt(4)
                        bitsPerSample = fmtBuf.getShort(14).toInt() and 0xFFFF
                    }
                    "data" -> {
                        val sizeInt = chunkSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        dataBytes = ByteArray(sizeInt)
                        readFully(input, dataBytes)
                        break
                    }
                    else -> {
                        var toSkip = chunkSize + (chunkSize % 2L)
                        while (toSkip > 0) {
                            val skipped = input.skip(toSkip)
                            if (skipped <= 0) break
                            toSkip -= skipped
                        }
                    }
                }
            }

            val raw = dataBytes ?: error("WAV missing data chunk")
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val samples = when {
                audioFormat == 3 && bitsPerSample == 32 -> {
                    val count = raw.size / 4
                    FloatArray(count) { i -> bb.getFloat(i * 4) }
                }
                bitsPerSample == 16 -> {
                    val count = raw.size / 2
                    FloatArray(count) { i -> bb.getShort(i * 2) / 32768f }
                }
                bitsPerSample == 24 -> {
                    val count = raw.size / 3
                    FloatArray(count) { i ->
                        val b0 = raw[i * 3].toInt() and 0xFF
                        val b1 = raw[i * 3 + 1].toInt() and 0xFF
                        val b2 = raw[i * 3 + 2].toInt()
                        val v = (b2 shl 16) or (b1 shl 8) or b0
                        v / 8388608f
                    }
                }
                else -> error("Unsupported WAV format=$audioFormat bits=$bitsPerSample")
            }

            return WavAudioData(sampleRate = sampleRate, channels = channels, samples = samples)
        }
    }

    private fun readFully(input: BufferedInputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read <= 0) break
            offset += read
        }
    }

    fun resampleInterleaved(
        input: FloatArray,
        inputSampleRate: Int,
        inputChannels: Int,
        targetSampleRate: Int,
        targetChannels: Int
    ): FloatArray {
        val inFrames = input.size / inputChannels.coerceAtLeast(1)
        if (inFrames == 0) return FloatArray(0)

        // Step 1: convert channels
        val channelMatched = if (inputChannels == targetChannels) {
            input
        } else if (inputChannels == 1 && targetChannels == 2) {
            FloatArray(inFrames * 2).also { out ->
                for (i in 0 until inFrames) {
                    val s = input[i]
                    out[i * 2] = s
                    out[i * 2 + 1] = s
                }
            }
        } else {
            // Downmix to mono or take mean across channels
            FloatArray(inFrames * targetChannels).also { out ->
                for (f in 0 until inFrames) {
                    var sum = 0f
                    for (c in 0 until inputChannels) {
                        sum += input[f * inputChannels + c]
                    }
                    val mono = sum / inputChannels
                    for (c in 0 until targetChannels) {
                        out[f * targetChannels + c] = mono
                    }
                }
            }
        }

        if (inputSampleRate == targetSampleRate) {
            return channelMatched
        }

        val ratio = inputSampleRate.toDouble() / targetSampleRate.toDouble()
        val outFrames = ((inFrames.toDouble() * targetSampleRate) / inputSampleRate).toInt().coerceAtLeast(1)
        val out = FloatArray(outFrames * targetChannels)
        for (of in 0 until outFrames) {
            val srcPos = of * ratio
            val i0 = srcPos.toInt().coerceIn(0, inFrames - 1)
            val i1 = (i0 + 1).coerceIn(0, inFrames - 1)
            val frac = (srcPos - i0).toFloat()
            for (c in 0 until targetChannels) {
                val s0 = channelMatched[i0 * targetChannels + c]
                val s1 = channelMatched[i1 * targetChannels + c]
                out[of * targetChannels + c] = s0 + (s1 - s0) * frac
            }
        }
        return out
    }

    fun normalizePeak(samples: FloatArray, targetPeak: Float = 0.92f): FloatArray {
        var maxAbs = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > maxAbs) maxAbs = a
        }
        if (maxAbs < 1e-6f || maxAbs <= targetPeak) return samples
        val gain = targetPeak / maxAbs
        return FloatArray(samples.size) { i -> samples[i] * gain }
    }

    fun mixWavFiles(
        instrumentalFile: File,
        micFile: File,
        outputFile: File,
        instrumentalGain: Float,
        micGain: Float
    ): File {
        val inst = readWav(instrumentalFile)
        val mic = readWav(micFile)
        val targetRate = inst.sampleRate
        val targetChannels = 2

        val instStereo = resampleInterleaved(inst.samples, inst.sampleRate, inst.channels, targetRate, targetChannels)
        val micStereo = resampleInterleaved(mic.samples, mic.sampleRate, mic.channels, targetRate, targetChannels)

        val totalSamples = max(instStereo.size, micStereo.size)
        val mixed = FloatArray(totalSamples)
        for (i in 0 until totalSamples) {
            val a = if (i < instStereo.size) instStereo[i] * instrumentalGain else 0f
            val b = if (i < micStereo.size) micStereo[i] * micGain else 0f
            // Soft tanh-like limiter to avoid harsh digital clipping
            val sum = a + b
            mixed[i] = if (abs(sum) > 0.95f) {
                val sign = if (sum >= 0f) 1f else -1f
                sign * (0.95f + 0.05f * kotlin.math.tanh((abs(sum) - 0.95f) * 4f))
            } else {
                sum
            }
        }
        writeWavFloatPcm16(outputFile, targetRate, targetChannels, mixed)
        return outputFile
    }
}
