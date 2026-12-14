package com.desikaraoke.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.desikaraoke.app.worker.SongPreparationWorker
import com.desikaraoke.core.ai.AiConfigSnapshot
import com.desikaraoke.core.ai.AiSettingsStore
import com.desikaraoke.core.ai.BhojpuriLanguageCorrector
import com.desikaraoke.core.ai.CatalogModelSpec
import com.desikaraoke.core.ai.DeviceHardwareProfile
import com.desikaraoke.core.ai.DialectVocabulary
import com.desikaraoke.core.ai.LexiconSuggestion
import com.desikaraoke.core.ai.LrcCodec
import com.desikaraoke.core.ai.LyricsAligner
import com.desikaraoke.core.ai.ModelManager
import com.desikaraoke.core.ai.SeparationBackend
import com.desikaraoke.core.ai.SttBackend
import com.desikaraoke.core.common.IndexedLyricsTimeline
import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.KaraokeLyricsDocument
import com.desikaraoke.core.common.LyricLine
import com.desikaraoke.core.common.ProcessingStatus
import com.desikaraoke.core.database.ModelMetadataEntity
import com.desikaraoke.core.database.RecordingDao
import com.desikaraoke.core.database.RecordingSessionEntity
import com.desikaraoke.core.database.SongDao
import com.desikaraoke.core.database.SongEntity
import com.desikaraoke.core.media.AudioPlayerManager
import com.desikaraoke.core.media.DeviceAudioTrack
import com.desikaraoke.core.media.DeviceMusicScanner
import com.desikaraoke.core.media.KaraokeMixerRecorder
import com.desikaraoke.core.media.MicMixerState
import com.desikaraoke.core.media.PlaybackState
import com.desikaraoke.core.media.VideoAudioExtractor
import com.desikaraoke.core.storage.SongStorage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class ImportUiState(
    val isImporting: Boolean = false,
    val importProgress: Float = 0f,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songDao: SongDao,
    private val songStorage: SongStorage,
    private val extractor: VideoAudioExtractor,
    private val musicScanner: DeviceMusicScanner,
    private val modelManager: ModelManager,
    private val workManager: WorkManager
) : ViewModel() {

    val songs: StateFlow<List<SongEntity>> = songDao.observeAllSongs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _deviceTracks = MutableStateFlow<List<DeviceAudioTrack>>(emptyList())
    val deviceTracks: StateFlow<List<DeviceAudioTrack>> = _deviceTracks.asStateFlow()

    private val _hasAudioPermission = MutableStateFlow(musicScanner.hasAudioPermission())
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _isScanningDevice = MutableStateFlow(false)
    val isScanningDevice: StateFlow<Boolean> = _isScanningDevice.asStateFlow()

    private val _importState = MutableStateFlow(ImportUiState())
    val importState: StateFlow<ImportUiState> = _importState.asStateFlow()

    private val _selectedLanguage = MutableStateFlow(KaraokeLanguage.HINDI_DEVANAGARI)
    val selectedLanguage: StateFlow<KaraokeLanguage> = _selectedLanguage.asStateFlow()

    init {
        if (_hasAudioPermission.value) {
            refreshDeviceMusic()
        }
    }

    fun refreshDeviceMusic() {
        val granted = musicScanner.hasAudioPermission()
        _hasAudioPermission.value = granted
        if (!granted) return
        viewModelScope.launch {
            _isScanningDevice.value = true
            _deviceTracks.value = musicScanner.scanDeviceMusic()
            _isScanningDevice.value = false
        }
    }

    fun setLanguage(language: KaraokeLanguage) {
        _selectedLanguage.value = language
    }

    fun startKaraokeForDeviceTrack(
        track: DeviceAudioTrack,
        onNavigate: (songId: String, alreadyReady: Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val existing = songDao.getByOriginalUri(track.contentUri.toString())
            if (existing != null) {
                val status = ProcessingStatus.fromString(existing.processingStatus)
                if (status == ProcessingStatus.KARAOKE_READY) {
                    onNavigate(existing.id, true)
                    return@launch
                }
                if (status in setOf(
                        ProcessingStatus.IMPORTED,
                        ProcessingStatus.AUDIO_READY,
                        ProcessingStatus.FAILED,
                        ProcessingStatus.CANCELLED
                    )
                ) {
                    prepareSong(existing, _selectedLanguage.value)
                }
                onNavigate(existing.id, false)
                return@launch
            }

            _importState.value = ImportUiState(
                isImporting = true,
                importProgress = 0.2f,
                statusMessage = "Loading \"${track.title}\"..."
            )
            runCatching {
                val songId = UUID.randomUUID().toString()
                val rawExt = track.displayName.substringAfterLast('.', "mp3").lowercase()
                val copiedOriginal = songStorage.copyUriToSongOriginal(
                    songId = songId,
                    sourceUri = track.contentUri,
                    fallbackExtension = rawExt
                ) { p ->
                    _importState.update { it.copy(importProgress = (0.2f + p * 0.7f).coerceIn(0.2f, 0.9f)) }
                }

                val now = System.currentTimeMillis()
                val entity = SongEntity(
                    id = songId,
                    title = track.title,
                    originalUri = track.contentUri.toString(),
                    originalPath = copiedOriginal.absolutePath,
                    extractedAudioPath = null,
                    durationMs = track.durationMs,
                    fileType = rawExt,
                    vocalsPath = null,
                    instrumentalPath = null,
                    lyricsPath = null,
                    language = _selectedLanguage.value.code,
                    processingStatus = ProcessingStatus.IMPORTED.name,
                    processingProgress = 0.02f,
                    separationProgress = 0f,
                    transcriptionProgress = 0f,
                    stageMessage = "Queued for Karaoke AI...",
                    createdAt = now,
                    updatedAt = now
                )
                songDao.upsert(entity)
                SongPreparationWorker.enqueue(
                    workManager = workManager,
                    songId = songId,
                    language = _selectedLanguage.value,
                    whisperModelId = modelManager.getSelectedWhisperModelId()
                )
                entity
            }.onSuccess { entity ->
                _importState.value = ImportUiState(isImporting = false)
                onNavigate(entity.id, false)
            }.onFailure { err ->
                _importState.value = ImportUiState(
                    isImporting = false,
                    errorMessage = err.message ?: "Unable to read selected song"
                )
            }
        }
    }

    fun importMedia(
        uri: Uri,
        startAiImmediately: Boolean,
        onCreated: ((songId: String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            _importState.value = ImportUiState(isImporting = true, importProgress = 0.1f, statusMessage = "Copying media...")
            runCatching {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }

                val songId = UUID.randomUUID().toString()
                val displayName = songStorage.resolveDisplayName(uri) ?: "Imported Song"
                val rawExt = displayName.substringAfterLast('.', "mp3").lowercase()
                val cleanTitle = displayName.substringBeforeLast('.').ifBlank { displayName }

                val copiedOriginal = songStorage.copyUriToSongOriginal(
                    songId = songId,
                    sourceUri = uri,
                    fallbackExtension = rawExt
                ) { p ->
                    _importState.update { it.copy(importProgress = (0.1f + p * 0.7f).coerceIn(0.1f, 0.8f)) }
                }

                val meta = extractor.extractMetadata(copiedOriginal, cleanTitle)
                val now = System.currentTimeMillis()
                val entity = SongEntity(
                    id = songId,
                    title = meta.title ?: cleanTitle,
                    originalUri = uri.toString(),
                    originalPath = copiedOriginal.absolutePath,
                    extractedAudioPath = null,
                    durationMs = meta.durationMs,
                    fileType = rawExt,
                    vocalsPath = null,
                    instrumentalPath = null,
                    lyricsPath = null,
                    language = _selectedLanguage.value.code,
                    processingStatus = ProcessingStatus.IMPORTED.name,
                    processingProgress = 0.02f,
                    separationProgress = 0f,
                    transcriptionProgress = 0f,
                    stageMessage = if (startAiImmediately) "Queued for Karaoke AI..." else "Imported",
                    createdAt = now,
                    updatedAt = now
                )
                songDao.upsert(entity)

                if (startAiImmediately) {
                    SongPreparationWorker.enqueue(
                        workManager = workManager,
                        songId = songId,
                        language = _selectedLanguage.value,
                        whisperModelId = modelManager.getSelectedWhisperModelId()
                    )
                }
                entity
            }.onSuccess { song ->
                _importState.value = ImportUiState(
                    isImporting = false,
                    importProgress = 1f,
                    statusMessage = "Imported \"${song.title}\""
                )
                onCreated?.invoke(song.id)
            }.onFailure { err ->
                _importState.value = ImportUiState(
                    isImporting = false,
                    errorMessage = err.message ?: "Failed to import file"
                )
            }
        }
    }

    fun observeSong(songId: String): Flow<SongEntity?> = songDao.observeSong(songId)

    fun prepareSong(song: SongEntity, language: KaraokeLanguage = KaraokeLanguage.fromCode(song.language)) {
        SongPreparationWorker.enqueue(
            workManager = workManager,
            songId = song.id,
            language = language,
            whisperModelId = modelManager.getSelectedWhisperModelId()
        )
    }

    fun cancelPreparation(songId: String) {
        SongPreparationWorker.cancel(workManager, songId)
        viewModelScope.launch {
            songDao.updateStageProgress(
                songId = songId,
                status = ProcessingStatus.CANCELLED.name,
                progress = 0f,
                separationProgress = 0f,
                transcriptionProgress = 0f,
                stageMessage = "Cancelled",
                errorMessage = "Cancelled"
            )
        }
    }

    fun deleteSong(songId: String) {
        viewModelScope.launch {
            SongPreparationWorker.cancel(workManager, songId)
            songStorage.deleteSongFiles(songId)
            songDao.deleteById(songId)
        }
    }

    fun exportInstrumental(song: SongEntity, targetUri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val path = song.instrumentalPath ?: song.extractedAudioPath
            val ok = path?.let { songStorage.exportFileToUri(File(it), targetUri) } ?: false
            onResult(ok)
        }
    }

    fun clearImportMessage() {
        _importState.update { it.copy(statusMessage = null, errorMessage = null) }
    }
}

