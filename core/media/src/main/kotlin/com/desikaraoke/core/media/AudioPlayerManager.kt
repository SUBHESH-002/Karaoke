package com.desikaraoke.core.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.pow

data class PlaybackState(
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val instrumentalVolume: Float = 1.0f,
    val originalVocalVolume: Float = 0.0f,
    val originalVocalEnabled: Boolean = false,
    val hasSeparateStems: Boolean = false,
    val pitchSemitones: Float = 0f,
    val speed: Float = 1.0f,
    val loadedTitle: String = ""
)

/**
 * Manages single-track playback (Phase 1) and dual-stem synchronized karaoke playback
 * (instrumental + optional original vocal blend, plus pitch/key and speed controls).
 */
class AudioPlayerManager(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val primaryPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build()
    private val vocalPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build()

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var positionJob: Job? = null
    private var dualStemActive = false

    init {
        primaryPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) startTicker() else stopTicker()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = primaryPlayer.duration.takeIf { it > 0 } ?: _state.value.durationMs
                _state.update { it.copy(durationMs = dur) }
            }
        })
    }

    fun loadSingleTrack(file: File, title: String) {
        loadSingleUri(Uri.fromFile(file), title)
    }

    fun loadSingleUri(uri: Uri, title: String) {
        dualStemActive = false
        vocalPlayer.stop()
        vocalPlayer.clearMediaItems()

        primaryPlayer.setMediaItem(MediaItem.fromUri(uri))
        primaryPlayer.volume = _state.value.instrumentalVolume
        primaryPlayer.prepare()
        applyPlaybackParameters()
        _state.update {
            it.copy(
                hasSeparateStems = false,
                loadedTitle = title,
                positionMs = 0L
            )
        }
    }

    fun loadDualStems(
        instrumentalFile: File,
        vocalsFile: File?,
        title: String
    ) {
        primaryPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(instrumentalFile)))
        primaryPlayer.volume = _state.value.instrumentalVolume
        primaryPlayer.prepare()

        if (vocalsFile != null && vocalsFile.exists()) {
            dualStemActive = true
            vocalPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(vocalsFile)))
            vocalPlayer.volume = if (_state.value.originalVocalEnabled) {
                _state.value.originalVocalVolume.coerceAtLeast(0.6f)
            } else 0f
            vocalPlayer.prepare()
        } else {
            dualStemActive = false
            vocalPlayer.stop()
            vocalPlayer.clearMediaItems()
        }

        applyPlaybackParameters()
        _state.update {
            it.copy(
                hasSeparateStems = dualStemActive,
                loadedTitle = title,
                positionMs = 0L
            )
        }
    }

    fun play() {
        primaryPlayer.play()
        if (dualStemActive) {
            vocalPlayer.seekTo(primaryPlayer.currentPosition)
            vocalPlayer.play()
        }
    }

    fun pause() {
        primaryPlayer.pause()
        if (dualStemActive) {
            vocalPlayer.pause()
        }
    }

    fun togglePlayPause() {
        if (primaryPlayer.isPlaying) pause() else play()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        primaryPlayer.seekTo(clamped)
        if (dualStemActive) {
            vocalPlayer.seekTo(clamped)
        }
        _state.update { it.copy(positionMs = clamped) }
    }

    fun setInstrumentalVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        primaryPlayer.volume = v
        _state.update { it.copy(instrumentalVolume = v) }
    }

    fun setOriginalVocalEnabled(enabled: Boolean) {
        val vol = if (enabled) _state.value.originalVocalVolume.coerceAtLeast(0.65f) else 0f
        if (dualStemActive) {
            vocalPlayer.volume = vol
        }
        _state.update {
            it.copy(
                originalVocalEnabled = enabled,
                originalVocalVolume = if (enabled) vol else it.originalVocalVolume
            )
        }
    }

    fun setOriginalVocalVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        if (dualStemActive) {
            vocalPlayer.volume = if (_state.value.originalVocalEnabled || v > 0.01f) v else 0f
        }
        _state.update {
            it.copy(
                originalVocalVolume = v,
                originalVocalEnabled = v > 0.01f
            )
        }
    }

    fun setPitchSemitones(semitones: Float) {
        val clamped = semitones.coerceIn(-6f, 6f)
        _state.update { it.copy(pitchSemitones = clamped) }
        applyPlaybackParameters()
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 1.25f)
        _state.update { it.copy(speed = clamped) }
        applyPlaybackParameters()
    }

    private fun applyPlaybackParameters() {
        val pitchFactor = 2.0.pow(_state.value.pitchSemitones.toDouble() / 12.0).toFloat()
        val params = PlaybackParameters(_state.value.speed, pitchFactor)
        primaryPlayer.playbackParameters = params
        if (dualStemActive) {
            vocalPlayer.playbackParameters = params
        }
    }

    private fun startTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                val pos = primaryPlayer.currentPosition.coerceAtLeast(0L)
                val dur = primaryPlayer.duration.takeIf { it > 0 } ?: _state.value.durationMs
                if (dualStemActive && abs(vocalPlayer.currentPosition - pos) > 45L) {
                    vocalPlayer.seekTo(pos)
                }
                _state.update { it.copy(positionMs = pos, durationMs = dur) }
                delay(32L) // ~30 FPS for crisp word-level karaoke highlighting
            }
        }
    }

    private fun stopTicker() {
        positionJob?.cancel()
        positionJob = null
    }

    fun release() {
        stopTicker()
        primaryPlayer.release()
        vocalPlayer.release()
    }
}
