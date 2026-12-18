package com.example.data.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "downloads")
data class DownloadRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceUrl: String,
    val streamUrl: String,
    val platformId: String,
    val platformName: String,
    val title: String,
    val qualityLabel: String,
    val containerFormat: String,
    val mimeType: String,
    val status: String, // DownloadStatus.name
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val supportsResume: Boolean = false,
    val tempFilePath: String? = null,
    val etag: String? = null,
    val outputUri: String? = null,
    val relativeLocation: String? = null,
    val verified: Boolean = false,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val canRetry: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "media_records",
    indices = [Index(value = ["uriString"], unique = true)]
)
data class MediaRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val uriString: String,
    val title: String,
    val displayName: String,
    val category: String, // LibraryCategory.name
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val relativePath: String = "",
    val folderId: Long? = null,
    val sourceUrl: String? = null,
    val platformName: String? = null,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "folders")
data class FolderRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val treeUriString: String? = null,
    val isSafFolder: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "extraction_history")
data class ExtractionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val url: String,
    val platformId: String,
    val platformName: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val streamCount: Int = 0,
    val compatibility: String,
    val analyzedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "processing_jobs")
data class ProcessingJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val toolType: String,
    val inputUri: String,
    val inputName: String,
    val outputUri: String? = null,
    val inputSizeBytes: Long = 0L,
    val outputSizeBytes: Long = 0L,
    val status: String, // RUNNING, COMPLETED, FAILED, CANCELLED
    val summary: String = "",
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null
)

@Entity(tableName = "subtitles")
data class SubtitleRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val format: String, // SRT, VTT, ASS
    val language: String = "en",
    val cueCount: Int = 0,
    val fileUri: String,
    val linkedMediaUri: String? = null,
    val addedAtMs: Long = System.currentTimeMillis()
)

/**
 * Strictly isolated table for Private Vault encrypted files.
 * Never joined or exposed in standard library queries.
 */
@Entity(tableName = "vault_items")
data class VaultItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val encryptedFileName: String, // UUID.pvlt inside noBackupFilesDir/vault
    val originalDisplayName: String,
    val mimeType: String,
    val category: String,
    val originalSizeBytes: Long,
    val encryptedSizeBytes: Long,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "platform_compatibility")
data class PlatformCompatibilityEntity(
    @PrimaryKey val platformId: String,
    val displayName: String,
    val compatibilityLevel: String,
    val note: String,
    val lastCheckedAtMs: Long = System.currentTimeMillis()
)
