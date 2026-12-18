package com.example.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DownloadRecordEntity::class,
        MediaRecordEntity::class,
        FolderRecordEntity::class,
        ExtractionHistoryEntity::class,
        ProcessingJobEntity::class,
        SubtitleRecordEntity::class,
        VaultItemEntity::class,
        PlatformCompatibilityEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PyraDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun mediaRecordDao(): MediaRecordDao
    abstract fun folderDao(): FolderDao
    abstract fun extractionHistoryDao(): ExtractionHistoryDao
    abstract fun processingJobDao(): ProcessingJobDao
    abstract fun subtitleDao(): SubtitleDao
    abstract fun vaultDao(): VaultDao
    abstract fun platformCompatibilityDao(): PlatformCompatibilityDao

    companion object {
        private const val DB_NAME = "pyra_hole_local.db"

        @Volatile
        private var instance: PyraDatabase? = null

        fun getInstance(context: Context): PyraDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PyraDatabase::class.java,
                    DB_NAME
                ).build().also { instance = it }
            }
        }
    }
}
