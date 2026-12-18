package com.example.data.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<DownloadRecordEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('DOWNLOADING', 'QUEUED', 'PAUSED') ORDER BY updatedAtMs DESC")
    suspend fun getIncompleteDownloads(): List<DownloadRecordEntity>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadRecordEntity): Long

    @Update
    suspend fun update(entity: DownloadRecordEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun clearFinished()
}

@Dao
interface MediaRecordDao {
    @Query("SELECT * FROM media_records ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<MediaRecordEntity>>

    @Query("SELECT * FROM media_records WHERE uriString = :uri LIMIT 1")
    suspend fun getByUri(uri: String): MediaRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MediaRecordEntity): Long

    @Update
    suspend fun update(entity: MediaRecordEntity)

    @Query("DELETE FROM media_records WHERE uriString = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM media_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE media_records SET folderId = :folderId WHERE id = :mediaId")
    suspend fun moveToFolder(mediaId: Long, folderId: Long?)

    @Query("UPDATE media_records SET title = :newTitle WHERE id = :mediaId")
    suspend fun rename(mediaId: Long, newTitle: String)
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY name ASC")
    fun observeAll(): Flow<List<FolderRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(folder: FolderRecordEntity): Long

    @Delete
    suspend fun delete(folder: FolderRecordEntity)
}

@Dao
interface ExtractionHistoryDao {
    @Query("SELECT * FROM extraction_history ORDER BY analyzedAtMs DESC LIMIT 50")
    fun observeRecent(): Flow<List<ExtractionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ExtractionHistoryEntity): Long

    @Query("DELETE FROM extraction_history")
    suspend fun clearAll()

    @Query("DELETE FROM extraction_history WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ProcessingJobDao {
    @Query("SELECT * FROM processing_jobs ORDER BY createdAtMs DESC LIMIT 50")
    fun observeAll(): Flow<List<ProcessingJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(job: ProcessingJobEntity): Long

    @Update
    suspend fun update(job: ProcessingJobEntity)

    @Query("DELETE FROM processing_jobs")
    suspend fun clearAll()
}

@Dao
interface SubtitleDao {
    @Query("SELECT * FROM subtitles ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<SubtitleRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SubtitleRecordEntity): Long

    @Query("DELETE FROM subtitles WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_items ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<VaultItemEntity>>

    @Query("SELECT * FROM vault_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): VaultItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: VaultItemEntity): Long

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM vault_items")
    suspend fun clearAll()
}

@Dao
interface PlatformCompatibilityDao {
    @Query("SELECT * FROM platform_compatibility ORDER BY displayName ASC")
    fun observeAll(): Flow<List<PlatformCompatibilityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<PlatformCompatibilityEntity>)
}
