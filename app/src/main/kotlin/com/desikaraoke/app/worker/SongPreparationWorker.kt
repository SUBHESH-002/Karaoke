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
import com.desikaraoke.core.ai.LrcCodec
import com.desikaraoke.core.ai.LyricsTranscriber
import com.desikaraoke.core.ai.VocalSeparator
import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.KaraokeLyricsDocument
import com.desikaraoke.core.common.ProcessingStatus
import com.desikaraoke.core.database.SongDao
import com.desikaraoke.core.media.VideoAudioExtractor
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
    private val extractor: VideoAudioExtractor,
    private val vocalSeparator: VocalSeparator,
    private val transcriber: LyricsTranscriber
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val songId = inputData.getString(KEY_SONG_ID) ?: return Result.failure()
        val languageCode = inputData.getString(KEY_LANGUAGE) ?: KaraokeLanguage.HINDI_DEVANAGARI.code
        val whisperModelId = inputData.getString(KEY_WHISPER_MODEL)
        val language = KaraokeLanguage.fromCode(languageCode)

        val song = songDao.getSong(songId) ?: return Result.failure()

        setForeground(createForegroundInfo(song.title, "Starting preparation...", 5))

        return try {
            // Stage 1: Extract & normalize to canonical 44.1 kHz Stereo WAV (resumable)
            val extractedWav = songStorage.extractedWavFile(songId)
            var lastReportedPct = -1
            if (!extractedWav.exists() || extractedWav.length() <= 44L) {
                songDao.updateStatus(songId, ProcessingStatus.EXTRACTING_AUDIO.name, 0.08f)
                setForeground(createForegroundInfo(song.title, "Extracting & normalizing audio...", 15))
                extractor.decodeToCanonicalWav(File(song.originalPath), extractedWav) { p ->
                    val overall = 0.08f + p * 0.17f
                    val pct = (overall * 100).toInt()
                    if (pct - lastReportedPct >= 5) {
                        lastReportedPct = pct
                        runBlocking {
                            songDao.updateStatus(songId, ProcessingStatus.EXTRACTING_AUDIO.name, overall)
                        }
                    }
                }
            }
            val meta = extractor.extractMetadata(extractedWav, song.title)
            val updatedAfterAudio = song.copy(
                extractedAudioPath = extractedWav.absolutePath,
                durationMs = if (meta.durationMs > 0) meta.durationMs else song.durationMs,
                processingStatus = ProcessingStatus.AUDIO_READY.name,
                processingProgress = 0.25f,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            songDao.upsert(updatedAfterAudio)

            // Stage 2: Vocal & instrumental separation (resumable if stems cached)
            val vocalsFile = songStorage.vocalsWavFile(songId)
            val instFile = songStorage.instrumentalWavFile(songId)
            if (!vocalsFile.exists() || !instFile.exists()) {
                songDao.updateStatus(songId, ProcessingStatus.SEPARATING.name, 0.30f)
                setForeground(createForegroundInfo(song.title, "Separating vocals & instrumental...", 45))
                vocalSeparator.separate(extractedWav, songStorage.songDir(songId)) { p ->
                    val overall = 0.30f + p * 0.40f
                    val pct = (overall * 100).toInt()
                    if (pct - lastReportedPct >= 5) {
                        lastReportedPct = pct
                        runBlocking {
                            songDao.updateStatus(songId, ProcessingStatus.SEPARATING.name, overall)
                        }
                    }
                }
            }
            songDao.upsert(
                updatedAfterAudio.copy(
                    vocalsPath = vocalsFile.absolutePath,
                    instrumentalPath = instFile.absolutePath,
                    processingStatus = ProcessingStatus.STEMS_READY.name,
                    processingProgress = 0.72f,
                    updatedAt = System.currentTimeMillis()
                )
            )

            // Stage 3: Transcription & alignment
            songDao.updateStatus(songId, ProcessingStatus.TRANSCRIBING.name, 0.76f)
            setForeground(createForegroundInfo(song.title, "Generating ${language.displayName} lyrics...", 82))
            val transcript = transcriber.transcribe(vocalsFile, language, whisperModelId) {}

            songDao.updateStatus(songId, ProcessingStatus.ALIGNING.name, 0.90f)
            setForeground(createForegroundInfo(song.title, "Saving synchronized lyrics...", 94))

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
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis()
                )
            )

            Result.success()
        } catch (ce: CancellationException) {
            songDao.updateStatus(songId, ProcessingStatus.CANCELLED.name, 0f, "Cancelled by user")
            throw ce
        } catch (t: Throwable) {
            songDao.updateStatus(
                songId = songId,
                status = ProcessingStatus.FAILED.name,
                progress = 0f,
                errorMessage = t.message ?: "Processing failed"
            )
            Result.failure()
        }
    }

    private fun createForegroundInfo(title: String, stage: String, percent: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Preparing: $title")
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
