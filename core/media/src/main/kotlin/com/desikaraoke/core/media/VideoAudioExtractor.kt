package com.desikaraoke.core.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

data class MediaMetadataInfo(
    val title: String?,
    val artist: String?,
    val durationMs: Long,
    val mimeType: String?
)

class VideoAudioExtractor(private val context: Context) {

    companion object {
        const val CANONICAL_SAMPLE_RATE = 44100
        const val CANONICAL_CHANNELS = 2
    }

    suspend fun extractMetadata(file: File, fallbackTitle: String): MediaMetadataInfo = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
            val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val durationMs = durationStr?.toLongOrNull() ?: 0L
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            MediaMetadataInfo(title = title, artist = artist, durationMs = durationMs, mimeType = mime)
        } catch (_: Throwable) {
            MediaMetadataInfo(title = fallbackTitle, artist = null, durationMs = 0L, mimeType = null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Decodes any Android-supported audio or video container (MP3, WAV, M4A, MP4, MKV, AAC, OGG)
     * into a canonical 44,100 Hz Stereo 16-bit PCM WAV file suitable for ONNX separation & Whisper.
     */
    suspend fun decodeToCanonicalWav(
        inputFile: File,
        outputWavFile: File,
        onProgress: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        if (inputFile.extension.equals("wav", ignoreCase = true)) {
            val wav = WavUtils.readWav(inputFile)
            val resampled = WavUtils.resampleInterleaved(
                input = wav.samples,
                inputSampleRate = wav.sampleRate,
                inputChannels = wav.channels,
                targetSampleRate = CANONICAL_SAMPLE_RATE,
                targetChannels = CANONICAL_CHANNELS
            )
            val normalized = WavUtils.normalizePeak(resampled)
            WavUtils.writeWavFloatPcm16(outputWavFile, CANONICAL_SAMPLE_RATE, CANONICAL_CHANNELS, normalized)
            onProgress(1f)
            return@withContext outputWavFile
        }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        outputWavFile.parentFile?.mkdirs()
        val tempRawFile = File(outputWavFile.parentFile, "${outputWavFile.nameWithoutExtension}.tmp.wav")

        try {
            extractor.setDataSource(inputFile.absolutePath)
            val audioTrackIndex = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track found in ${inputFile.name}")

            extractor.selectTrack(audioTrackIndex)
            val format = extractor.getTrackFormat(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: error("Missing audio MIME type")
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else 1L

            var sourceSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else CANONICAL_SAMPLE_RATE
            var sourceChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else CANONICAL_CHANNELS

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            RandomAccessFile(tempRawFile, "rw").use { raf ->
                raf.setLength(0)
                WavUtils.writePcm16Header(raf, sourceSampleRate, sourceChannels, 0L)
                var totalPcmBytes = 0L

                while (!outputDone) {
                    coroutineContext.ensureActive()

                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                inBuf.clear()
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inIdx,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    val pts = extractor.sampleTime
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                    extractor.advance()
                                    if (durationUs > 1L && pts > 0L) {
                                        onProgress((pts.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.9f))
                                    }
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFormat = codec.outputFormat
                            if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sourceSampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                sourceChannels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val bytes = ByteArray(bufferInfo.size)
                                outBuf.get(bytes)
                                raf.write(bytes)
                                totalPcmBytes += bytes.size
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }

                WavUtils.writePcm16Header(raf, sourceSampleRate, sourceChannels, totalPcmBytes)
            }

            // Resample/normalize to canonical 44.1 kHz Stereo
            if (sourceSampleRate == CANONICAL_SAMPLE_RATE && sourceChannels == CANONICAL_CHANNELS) {
                if (outputWavFile.exists()) outputWavFile.delete()
                tempRawFile.renameTo(outputWavFile)
            } else {
                val decoded = WavUtils.readWav(tempRawFile)
                val canonical = WavUtils.resampleInterleaved(
                    input = decoded.samples,
                    inputSampleRate = decoded.sampleRate,
                    inputChannels = decoded.channels,
                    targetSampleRate = CANONICAL_SAMPLE_RATE,
                    targetChannels = CANONICAL_CHANNELS
                )
                val normalized = WavUtils.normalizePeak(canonical)
                WavUtils.writeWavFloatPcm16(outputWavFile, CANONICAL_SAMPLE_RATE, CANONICAL_CHANNELS, normalized)
                tempRawFile.delete()
            }

            onProgress(1f)
            outputWavFile
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            if (tempRawFile.exists()) tempRawFile.delete()
        }
    }

    /**
     * Fast compressed-stream extraction from MP4 -> M4A when no decoding is needed.
     * Fixes the KEY_MAX_INPUT_SIZE NPE present in naive implementations.
     */
    suspend fun remuxAudioTrack(inputUri: Uri, outputM4aFile: File): File = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, inputUri, null)
            val audioTrack = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track found")

            extractor.selectTrack(audioTrack)
            val format = extractor.getTrackFormat(audioTrack)
            val maxSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
            } else {
                1024 * 1024
            }

            outputM4aFile.parentFile?.mkdirs()
            muxer = MediaMuxer(outputM4aFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outputTrack = muxer.addTrack(format)
            muxer.start()

            val buffer = ByteBuffer.allocate(maxSize).order(ByteOrder.nativeOrder())
            val info = MediaCodec.BufferInfo()
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(outputTrack, buffer, info)
                extractor.advance()
            }
            outputM4aFile
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }
}
