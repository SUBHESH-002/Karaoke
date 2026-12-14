package com.desikaraoke.core.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs

data class MicMixerState(
    val isRecording: Boolean = false,
    val monitoringEnabled: Boolean = false,
    val micGain: Float = 1.0f,
    val micLevel: Float = 0f,
    val headphonesConnected: Boolean = false,
    val feedbackWarning: Boolean = false,
    val elapsedMs: Long = 0L
)

/**
 * Low-latency microphone capture, optional headphone live monitoring, and offline
 * instrumental+microphone mix export. Includes speaker feedback guard.
 */
class KaraokeMixerRecorder(private val context: Context) {

    companion object {
        const val SAMPLE_RATE = 44100
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(MicMixerState(headphonesConnected = areHeadphonesConnected()))
    val state: StateFlow<MicMixerState> = _state.asStateFlow()

    private var recordJob: Job? = null
    private var currentMicWav: File? = null

    fun refreshHeadphoneStatus(): Boolean {
        val connected = areHeadphonesConnected()
        _state.update {
            it.copy(
                headphonesConnected = connected,
                feedbackWarning = it.monitoringEnabled && !connected
            )
        }
        return connected
    }

    fun setMonitoringEnabled(enabled: Boolean) {
        val connected = areHeadphonesConnected()
        _state.update {
            it.copy(
                monitoringEnabled = enabled,
                headphonesConnected = connected,
                feedbackWarning = enabled && !connected
            )
        }
    }

    fun setMicGain(gain: Float) {
        _state.update { it.copy(micGain = gain.coerceIn(0f, 2f)) }
    }

    @SuppressLint("MissingPermission")
    fun startRecording(micTempFile: File) {
        if (_state.value.isRecording) return
        refreshHeadphoneStatus()
        micTempFile.parentFile?.mkdirs()
        currentMicWav = micTempFile

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            error("Unable to initialize microphone AudioRecord")
        }

        val trackBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val monitorTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(trackBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        _state.update { it.copy(isRecording = true, elapsedMs = 0L, micLevel = 0f) }

        recordJob = scope.launch {
            val startTime = System.currentTimeMillis()
            val shortBuf = ShortArray(minBuf / 2)
            val byteBuf = ByteArray(shortBuf.size * 2)
            var totalDataBytes = 0L

            try {
                RandomAccessFile(micTempFile, "rw").use { raf ->
                    raf.setLength(0)
                    WavUtils.writePcm16Header(raf, SAMPLE_RATE, 1, 0L)
                    recorder.startRecording()
                    monitorTrack.play()

                    while (isActive) {
                        val readShorts = recorder.read(shortBuf, 0, shortBuf.size)
                        if (readShorts > 0) {
                            val gain = _state.value.micGain
                            var peak = 0
                            for (i in 0 until readShorts) {
                                val scaled = (shortBuf[i] * gain).toInt().coerceIn(-32768, 32767)
                                shortBuf[i] = scaled.toShort()
                                val a = abs(scaled)
                                if (a > peak) peak = a
                                byteBuf[i * 2] = (scaled and 0xFF).toByte()
                                byteBuf[i * 2 + 1] = ((scaled ushr 8) and 0xFF).toByte()
                            }
                            raf.write(byteBuf, 0, readShorts * 2)
                            totalDataBytes += readShorts * 2L

                            // Only monitor if enabled AND headphones connected (prevents speaker howl)
                            if (_state.value.monitoringEnabled && areHeadphonesConnected()) {
                                monitorTrack.write(shortBuf, 0, readShorts, AudioTrack.WRITE_NON_BLOCKING)
                            }

                            _state.update {
                                it.copy(
                                    micLevel = (peak / 32768f).coerceIn(0f, 1f),
                                    elapsedMs = System.currentTimeMillis() - startTime
                                )
                            }
                        }
                    }

                    WavUtils.writePcm16Header(raf, SAMPLE_RATE, 1, totalDataBytes)
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                runCatching { monitorTrack.stop() }
                runCatching { monitorTrack.release() }
                _state.update { it.copy(isRecording = false, micLevel = 0f) }
            }
        }
    }

    suspend fun stopAndMix(
        instrumentalFile: File,
        outputMixFile: File,
        instrumentalGain: Float,
        micGain: Float
    ): File? = withContext(Dispatchers.IO) {
        val job = recordJob
        recordJob = null
        job?.cancel()
        job?.join()

        val micFile = currentMicWav ?: return@withContext null
        if (!micFile.exists() || micFile.length() <= 44L) return@withContext null

        val mixed = WavUtils.mixWavFiles(
            instrumentalFile = instrumentalFile,
            micFile = micFile,
            outputFile = outputMixFile,
            instrumentalGain = instrumentalGain,
            micGain = micGain
        )
        micFile.delete()
        mixed
    }

    fun cancelRecording() {
        recordJob?.cancel()
        recordJob = null
        currentMicWav?.delete()
        currentMicWav = null
        _state.update { it.copy(isRecording = false, micLevel = 0f, elapsedMs = 0L) }
    }

    private fun areHeadphonesConnected(): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { dev ->
            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
    }
}