data class PlayerUiState(
    val song: SongEntity? = null,
    val lyricsDoc: KaraokeLyricsDocument? = null,
    val activePosition: IndexedLyricsTimeline.ActivePosition = IndexedLyricsTimeline.ActivePosition(-1, -1, null, null, null, 0f),
    val prevLine: LyricLine? = null,
    val upcomingLines: List<LyricLine> = emptyList(),
    val playback: PlaybackState = PlaybackState(),
    val mic: MicMixerState = MicMixerState(),
    val isVoiceRecognized: Boolean = false,
    val singingScore: Int = 0,
    val recordings: List<RecordingSessionEntity> = emptyList(),
    val isMixingRecording: Boolean = false,
    val lastRecordingMessage: String? = null
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val songDao: SongDao,
    private val recordingDao: RecordingDao,
    private val songStorage: SongStorage,
    private val playerManager: AudioPlayerManager,
    private val mixerRecorder: KaraokeMixerRecorder
) : ViewModel() {

    private val _songId = MutableStateFlow<String?>(null)
    private val _song = MutableStateFlow<SongEntity?>(null)
    private val _lyricsDoc = MutableStateFlow<KaraokeLyricsDocument?>(null)
    private val _timeline = MutableStateFlow(IndexedLyricsTimeline(emptyList()))
    private val _recordings = MutableStateFlow<List<RecordingSessionEntity>>(emptyList())
    private val _isMixing = MutableStateFlow(false)
    private val _message = MutableStateFlow<String?>(null)
    private val _singingScore = MutableStateFlow(0)
    private var lastScoredBucket = -1L

    val uiState: StateFlow<PlayerUiState> = combine(
        _song,
        _lyricsDoc,
        playerManager.state,
        mixerRecorder.state,
        combine(_recordings, _isMixing, _message) { r, m, msg -> Triple(r, m, msg) }
    ) { song, doc, playback, mic, extra ->
        val tl = _timeline.value
        val active = tl.findAt(playback.positionMs / 1000.0)
        val lines = tl.lines
        val prevLine = if (active.lineIndex > 0) lines.getOrNull(active.lineIndex - 1) else null
        val upcomingStart = if (active.lineIndex >= 0) active.lineIndex + 1 else {
            val idx = lines.indexOfFirst { it.startSec >= playback.positionMs / 1000.0 }
            if (idx >= 0) idx else lines.size
        }
        val upcoming = if (upcomingStart in lines.indices) {
            lines.subList(upcomingStart, (upcomingStart + 2).coerceAtMost(lines.size))
        } else emptyList()

        val voiceActive = mic.isRecording && mic.micLevel > 0.045f
        if (voiceActive && active.line != null && playback.isPlaying) {
            val bucket = playback.positionMs / 500L
            if (bucket != lastScoredBucket) {
                lastScoredBucket = bucket
                _singingScore.update { (it + 2).coerceAtMost(100) }
            }
        }

        PlayerUiState(
            song = song,
            lyricsDoc = doc,
            activePosition = active,
            prevLine = prevLine,
            upcomingLines = upcoming,
            playback = playback,
            mic = mic,
            isVoiceRecognized = voiceActive,
            singingScore = _singingScore.value,
            recordings = extra.first,
            isMixingRecording = extra.second,
            lastRecordingMessage = extra.third
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlayerUiState())

    fun loadSong(songId: String) {
        if (_songId.value == songId && _song.value != null) {
            refreshLyrics(songId)
            _song.value?.let { bindAudioForSong(it) }
            return
        }
        _songId.value = songId
        _singingScore.value = 0
        lastScoredBucket = -1L

        viewModelScope.launch {
            songDao.observeSong(songId).collect { entity ->
                val prevSong = _song.value
                _song.value = entity
                if (entity != null && (prevSong == null || prevSong.instrumentalPath != entity.instrumentalPath || playerManager.state.value.loadedTitle != entity.title)) {
                    bindAudioForSong(entity)
                }
            }
        }

        viewModelScope.launch {
            recordingDao.observeForSong(songId).collect { list ->
                _recordings.value = list
            }
        }

        refreshLyrics(songId)
    }

    private fun bindAudioForSong(entity: SongEntity) {
        val inst = entity.instrumentalPath?.let(::File)?.takeIf { it.exists() }
        val voc = entity.vocalsPath?.let(::File)?.takeIf { it.exists() }
        val extracted = entity.extractedAudioPath?.let(::File)?.takeIf { it.exists() }
        val original = File(entity.originalPath)

        if (inst != null) {
            playerManager.loadDualStems(inst, voc, entity.title)
        } else if (extracted != null) {
            playerManager.loadSingleTrack(extracted, entity.title)
        } else if (original.exists()) {
            playerManager.loadSingleTrack(original, entity.title)
        }
    }

    fun refreshLyrics(songId: String) {
        viewModelScope.launch {
            val doc = songStorage.loadKaraokeDocument(songId)
            _lyricsDoc.value = doc
            _timeline.value = IndexedLyricsTimeline(doc?.lines ?: emptyList())
        }
    }

    fun togglePlayPause() = playerManager.togglePlayPause()
    fun seekTo(ms: Long) = playerManager.seekTo(ms)
    fun setInstrumentalVolume(v: Float) = playerManager.setInstrumentalVolume(v)
    fun setOriginalVocalEnabled(enabled: Boolean) = playerManager.setOriginalVocalEnabled(enabled)
    fun setOriginalVocalVolume(v: Float) = playerManager.setOriginalVocalVolume(v)
    fun setPitchSemitones(st: Float) = playerManager.setPitchSemitones(st)
    fun setSpeed(speed: Float) = playerManager.setSpeed(speed)
    fun setMicMonitoring(enabled: Boolean) = mixerRecorder.setMonitoringEnabled(enabled)
    fun setMicGain(gain: Float) = mixerRecorder.setMicGain(gain)

    fun toggleRecording() {
        val song = _song.value ?: return
        if (mixerRecorder.state.value.isRecording) {
            viewModelScope.launch {
                _isMixing.value = true
                val backing = song.instrumentalPath?.let(::File)?.takeIf { it.exists() }
                    ?: song.extractedAudioPath?.let(::File)?.takeIf { it.exists() }
                val outFile = songStorage.newRecordingFile(song.id)

                val mixed = if (backing != null) {
                    mixerRecorder.stopAndMix(
                        instrumentalFile = backing,
                        outputMixFile = outFile,
                        instrumentalGain = playerManager.state.value.instrumentalVolume,
                        micGain = mixerRecorder.state.value.micGain
                    )
                } else {
                    mixerRecorder.cancelRecording()
                    null
                }

                if (mixed != null && mixed.exists()) {
                    val rec = RecordingSessionEntity(
                        id = UUID.randomUUID().toString(),
                        songId = song.id,
                        title = "${song.title} Mix",
                        filePath = mixed.absolutePath,
                        durationMs = playerManager.state.value.positionMs,
                        createdAt = System.currentTimeMillis()
                    )
                    recordingDao.upsert(rec)
                    _message.value = "Saved recording: ${mixed.name}"
                } else {
                    _message.value = "Recording stopped"
                }
                _isMixing.value = false
            }
        } else {
            val micTemp = File(songStorage.recordingsDir(song.id), "mic_capture_tmp.wav")
            mixerRecorder.startRecording(micTemp)
            if (!playerManager.state.value.isPlaying) {
                playerManager.seekTo(0L)
                playerManager.play()
            }
        }
    }

    fun playRecording(recording: RecordingSessionEntity) {
        val file = File(recording.filePath)
        if (file.exists()) {
            playerManager.loadSingleTrack(file, recording.title)
            playerManager.play()
        }
    }

    fun exportRecording(recording: RecordingSessionEntity, destUri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = songStorage.exportFileToUri(File(recording.filePath), destUri)
            onDone(ok)
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}

data class LyricsEditorUiState(
    val song: SongEntity? = null,
    val lines: List<LyricLine> = emptyList(),
    val language: KaraokeLanguage = KaraokeLanguage.HINDI_DEVANAGARI,
    val suggestions: List<LexiconSuggestion> = emptyList(),
    val isTapSyncActive: Boolean = false,
    val tapSyncIndex: Int = 0,
    val playback: PlaybackState = PlaybackState(),
    val statusMessage: String? = null
)

@HiltViewModel
class LyricsEditorViewModel @Inject constructor(
    private val songDao: SongDao,
    private val songStorage: SongStorage,
    private val corrector: BhojpuriLanguageCorrector,
    private val aligner: LyricsAligner,
    private val playerManager: AudioPlayerManager
) : ViewModel() {

    private val _state = MutableStateFlow(LyricsEditorUiState())
    val uiState: StateFlow<LyricsEditorUiState> = combine(_state, playerManager.state) { s, p ->
        s.copy(playback = p)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LyricsEditorUiState())

    fun load(songId: String) {
        viewModelScope.launch {
            val song = songDao.getSong(songId)
            val doc = songStorage.loadKaraokeDocument(songId)
            val lang = KaraokeLanguage.fromCode(doc?.languageCode ?: song?.language)
            val lines = doc?.lines ?: emptyList()
            val suggestions = corrector.findSuggestions(lines.map { it.text }, lang)
            _state.update {
                it.copy(
                    song = song,
                    lines = lines,
                    language = lang,
                    suggestions = suggestions
                )
            }
            if (song != null) {
                val track = song.vocalsPath?.let(::File)?.takeIf { it.exists() }
                    ?: song.extractedAudioPath?.let(::File)?.takeIf { it.exists() }
                if (track != null) {
                    playerManager.loadSingleTrack(track, song.title)
                }
            }
        }
    }

    fun updateLineText(index: Int, newText: String) {
        val current = _state.value.lines.toMutableList()
        val target = current.getOrNull(index) ?: return
        current[index] = aligner.buildTimedLine(target.id, newText, target.startSec, target.endSec)
        refreshLines(current)
    }

    fun shiftLineStart(index: Int, deltaSec: Double) {
        val current = _state.value.lines.toMutableList()
        val target = current.getOrNull(index) ?: return
        val newStart = (target.startSec + deltaSec).coerceAtLeast(0.0)
        val newEnd = target.endSec.coerceAtLeast(newStart + 0.4)
        current[index] = aligner.buildTimedLine(target.id, target.text, newStart, newEnd)
        refreshLines(current)
    }

    fun addLine(text: String = "New lyric line") {
        val current = _state.value.lines.toMutableList()
        val lastEnd = current.lastOrNull()?.endSec ?: 0.5
        current += aligner.buildTimedLine("line_${System.currentTimeMillis()}", text, lastEnd + 0.2, lastEnd + 3.0)
        refreshLines(current)
    }

    fun removeLine(index: Int) {
        val current = _state.value.lines.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            refreshLines(current)
        }
    }

    fun applySuggestion(suggestion: LexiconSuggestion) {
        val line = _state.value.lines.getOrNull(suggestion.lineIndex) ?: return
        val updated = line.text.replace(suggestion.originalWord, suggestion.suggestedWord)
        updateLineText(suggestion.lineIndex, updated)
    }

    fun setLanguage(lang: KaraokeLanguage) {
        _state.update {
            it.copy(
                language = lang,
                suggestions = corrector.findSuggestions(it.lines.map { l -> l.text }, lang)
            )
        }
    }

    fun pasteAndAutoAlign(rawText: String) {
        val song = _state.value.song ?: return
        viewModelScope.launch {
            val vocalsFile = song.vocalsPath?.let(::File)
                ?: song.extractedAudioPath?.let(::File)
                ?: File(song.originalPath)
            val fallbackDur = (song.durationMs / 1000.0).coerceAtLeast(15.0)
            val aligned = aligner.alignLinesToVocals(rawText, vocalsFile, fallbackDur)
            refreshLines(aligned)
            _state.update { it.copy(statusMessage = "Aligned ${aligned.size} lines to vocal energy") }
        }
    }

    fun startTapSync() {
        if (_state.value.lines.isEmpty()) return
        _state.update { it.copy(isTapSyncActive = true, tapSyncIndex = 0) }
        playerManager.seekTo(0L)
        playerManager.play()
    }

    fun tapSyncNextLine() {
        val idx = _state.value.tapSyncIndex
        val lines = _state.value.lines.toMutableList()
        if (idx !in lines.indices) {
            stopTapSync()
            return
        }
        val nowSec = playerManager.state.value.positionMs / 1000.0
        if (idx > 0) {
            val prev = lines[idx - 1]
            val prevEnd = (nowSec - 0.05).coerceAtLeast(prev.startSec + 0.35)
            lines[idx - 1] = aligner.buildTimedLine(prev.id, prev.text, prev.startSec, prevEnd)
        }
        val cur = lines[idx]
        lines[idx] = aligner.buildTimedLine(cur.id, cur.text, nowSec, (nowSec + 3.0))

        val nextIdx = idx + 1
        refreshLines(lines)
        if (nextIdx >= lines.size) {
            stopTapSync()
        } else {
            _state.update { it.copy(tapSyncIndex = nextIdx) }
        }
    }

    fun stopTapSync() {
        playerManager.pause()
        _state.update { it.copy(isTapSyncActive = false) }
    }

    fun importLrcContent(content: String) {
        val song = _state.value.song ?: return
        val doc = LrcCodec.parseLrc(song.id, content)
        refreshLines(doc.lines)
        _state.update { it.copy(statusMessage = "Imported ${doc.lines.size} timed lines from LRC") }
    }

    fun save() {
        val song = _state.value.song ?: return
        viewModelScope.launch {
            val doc = KaraokeLyricsDocument(
                songId = song.id,
                languageCode = _state.value.language.code,
                preserveDialect = _state.value.language.preserveDialect,
                lines = _state.value.lines,
                updatedAtMs = System.currentTimeMillis()
            )
            val jsonFile = songStorage.saveKaraokeDocument(doc)
            songStorage.lyricsLrcFile(song.id).writeText(LrcCodec.toEnhancedLrc(doc), Charsets.UTF_8)
            songDao.upsert(
                song.copy(
                    lyricsPath = jsonFile.absolutePath,
                    language = doc.languageCode,
                    updatedAt = System.currentTimeMillis()
                )
            )
            _state.update { it.copy(statusMessage = "Saved karaoke lyrics & Enhanced LRC") }
        }
    }

    fun exportLrc(uri: Uri, enhanced: Boolean, onDone: (Boolean) -> Unit) {
        val song = _state.value.song ?: return
        viewModelScope.launch {
            val doc = KaraokeLyricsDocument(
                songId = song.id,
                languageCode = _state.value.language.code,
                preserveDialect = _state.value.language.preserveDialect,
                lines = _state.value.lines,
                updatedAtMs = System.currentTimeMillis()
            )
            val text = if (enhanced) LrcCodec.toEnhancedLrc(doc) else LrcCodec.toStandardLrc(doc.lines)
            onDone(songStorage.exportTextToUri(text, uri))
        }
    }

    fun exportTxt(uri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val text = LrcCodec.toPlainText(_state.value.lines)
            onDone(songStorage.exportTextToUri(text, uri))
        }
    }

    fun clearMessage() = _state.update { it.copy(statusMessage = null) }

    private fun refreshLines(lines: List<LyricLine>) {
        val lang = _state.value.language
        _state.update {
            it.copy(
                lines = lines,
                suggestions = corrector.findSuggestions(lines.map { l -> l.text }, lang)
            )
        }
    }
}

