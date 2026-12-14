package com.desikaraoke.core.media

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh

data class WavAudioData(
    val sampleRate: Int,
    val channels: Int,
    val samples: FloatArray // interleaved [-1f, 1f]
) {
    val frameCount: Int get() = if (channels > 0) samples.size / channels else 0
    val durationSec: Double get() = if (sampleRate > 0) frameCount.toDouble() / sampleRate else 0.0
}

data class WavStreamInfo(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val audioFormat: Int,
    val dataOffsetBytes: Long,
    val dataSizeBytes: Long
) {
    val bytesPerFrame: Int get() = (bitsPerSample / 8).coerceAtLeast(1) * channels.coerceAtLeast(1)
    val totalFrames: Long get() = if (bytesPerFrame > 0) dataSizeBytes / bytesPerFrame else 0L
    val durationSec: Double get() = if (sampleRate > 0) totalFrames.toDouble() / sampleRate else 0.0
}

class WavFrameReader(
    private val file: File,
    val info: WavStreamInfo
) : Closeable {

    private val raf = RandomAccessFile(file, "r")
    private var bytesRemaining = info.dataSizeBytes
    private var rawBuffer = ByteArray(0)

    init {
        raf.seek(info.dataOffsetBytes)
    }

    /**
     * Reads up to [maxFrames] into [dstInterleaved] (size >= maxFrames * info.channels).
     * Returns number of frames actually read, or 0 at EOF.
     */
    fun readFrames(dstInterleaved: FloatArray, maxFrames: Int): Int {
        if (bytesRemaining <= 0L || maxFrames <= 0) return 0
        val bpf = info.bytesPerFrame
        val maxBytes = min(bytesRemaining, maxFrames.toLong() * bpf).toInt()
        if (maxBytes < bpf) return 0

        if (rawBuffer.size < maxBytes) {
            rawBuffer = ByteArray(maxBytes)
        }
        var totalRead = 0
        while (totalRead < maxBytes) {
            val r = raf.read(rawBuffer, totalRead, maxBytes - totalRead)
            if (r <= 0) break
            totalRead += r
        }
        val framesRead = totalRead / bpf
        if (framesRead <= 0) return 0
        bytesRemaining -= framesRead.toLong() * bpf

        val sampleCount = framesRead * info.channels
        val bb = ByteBuffer.wrap(rawBuffer, 0, framesRead * bpf).order(ByteOrder.LITTLE_ENDIAN)
        when {
            info.audioFormat == 3 && info.bitsPerSample == 32 -> {
                for (i in 0 until sampleCount) {
                    dstInterleaved[i] = bb.getFloat(i * 4)
                }
            }
            info.bitsPerSample == 16 -> {
                for (i in 0 until sampleCount) {
                    dstInterleaved[i] = bb.getShort(i * 2) / 32768f
                }
            }
            info.bitsPerSample == 24 -> {
                for (i in 0 until sampleCount) {
                    val b0 = rawBuffer[i * 3].toInt() and 0xFF
                    val b1 = rawBuffer[i * 3 + 1].toInt() and 0xFF
                    val b2 = rawBuffer[i * 3 + 2].toInt()
                    val v = (b2 shl 16) or (b1 shl 8) or b0
                    dstInterleaved[i] = v / 8388608f
                }
            }
            else -> error("Unsupported WAV format=${info.audioFormat} bits=${info.bitsPerSample}")
        }
        return framesRead
    }

    override fun close() {
        raf.close()
    }
}

