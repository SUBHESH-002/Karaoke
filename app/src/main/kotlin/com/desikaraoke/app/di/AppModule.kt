package com.desikaraoke.app.di

import android.content.Context
import androidx.work.WorkManager
import com.desikaraoke.core.ai.AiSettingsStore
import com.desikaraoke.core.ai.BhojpuriLanguageCorrector
import com.desikaraoke.core.ai.CloudSttClient
import com.desikaraoke.core.ai.LyricsAligner
import com.desikaraoke.core.ai.LyricsTranscriber
import com.desikaraoke.core.ai.MdxNetSeparator
import com.desikaraoke.core.ai.ModelManager
import com.desikaraoke.core.ai.VocalSeparator
import com.desikaraoke.core.ai.WhisperTranscriber
import com.desikaraoke.core.common.AppDispatchers
import com.desikaraoke.core.common.DefaultAppDispatchers
import com.desikaraoke.core.database.AppDatabase
import com.desikaraoke.core.database.ModelDao
import com.desikaraoke.core.database.RecordingDao
import com.desikaraoke.core.database.SongDao
import com.desikaraoke.core.media.AudioPlayerManager
import com.desikaraoke.core.media.DeviceMusicScanner
import com.desikaraoke.core.media.KaraokeMixerRecorder
import com.desikaraoke.core.media.VideoAudioExtractor
import com.desikaraoke.core.storage.ModelStorage
import com.desikaraoke.core.storage.SongStorage
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDispatchers(): AppDispatchers = DefaultAppDispatchers()

    @Provides
    @Singleton
    fun provideSongStorage(@ApplicationContext context: Context): SongStorage = SongStorage(context)

    @Provides
    @Singleton
    fun provideModelStorage(@ApplicationContext context: Context): ModelStorage = ModelStorage(context)

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase = AppDatabase.create(context)

    @Provides
    fun provideSongDao(db: AppDatabase): SongDao = db.songDao()

    @Provides
    fun provideRecordingDao(db: AppDatabase): RecordingDao = db.recordingDao()

    @Provides
    fun provideModelDao(db: AppDatabase): ModelDao = db.modelDao()

    @Provides
    @Singleton
    fun provideDeviceMusicScanner(@ApplicationContext context: Context): DeviceMusicScanner =
        DeviceMusicScanner(context)

    @Provides
    @Singleton
    fun provideVideoAudioExtractor(@ApplicationContext context: Context): VideoAudioExtractor =
        VideoAudioExtractor(context)

    @Provides
    @Singleton
    fun provideAudioPlayerManager(@ApplicationContext context: Context): AudioPlayerManager =
        AudioPlayerManager(context)

    @Provides
    @Singleton
    fun provideKaraokeMixerRecorder(@ApplicationContext context: Context): KaraokeMixerRecorder =
        KaraokeMixerRecorder(context)

    @Provides
    @Singleton
    fun provideAiSettingsStore(@ApplicationContext context: Context): AiSettingsStore =
        AiSettingsStore(context)

    @Provides
    @Singleton
    fun provideBhojpuriCorrector(songStorage: SongStorage): BhojpuriLanguageCorrector =
        BhojpuriLanguageCorrector(songStorage)

    @Provides
    @Singleton
    fun provideLyricsAligner(): LyricsAligner = LyricsAligner()

    @Provides
    @Singleton
    fun provideCloudSttClient(
        aligner: LyricsAligner,
        corrector: BhojpuriLanguageCorrector
    ): CloudSttClient = CloudSttClient(aligner, corrector)

    @Provides
    @Singleton
    fun provideVocalSeparator(
        modelStorage: ModelStorage,
        aiSettingsStore: AiSettingsStore
    ): VocalSeparator = MdxNetSeparator(modelStorage, aiSettingsStore)

    @Provides
    @Singleton
    fun provideLyricsTranscriber(
        modelStorage: ModelStorage,
        corrector: BhojpuriLanguageCorrector,
        aligner: LyricsAligner,
        aiSettingsStore: AiSettingsStore,
        cloudSttClient: CloudSttClient
    ): LyricsTranscriber = WhisperTranscriber(
        modelStorage = modelStorage,
        languageCorrector = corrector,
        aligner = aligner,
        aiSettingsStore = aiSettingsStore,
        cloudSttClient = cloudSttClient
    )

    @Provides
    @Singleton
    fun provideModelManager(
        @ApplicationContext context: Context,
        modelStorage: ModelStorage,
        modelDao: ModelDao
    ): ModelManager = ModelManager(context, modelStorage, modelDao)

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager =
        WorkManager.getInstance(context)
}
