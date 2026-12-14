package com.desikaraoke.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SongEntity::class,
        RecordingSessionEntity::class,
        ModelMetadataEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun recordingDao(): RecordingDao
    abstract fun modelDao(): ModelDao

    companion object {
        fun create(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "desikaraoke.db"
            ).fallbackToDestructiveMigration(dropAllTables = false)
                .build()
        }
    }
}