data class SettingsUiState(
    val hardwareProfile: DeviceHardwareProfile? = null,
    val aiConfig: AiConfigSnapshot? = null,
    val specs: List<CatalogModelSpec> = emptyList(),
    val downloadedIds: Set<String> = emptySet(),
    val selectedWhisperModelId: String = "whisper-tiny-q5",
    val downloadProgress: Map<String, Float> = emptyMap(),
    val vocabulary: DialectVocabulary = DialectVocabulary(),
    val message: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val modelManager: ModelManager,
    private val aiSettingsStore: AiSettingsStore,
    private val corrector: BhojpuriLanguageCorrector
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            modelManager.syncCatalogToDb()
            val profile = modelManager.getDeviceProfile()
            val specs = modelManager.loadCatalogSpecs()
            val vocab = corrector.loadVocabulary()
            val selectedWhisper = modelManager.getSelectedWhisperModelId()
            val cfg = aiSettingsStore.snapshot()
            _state.update {
                it.copy(
                    hardwareProfile = profile,
                    aiConfig = cfg,
                    specs = specs,
                    selectedWhisperModelId = selectedWhisper,
                    vocabulary = vocab
                )
            }
            modelManager.observeModels().collect { entities: List<ModelMetadataEntity> ->
                val downloaded = entities.filter { it.isDownloaded }.map { it.id }.toSet()
                _state.update { it.copy(downloadedIds = downloaded) }
            }
        }
    }

    fun setSeparationBackend(backend: SeparationBackend) {
        aiSettingsStore.setSeparationBackend(backend)
        _state.update { it.copy(aiConfig = aiSettingsStore.snapshot(), message = "Separation: ${backend.label}") }
    }

    fun setSttBackend(backend: SttBackend) {
        aiSettingsStore.setSttBackend(backend)
        _state.update { it.copy(aiConfig = aiSettingsStore.snapshot(), message = "Lyrics STT: ${backend.label}") }
    }

    fun setAutoDownload(enabled: Boolean) {
        aiSettingsStore.setAutoDownloadOnKaraoke(enabled)
        _state.update { it.copy(aiConfig = aiSettingsStore.snapshot()) }
    }

    fun saveApiKeys(groq: String, openAi: String, gemini: String) {
        aiSettingsStore.setGroqApiKey(groq)
        aiSettingsStore.setOpenAiApiKey(openAi)
        aiSettingsStore.setGeminiApiKey(gemini)
        _state.update { it.copy(aiConfig = aiSettingsStore.snapshot(), message = "API keys saved locally") }
    }

    fun selectWhisperModel(spec: CatalogModelSpec) {
        if (spec.category != "transcription") return
        modelManager.setSelectedWhisperModelId(spec.id)
        _state.update { it.copy(selectedWhisperModelId = spec.id, message = "Active ASR model: ${spec.name}") }
    }

    fun downloadModel(spec: CatalogModelSpec) {
        viewModelScope.launch {
            _state.update { it.copy(downloadProgress = it.downloadProgress + (spec.id to 0.01f), message = null) }
            val result = modelManager.downloadModel(spec) { p ->
                _state.update { it.copy(downloadProgress = it.downloadProgress + (spec.id to p)) }
            }
            _state.update { st ->
                val msg = if (result.isSuccess) {
                    "Downloaded ${spec.name}"
                } else {
                    "Download failed: ${result.exceptionOrNull()?.message}"
                }
                st.copy(
                    downloadProgress = st.downloadProgress - spec.id,
                    message = msg
                )
            }
        }
    }

    fun deleteModel(spec: CatalogModelSpec) {
        viewModelScope.launch {
            modelManager.deleteModel(spec)
            _state.update { it.copy(message = "Deleted ${spec.name}") }
        }
    }

    fun addVocabularyWord(word: String) {
        val clean = word.trim()
        if (clean.isBlank()) return
        val current = _state.value.vocabulary
        if (clean in current.vocabulary) return
        val updated = current.copy(vocabulary = current.vocabulary + clean)
        corrector.saveVocabulary(updated)
        _state.update { it.copy(vocabulary = updated, message = "Added \"$clean\" to Bhojpuri dictionary") }
    }

    fun removeVocabularyWord(word: String) {
        val current = _state.value.vocabulary
        val updated = current.copy(vocabulary = current.vocabulary - word)
        corrector.saveVocabulary(updated)
        _state.update { it.copy(vocabulary = updated) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}
