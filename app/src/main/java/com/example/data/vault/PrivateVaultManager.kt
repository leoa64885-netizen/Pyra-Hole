package com.example.data.vault

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.error.LocalDiagnostics
import com.example.core.security.CryptoManager
import com.example.core.security.PathSecurityUtil
import com.example.data.database.VaultDao
import com.example.data.database.VaultItemEntity
import com.example.data.storage.MediaStorageManager
import com.example.domain.model.LibraryCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Encrypted Private Vault storing media exclusively inside app-private noBackupFilesDir
 * using Android Keystore AES-256-GCM authenticated encryption.
 * Never indexed by MediaStore or exposed in normal library queries.
 */
class PrivateVaultManager(
    private val context: Context,
    private val vaultDao: VaultDao,
    private val mediaStorageManager: MediaStorageManager,
    private val cryptoManager: CryptoManager = CryptoManager()
) {
    private val vaultDir: File = File(context.noBackupFilesDir, "vault").apply { mkdirs() }
    private val tempPreviewDir: File = File(context.cacheDir, "vault_preview").apply { mkdirs() }

    val items: Flow<List<VaultItemEntity>> = vaultDao.observeAll()

    suspend fun importAndEncrypt(sourceUri: Uri): Result<VaultItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            var displayName = sourceUri.lastPathSegment?.substringAfterLast('/') ?: "vault_media"
            context.contentResolver.query(
                sourceUri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) displayName = cursor.getString(idx)
                }
            }
            val mimeType = context.contentResolver.getType(sourceUri) ?: "application/octet-stream"
            val category = when {
                mimeType.startsWith("video/") -> LibraryCategory.VIDEO.name
                mimeType.startsWith("audio/") -> LibraryCategory.AUDIO.name
                mimeType.startsWith("image/") -> LibraryCategory.IMAGE.name
                else -> LibraryCategory.OTHER.name
            }

            val encryptedName = "${UUID.randomUUID()}.pvlt"
            val targetFile = PathSecurityUtil.resolveInsideDirectory(vaultDir, encryptedName)

            val plainBytes = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    cryptoManager.encryptStream(input, output)
                }
            } ?: throw IllegalStateException("Could not open source file for vault encryption.")

            val entity = VaultItemEntity(
                encryptedFileName = encryptedName,
                originalDisplayName = displayName,
                mimeType = mimeType,
                category = category,
                originalSizeBytes = plainBytes,
                encryptedSizeBytes = targetFile.length()
            )
            val id = vaultDao.insert(entity)
            LocalDiagnostics.info("Vault", "Encrypted item id=$id (${plainBytes} bytes)")
            entity.copy(id = id)
        }
    }

    suspend fun decryptToTempFile(item: VaultItemEntity): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = PathSecurityUtil.resolveInsideDirectory(vaultDir, item.encryptedFileName)
            if (!encFile.exists()) throw IllegalStateException("Encrypted vault file is missing.")
            val ext = item.originalDisplayName.substringAfterLast('.', "bin")
            val tempFile = PathSecurityUtil.createSafeTempFile(tempPreviewDir, "vp_${item.id}", ext)
            FileInputStream(encFile).use { input ->
                FileOutputStream(tempFile).use { output ->
                    cryptoManager.decryptStream(input, output)
                }
            }
            tempFile
        }
    }

    suspend fun exportToDevice(item: VaultItemEntity): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = item.originalDisplayName.substringAfterLast('.', "mp4")
            val baseName = item.originalDisplayName.substringBeforeLast('.')
            val dest = mediaStorageManager.createPendingDestination(
                rawTitle = baseName,
                extension = ext,
                mimeType = item.mimeType
            )
            val encFile = PathSecurityUtil.resolveInsideDirectory(vaultDir, item.encryptedFileName)
            FileInputStream(encFile).use { input ->
                mediaStorageManager.openOutputStream(dest).use { output ->
                    cryptoManager.decryptStream(input, output)
                }
            }
            mediaStorageManager.commitPendingDestination(dest)
        }
    }

    suspend fun deleteItem(item: VaultItemEntity) = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = PathSecurityUtil.resolveInsideDirectory(vaultDir, item.encryptedFileName)
            if (encFile.exists()) encFile.delete()
        }
        vaultDao.deleteById(item.id)
    }

    fun wipeTempPreviews() {
        runCatching {
            tempPreviewDir.listFiles()?.forEach { it.delete() }
        }
    }
}
