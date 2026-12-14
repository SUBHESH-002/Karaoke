package com.desikaraoke.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SongEntity::class,
        RecordingSessionEntity::class,
        ModelMetadataEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun recordingDao(): RecordingDao
    abstract fun modelDao(): ModelDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN separationProgress REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE songs ADD COLUMN transcriptionProgress REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE songs ADD COLUMN stageMessage TEXT")
            }
        }

        fun create(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "desikaraoke.db"
            ).addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration(dropAllTables = false)
                .build()
        }
    }
}
