package com.example.data.storage

import android.graphics.Bitmap
import android.net.Uri
import com.example.domain.model.LocalVideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class LibraryUiState(
    val videos: List<LocalVideoItem> = emptyList(),
    val isLoading: Boolean = false,
    val statusMessage: String? = null
)

class VideoLibraryRepository(
    private val mediaStorageManager: MediaStorageManager
) {
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    suspend fun refreshLibrary() {
        _state.update { it.copy(isLoading = true, statusMessage = null) }
        val loaded = mediaStorageManager.querySavedVideos()
        _state.update {
            it.copy(
                videos = loaded,
                isLoading = false
            )
        }
    }

    suspend fun deleteVideo(item: LocalVideoItem): DeleteVideoOutcome {
        val outcome = mediaStorageManager.deleteVideo(item)
        if (outcome is DeleteVideoOutcome.Deleted) {
            refreshLibrary()
        }
        return outcome
    }

    suspend fun loadThumbnail(uri: Uri): Bitmap? {
        return mediaStorageManager.loadThumbnail(uri)
    }

    fun isVideoAvailable(item: LocalVideoItem): Boolean {
        return mediaStorageManager.isVideoAvailable(item.contentUri)
    }
}
