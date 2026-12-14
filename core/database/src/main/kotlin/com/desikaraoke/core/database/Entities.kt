package com.desikaraoke.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val originalUri: String,
    val originalPath: String,
    val extractedAudioPath: String?,
    val durationMs: Long,
    val fileType: String,
    val vocalsPath: String?,
    val instrumentalPath: String?,
    val lyricsPath: String?,
    val language: String?,
    val processingStatus: String,
    val processingProgress: Float = 0f,
    val separationProgress: Float = 0f,
    val transcriptionProgress: Float = 0f,
    val stageMessage: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long,
    val updatedAt: Long = createdAt
)

@Entity(tableName = "recordings")
data class RecordingSessionEntity(
    @PrimaryKey
    val id: String,
    val songId: String,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val createdAt: Long
)

@Entity(tableName = "models")
data class ModelMetadataEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val category: String,
    val tier: String,
    val filename: String,
    val localPath: String?,
    val sizeBytes: Long,
    val isDownloaded: Boolean,
    val license: String,
    val updatedAt: Long
)
