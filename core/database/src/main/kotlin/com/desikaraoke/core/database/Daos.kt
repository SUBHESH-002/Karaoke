package com.desikaraoke.core.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    @Query("SELECT * FROM songs ORDER BY updatedAt DESC")
    fun observeAllSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecentSongs(limit: Int): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE id = :songId")
    fun observeSong(songId: String): Flow<SongEntity?>

    @Query("SELECT * FROM songs WHERE id = :songId")
    suspend fun getSong(songId: String): SongEntity?

    @Query("SELECT * FROM songs WHERE originalUri = :originalUri LIMIT 1")
    suspend fun getByOriginalUri(originalUri: String): SongEntity?

    @Query("SELECT * FROM songs WHERE processingStatus NOT IN ('KARAOKE_READY', 'FAILED', 'CANCELLED', 'IMPORTED', 'AUDIO_READY')")
    suspend fun getInterruptedSongs(): List<SongEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(song: SongEntity)

    @Update
    suspend fun update(song: SongEntity)

    @Query(
        "UPDATE songs SET processingStatus = :status, processingProgress = :progress, separationProgress = :separationProgress, transcriptionProgress = :transcriptionProgress, stageMessage = :stageMessage, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE id = :songId"
    )
    suspend fun updateStageProgress(
        songId: String,
        status: String,
        progress: Float,
        separationProgress: Float,
        transcriptionProgress: Float,
        stageMessage: String? = null,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE songs SET processingStatus = :status, processingProgress = :progress, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE id = :songId"
    )
    suspend fun updateStatus(
        songId: String,
        status: String,
        progress: Float,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM songs WHERE id = :songId")
    suspend fun deleteById(songId: String)
}

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings WHERE songId = :songId ORDER BY createdAt DESC")
    fun observeForSong(songId: String): Flow<List<RecordingSessionEntity>>

    @Query("SELECT * FROM recordings ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<RecordingSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(recording: RecordingSessionEntity)

    @Delete
    suspend fun delete(recording: RecordingSessionEntity)
}

@Dao
interface ModelDao {
    @Query("SELECT * FROM models ORDER BY category, sizeBytes")
    fun observeAll(): Flow<List<ModelMetadataEntity>>

    @Query("SELECT * FROM models WHERE id = :modelId")
    suspend fun getById(modelId: String): ModelMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(models: List<ModelMetadataEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(model: ModelMetadataEntity)
}
