package com.desikaraoke.app.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.desikaraoke.core.ai.AiSettingsStore
import com.desikaraoke.core.ai.LrcCodec
import com.desikaraoke.core.ai.LyricsTranscriber
import com.desikaraoke.core.ai.ModelManager
import com.desikaraoke.core.ai.SeparationBackend
import com.desikaraoke.core.ai.SttBackend
import com.desikaraoke.core.ai.VocalSeparator
import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.KaraokeLyricsDocument
import com.desikaraoke.core.common.ProcessingStatus
import com.desikaraoke.core.database.SongDao
import com.desikaraoke.core.media.VideoAudioExtractor
import com.desikaraoke.core.storage.ModelStorage
import com.desikaraoke.core.storage.SongStorage
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.File

@HiltWorker
class SongPreparationWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val songDao: SongDao,
    private val songStorage: SongStorage,
    private val modelStorage: ModelStorage,
    private val modelManager: ModelManager,
    private val aiSettingsStore: AiSettingsStore,
    private val extractor: VideoAudioExtractor,
    private val vocalSeparator: VocalSeparator,
    private val transcriber: LyricsTranscriber
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val songId = inputData.getString(KEY_SONG_ID) ?: return Result.failure()
        val languageCode = inputData.getString(KEY_LANGUAGE) ?: KaraokeLanguage.HINDI_DEVANAGARI.code
        val requestedWhisperId = inputData.getString(KEY_WHISPER_MODEL)
        val language = KaraokeLanguage.fromCode(languageCode)

        val song = songDao.getSong(songId) ?: return Result.failure()
        val aiConfig = aiSettingsStore.snapshot()

        setForeground(createForegroundInfo(song.title, "Starting Karaoke preparation...", 3))

        return try {
            // Stage 0: Decode/normalize audio to 44.1 kHz Stereo WAV
            val extractedWav = songStorage.extractedWavFile(songId)
            var lastSepPct = -1
            var lastTransPct = -1

            if (!extractedWav.exists() || extractedWav.length() <= 44L) {
                songDao.updateStageProgress(
                    songId = songId,
                    status = ProcessingStatus.EXTRACTING_AUDIO.name,
                    progress = 0.05f,
                    separationProgress = 0.02f,
                    transcriptionProgress = 0f,
                    stageMessage = "Decoding audio track..."
                )
                setForeground(createForegroundInfo(song.title, "Decoding audio track...", 8))
                extractor.decodeToCanonicalWav(File(song.originalPath), extractedWav) { p ->
                    val sep = (p * 0.15f).coerceIn(0.02f, 0.15f)
                    val pct = (sep * 100).toInt()
                    if (pct - lastSepPct >= 5) {
                        lastSepPct = pct
                        runBlocking {
                            songDao.updateStageProgress(
                                songId = songId,
                                status = ProcessingStatus.EXTRACTING_AUDIO.name,
                                progress = sep * 0.5f,
                                separationProgress = sep,
                                transcriptionProgress = 0f,
                                stageMessage = "Decoding audio track..."
                            )
                        }
                    }
                }
            }

            val meta = extractor.extractMetadata(extractedWav, song.title)
            val updatedAfterAudio = song.copy(
                extractedAudioPath = extractedWav.absolutePath,
                durationMs = if (meta.durationMs > 0) meta.durationMs else song.durationMs,
                processingStatus = ProcessingStatus.AUDIO_READY.name,
                processingProgress = 0.10f,
                separationProgress = 0.15f,
                transcriptionProgress = 0f,
                stageMessage = "Audio ready",
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            songDao.upsert(updatedAfterAudio)

            // Auto-download compact 2 GB RAM AI models on first Karaoke run if enabled
            val specs = modelManager.loadCatalogSpecs()
            if (aiConfig.autoDownloadOnKaraoke) {
                if (aiConfig.separationBackend == SeparationBackend.ON_DEVICE_MDX &&
                    !modelStorage.isModelPresent("separation", "UVR_MDXNET_KARA_2.onnx")
                ) {
                    val mdxSpec = specs.firstOrNull { it.id == "uvr-mdxnet-karaoke-2" }
                    if (mdxSpec != null) {
                        songDao.updateStageProgress(
                            songId = songId,
                            status = ProcessingStatus.SEPARATING.name,
                            progress = 0.12f,
                            separationProgress = 0.16f,
                            transcriptionProgress = 0f,
                            stageMessage = "Downloading MDX-Net AI model (~53 MB)..."
                        )
                        setForeground(createForegroundInfo(song.title, "Downloading MDX-Net AI model...", 15))
                        modelManager.downloadModel(mdxSpec) { dl ->
                            val sep = 0.16f + dl * 0.19f
                            val pct = (sep * 100).toInt()
                            if (pct - lastSepPct >= 5) {
                                lastSepPct = pct
                                runBlocking {
                                    songDao.updateStageProgress(
                                        songId = songId,
                                        status = ProcessingStatus.SEPARATING.name,
                                        progress = 0.12f + dl * 0.08f,
                                        separationProgress = sep,
                                        transcriptionProgress = 0f,
                                        stageMessage = "Downloading MDX-Net AI (${(dl * 100).toInt()}%)..."
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Stage 1: Separate vocals & instrumental (progress bar 1)
            val vocalsFile = songStorage.vocalsWavFile(songId)
            val instFile = songStorage.instrumentalWavFile(songId)
            if (!vocalsFile.exists() || !instFile.exists()) {
                songDao.updateStageProgress(
                    songId = songId,
                    status = ProcessingStatus.SEPARATING.name,
                    progress = 0.22f,
                    separationProgress = 0.36f,
                    transcriptionProgress = 0f,
                    stageMessage = "Separating vocals & instrumental..."
                )
                setForeground(createForegroundInfo(song.title, "Separating vocals & instrumental...", 35))

                val sepResult = vocalSeparator.separate(extractedWav, songStorage.songDir(songId)) { p ->
                    val sep = 0.36f + p * 0.64f
                    val overall = 0.22f + p * 0.33f
                    val pct = (sep * 100).toInt()
                    if (pct - lastSepPct >= 4) {
                        lastSepPct = pct
                        runBlocking {
                            songDao.updateStageProgress(
                                songId = songId,
                                status = ProcessingStatus.SEPARATING.name,
                                progress = overall,
                                separationProgress = sep,
                                transcriptionProgress = 0f,
                                stageMessage = "Separating vocals (${(sep * 100).toInt()}%)..."
                            )
                        }
                    }
                }
                songDao.upsert(
                    updatedAfterAudio.copy(
                        vocalsPath = sepResult.vocals.absolutePath,
                        instrumentalPath = sepResult.instrumental.absolutePath,
                        processingStatus = ProcessingStatus.STEMS_READY.name,
                        processingProgress = 0.55f,
                        separationProgress = 1.0f,
                        transcriptionProgress = 0f,
                        stageMessage = "Instrumental ready (${sepResult.engineUsed})",
                        updatedAt = System.currentTimeMillis()
                    )
                )
            } else {
                songDao.upsert(
                    updatedAfterAudio.copy(
                        vocalsPath = vocalsFile.absolutePath,
                        instrumentalPath = instFile.absolutePath,
                        processingStatus = ProcessingStatus.STEMS_READY.name,
                        processingProgress = 0.55f,
                        separationProgress = 1.0f,
                        transcriptionProgress = 0f,
                        stageMessage = "Instrumental ready",
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }

            // Auto-download lightweight Whisper Tiny (~31 MB) for < 2 GB RAM devices if needed
            val activeWhisperId = requestedWhisperId ?: modelManager.getSelectedWhisperModelId()
            if (aiConfig.autoDownloadOnKaraoke && aiConfig.sttBackend == SttBackend.ON_DEVICE_WHISPER) {
                val hasAnyWhisper = listOf("ggml-tiny-q5_1.bin", "ggml-base-q5_1.bin", "ggml-small-q5_1.bin")
                    .any { modelStorage.isModelPresent("transcription", it) }
                if (!hasAnyWhisper) {
                    val targetSpec = specs.firstOrNull { it.id == "whisper-tiny-q5" }
                        ?: specs.firstOrNull { it.category == "transcription" }
                    if (targetSpec != null) {
                        songDao.updateStageProgress(
                            songId = songId,
                            status = ProcessingStatus.TRANSCRIBING.name,
                            progress = 0.58f,
                            separationProgress = 1.0f,
                            transcriptionProgress = 0.05f,
                            stageMessage = "Downloading Whisper Tiny STT (~31 MB)..."
                        )
                        setForeground(createForegroundInfo(song.title, "Downloading Whisper Tiny STT...", 62))
                        modelManager.downloadModel(targetSpec) { dl ->
                            val trans = 0.05f + dl * 0.25f
                            val pct = (trans * 100).toInt()
                            if (pct - lastTransPct >= 5) {
                                lastTransPct = pct
                                runBlocking {
                                    songDao.updateStageProgress(
                                        songId = songId,
                                        status = ProcessingStatus.TRANSCRIBING.name,
                                        progress = 0.58f + dl * 0.08f,
                                        separationProgress = 1.0f,
                                        transcriptionProgress = trans,
                                        stageMessage = "Downloading Whisper STT (${(dl * 100).toInt()}%)..."
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Stage 2: Speech-to-Text lyric extraction & alignment (progress bar 2)
            songDao.updateStageProgress(
                songId = songId,
                status = ProcessingStatus.TRANSCRIBING.name,
                progress = 0.68f,
                separationProgress = 1.0f,
                transcriptionProgress = 0.30f,
                stageMessage = "Extracting lyrics with Speech-to-Text..."
            )
            setForeground(createForegroundInfo(song.title, "Extracting ${language.displayName} lyrics...", 75))

            val transcript = transcriber.transcribe(vocalsFile, language, activeWhisperId) { p ->
                val trans = 0.30f + p * 0.65f
                val overall = 0.68f + p * 0.27f
                val pct = (trans * 100).toInt()
                if (pct - lastTransPct >= 4) {
                    lastTransPct = pct
                    runBlocking {
                        songDao.updateStageProgress(
                            songId = songId,
                            status = ProcessingStatus.TRANSCRIBING.name,
                            progress = overall,
                            separationProgress = 1.0f,
                            transcriptionProgress = trans,
                            stageMessage = "Extracting lyrics (${(trans * 100).toInt()}%)..."
                        )
                    }
                }
            }

            songDao.updateStageProgress(
                songId = songId,
                status = ProcessingStatus.ALIGNING.name,
                progress = 0.96f,
                separationProgress = 1.0f,
                transcriptionProgress = 0.96f,
                stageMessage = "Syncing lyric timestamps (${transcript.engineUsed})..."
            )

            val doc = KaraokeLyricsDocument(
                songId = songId,
                languageCode = language.code,
                preserveDialect = language.preserveDialect,
                lines = transcript.lines,
                updatedAtMs = System.currentTimeMillis()
            )
            val jsonFile = songStorage.saveKaraokeDocument(doc)
            songStorage.lyricsLrcFile(songId).writeText(LrcCodec.toEnhancedLrc(doc), Charsets.UTF_8)

            songDao.upsert(
                updatedAfterAudio.copy(
                    vocalsPath = vocalsFile.absolutePath,
                    instrumentalPath = instFile.absolutePath,
                    lyricsPath = jsonFile.absolutePath,
                    language = language.code,
                    processingStatus = ProcessingStatus.KARAOKE_READY.name,
                    processingProgress = 1.0f,
                    separationProgress = 1.0f,
                    transcriptionProgress = 1.0f,
                    stageMessage = "Ready (${transcript.engineUsed})",
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis()
                )
            )

            Result.success()
        } catch (ce: CancellationException) {
            songDao.updateStageProgress(
                songId = songId,
                status = ProcessingStatus.CANCELLED.name,
                progress = 0f,
                separationProgress = 0f,
                transcriptionProgress = 0f,
                stageMessage = "Cancelled",
                errorMessage = "Cancelled by user"
            )
            throw ce
        } catch (t: Throwable) {
            songDao.updateStageProgress(
                songId = songId,
                status = ProcessingStatus.FAILED.name,
                progress = 0f,
                separationProgress = 0f,
                transcriptionProgress = 0f,
                stageMessage = "Failed",
                errorMessage = t.message ?: "Processing failed"
            )
            Result.failure()
        }
    }

    private fun createForegroundInfo(title: String, stage: String, percent: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Preparing Karaoke: $title")
            .setContentText(stage)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .setSilent(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "song_preparation"
        const val NOTIFICATION_ID = 4102
        const val KEY_SONG_ID = "song_id"
        const val KEY_LANGUAGE = "language"
        const val KEY_WHISPER_MODEL = "whisper_model"

        fun enqueue(
            workManager: WorkManager,
            songId: String,
            language: KaraokeLanguage,
            whisperModelId: String? = null
        ) {
            val data = Data.Builder()
                .putString(KEY_SONG_ID, songId)
                .putString(KEY_LANGUAGE, language.code)
                .putString(KEY_WHISPER_MODEL, whisperModelId)
                .build()

            val req = OneTimeWorkRequestBuilder<SongPreparationWorker>()
                .setInputData(data)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            workManager.enqueueUniqueWork(
                "prepare_$songId",
                ExistingWorkPolicy.REPLACE,
                req
            )
        }

        fun cancel(workManager: WorkManager, songId: String) {
            workManager.cancelUniqueWork("prepare_$songId")
        }
    }
}
