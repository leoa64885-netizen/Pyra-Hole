package com.example.data.update

import com.example.BuildConfig

data class UpdateInfo(
    val currentVersionName: String,
    val currentVersionCode: Int,
    val statusMessage: String,
    val releaseNotes: List<String>
)

/**
 * Local version, compatibility, and release-notes manager.
 * Never downloads or executes unverified update packages or remote extractor code.
 */
object UpdateManager {

    fun checkLocalStatus(): UpdateInfo {
        return UpdateInfo(
            currentVersionName = BuildConfig.VERSION_NAME,
            currentVersionCode = BuildConfig.VERSION_CODE,
            statusMessage = "Running v${BuildConfig.VERSION_NAME} (independent on-device build). Updates are delivered through official signed app releases only.",
            releaseNotes = listOf(
                "Removed external laptop/Python/LAN backend requirement.",
                "Added modular on-device extraction engine with 12 platform adapters.",
                "Added Room local database, Media3 player & Transformer processing engine.",
                "Added 8 real media tools: Converter, Compressor, Metadata, Player, Browser, Thumbnails, Subtitles & Editor.",
                "Added Android Keystore AES-256-GCM encrypted Private Vault with PIN & biometric lock.",
                "Disabled cloud backup and device transfer for strict privacy."
            )
        )
    }
}