class WavFrameWriter(
    private val file: File,
    val sampleRate: Int,
    val channels: Int
) : Closeable {

    private val out: BufferedOutputStream
    private var totalDataBytes = 0L
    private var byteBuf = ByteArray(0)

    init {
        file.parentFile?.mkdirs()
        out = BufferedOutputStream(FileOutputStream(file), 64 * 1024)
        out.write(ByteArray(44)) // Placeholder RIFF header patched in close()
    }

    fun writeFrames(interleaved: FloatArray, frameCount: Int, gain: Float = 1f) {
        if (frameCount <= 0) return
        val sampleCount = frameCount * channels
        val neededBytes = sampleCount * 2
        if (byteBuf.size < neededBytes) {
            byteBuf = ByteArray(neededBytes)
        }
        for (i in 0 until sampleCount) {
            val scaled = (interleaved[i] * gain).coerceIn(-1f, 1f)
            val pcm = (scaled * 32767f).toInt().coerceIn(-32768, 32767)
            byteBuf[i * 2] = (pcm and 0xFF).toByte()
            byteBuf[i * 2 + 1] = ((pcm ushr 8) and 0xFF).toByte()
        }
        out.write(byteBuf, 0, neededBytes)
        totalDataBytes += neededBytes.toLong()
    }

    override fun close() {
        out.flush()
        out.close()
        RandomAccessFile(file, "rw").use { raf ->
            WavUtils.writePcm16Header(raf, sampleRate, channels, totalDataBytes)
        }
    }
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
        header.putInt(16)
        header.putShort(1)
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate.toInt())
        header.putShort(blockAlign)
        header.putShort(16)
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
        WavFrameWriter(file, sampleRate, channels).use { writer ->
            val frames = interleavedSamples.size / channels.coerceAtLeast(1)
            writer.writeFrames(interleavedSamples, frames)
        }
    }

    fun readWavInfo(file: File): WavStreamInfo {
        RandomAccessFile(file, "r").use { raf ->
            val riff = ByteArray(12)
            raf.readFully(riff)
            val riffId = String(riff, 0, 4, Charsets.US_ASCII)
            val waveId = String(riff, 8, 4, Charsets.US_ASCII)
            require(riffId == "RIFF" && waveId == "WAVE") { "Not a RIFF/WAVE file" }

            var audioFormat = 1
            var channels = 2
            var sampleRate = 44100
            var bitsPerSample = 16
            var dataOffset = -1L
            var dataSize = 0L

            val chunkHeader = ByteArray(8)
            while (raf.filePointer + 8 <= raf.length()) {
                raf.readFully(chunkHeader)
                val bb = ByteBuffer.wrap(chunkHeader).order(ByteOrder.LITTLE_ENDIAN)
                val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val chunkSize = bb.getInt(4).toLong() and 0xFFFFFFFFL
                when (chunkId) {
                    "fmt " -> {
                        val fmt = ByteArray(chunkSize.toInt())
                        raf.readFully(fmt)
                        val fmtBuf = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        audioFormat = fmtBuf.getShort(0).toInt() and 0xFFFF
                        channels = fmtBuf.getShort(2).toInt() and 0xFFFF
                        sampleRate = fmtBuf.getInt(4)
                        bitsPerSample = fmtBuf.getShort(14).toInt() and 0xFFFF
                        if (chunkSize % 2L == 1L) raf.seek(raf.filePointer + 1)
                    }
                    "data" -> {
                        dataOffset = raf.filePointer
                        dataSize = min(chunkSize, raf.length() - dataOffset)
                        break
                    }
                    else -> {
                        val skip = chunkSize + (chunkSize % 2L)
                        raf.seek((raf.filePointer + skip).coerceAtMost(raf.length()))
                    }
                }
            }
            require(dataOffset >= 0L) { "WAV missing data chunk" }
            return WavStreamInfo(
                sampleRate = sampleRate,
                channels = channels,
                bitsPerSample = bitsPerSample,
                audioFormat = audioFormat,
                dataOffsetBytes = dataOffset,
                dataSizeBytes = dataSize
            )
        }
    }

    fun openWavFrameReader(file: File): WavFrameReader {
        return WavFrameReader(file, readWavInfo(file))
    }

    fun openWavFrameWriter(file: File, sampleRate: Int, channels: Int): WavFrameWriter {
        return WavFrameWriter(file, sampleRate, channels)
    }

    /**
     * In-memory convenience reader for short test clips (< 30s). For full songs, always use [openWavFrameReader].
     */
    fun readWav(file: File): WavAudioData {
        openWavFrameReader(file).use { reader ->
            val info = reader.info
            val totalFrames = info.totalFrames.coerceAtMost(Int.MAX_VALUE.toLong() / info.channels.coerceAtLeast(1)).toInt()
            val out = FloatArray(totalFrames * info.channels)
            val chunkFrames = 8192
            val chunkBuf = FloatArray(chunkFrames * info.channels)
            var offsetFrames = 0
            while (offsetFrames < totalFrames) {
                val toRead = min(chunkFrames, totalFrames - offsetFrames)
                val read = reader.readFrames(chunkBuf, toRead)
                if (read <= 0) break
                System.arraycopy(chunkBuf, 0, out, offsetFrames * info.channels, read * info.channels)
                offsetFrames += read
            }
            val finalSamples = if (offsetFrames == totalFrames) out else out.copyOf(offsetFrames * info.channels)
            return WavAudioData(info.sampleRate, info.channels, finalSamples)
        }
    }

    fun streamResampleAndNormalize(
        inputWav: File,
        outputWav: File,
        targetSampleRate: Int,
        targetChannels: Int,
        targetPeak: Float = 0.92f,
        onProgress: (Float) -> Unit = {}
    ): File {
        val info = readWavInfo(inputWav)
        val totalInFrames = info.totalFrames.coerceAtLeast(1L)
        val chunkFrames = 16384
        val inBuf = FloatArray(chunkFrames * info.channels)

        // Pass 1: find peak amplitude in constant memory (< 256 KB)
        var maxAbs = 0f
        openWavFrameReader(inputWav).use { reader ->
            var processed = 0L
            while (true) {
                val read = reader.readFrames(inBuf, chunkFrames)
                if (read <= 0) break
                val count = read * info.channels
                for (i in 0 until count) {
                    val a = abs(inBuf[i])
                    if (a > maxAbs) maxAbs = a
                }
                processed += read
                onProgress((processed.toFloat() / totalInFrames * 0.4f).coerceIn(0f, 0.4f))
            }
        }
        val gain = if (maxAbs > 1e-6f && maxAbs > targetPeak) targetPeak / maxAbs else 1f

        // Pass 2: stream channel-convert + linear resample + write directly to output WAV
        openWavFrameReader(inputWav).use { reader ->
            openWavFrameWriter(outputWav, targetSampleRate, targetChannels).use { writer ->
                var processed = 0L
                while (true) {
                    val read = reader.readFrames(inBuf, chunkFrames)
                    if (read <= 0) break
                    val chunkSlice = if (read == chunkFrames) inBuf else inBuf.copyOf(read * info.channels)
                    val resampled = resampleInterleaved(
                        input = chunkSlice,
                        inputSampleRate = info.sampleRate,
                        inputChannels = info.channels,
                        targetSampleRate = targetSampleRate,
                        targetChannels = targetChannels
                    )
                    val outFrames = resampled.size / targetChannels
                    writer.writeFrames(resampled, outFrames, gain)
                    processed += read
                    onProgress((0.4f + (processed.toFloat() / totalInFrames) * 0.6f).coerceIn(0.4f, 0.99f))
                }
            }
        }
        onProgress(1f)
        return outputWav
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

    /**
     * Streaming low-memory mix of instrumental + microphone WAV tracks.
     */
    fun mixWavFiles(
        instrumentalFile: File,
        micFile: File,
        outputFile: File,
        instrumentalGain: Float,
        micGain: Float
    ): File {
        val instInfo = readWavInfo(instrumentalFile)
        val micInfo = readWavInfo(micFile)
        val targetRate = instInfo.sampleRate
        val targetChannels = 2

        val instChunkFrames = 8192
        val micReadFrames = ((instChunkFrames.toDouble() * micInfo.sampleRate) / targetRate).toInt().coerceAtLeast(1)

        val instBuf = FloatArray(instChunkFrames * instInfo.channels)
        val micBuf = FloatArray(micReadFrames * micInfo.channels)
        val mixedBuf = FloatArray(instChunkFrames * targetChannels)

        openWavFrameReader(instrumentalFile).use { instReader ->
            openWavFrameReader(micFile).use { micReader ->
                openWavFrameWriter(outputFile, targetRate, targetChannels).use { writer ->
                    while (true) {
                        val instRead = instReader.readFrames(instBuf, instChunkFrames)
                        val micRead = micReader.readFrames(micBuf, micReadFrames)
                        if (instRead <= 0 && micRead <= 0) break

                        val instStereo = if (instRead > 0) {
                            val slice = if (instRead == instChunkFrames) instBuf else instBuf.copyOf(instRead * instInfo.channels)
                            resampleInterleaved(slice, instInfo.sampleRate, instInfo.channels, targetRate, targetChannels)
                        } else FloatArray(0)

                        val micStereo = if (micRead > 0) {
                            val slice = if (micRead == micReadFrames) micBuf else micBuf.copyOf(micRead * micInfo.channels)
                            resampleInterleaved(slice, micInfo.sampleRate, micInfo.channels, targetRate, targetChannels)
                        } else FloatArray(0)

                        val outSamples = max(instStereo.size, micStereo.size)
                        val outFrames = outSamples / targetChannels
                        val targetArr = if (outSamples <= mixedBuf.size) mixedBuf else FloatArray(outSamples)

                        for (i in 0 until outSamples) {
                            val a = if (i < instStereo.size) instStereo[i] * instrumentalGain else 0f
                            val b = if (i < micStereo.size) micStereo[i] * micGain else 0f
                            val sum = a + b
                            targetArr[i] = if (abs(sum) > 0.95f) {
                                val sign = if (sum >= 0f) 1f else -1f
                                sign * (0.95f + 0.05f * tanh((abs(sum) - 0.95f) * 4f))
                            } else {
                                sum
                            }
                        }
                        writer.writeFrames(targetArr, outFrames)
                    }
                }
            }
        }
        return outputFile
    }
}
