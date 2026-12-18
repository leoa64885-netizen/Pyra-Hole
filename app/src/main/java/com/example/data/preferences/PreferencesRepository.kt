package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.SpeedLimitOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.blackHoleDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pyra_hole_preferences"
)

enum class AppThemeAccent(val label: String) {
    ORANGE("Orange"),
    BLUE("Blue"),
    PURPLE("Purple"),
    RED("Red")
}

enum class VideoQualityOption(
    val label: String,
    val isUltra: Boolean,
    val apiValue: String,
    val resolutionNum: Int
) {
    P360("360p", false, "360p", 360),
    P480("480p", false, "480p", 480),
    P720("720p HD", false, "720p", 720),
    P1080("1080p Full HD", false, "1080p", 1080),
    P1440("1440p QHD", true, "1440p", 1440),
    P2160("2160p 4K", true, "2160p", 2160)
}

data class NetworkPreferences(
    val wifiOnlyMode: Boolean = false,
    val warnOnMobileData: Boolean = true,
    val largeFileWarningMb: Int = 200,
    val speedLimit: SpeedLimitOption = SpeedLimitOption.UNLIMITED,
    val batteryAwareMode: Boolean = true
)

data class SecurityPreferences(
    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val autoLockSeconds: Int = 60,
    val pinHash: String = "",
    val pinSalt: String = ""
) {
    val hasPinConfigured: Boolean get() = pinHash.isNotBlank() && pinSalt.isNotBlank()
}

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val ANIMATION_QUALITY = stringPreferencesKey("animation_quality_mode")
        val PERMISSION_RATIONALE_SHOWN = booleanPreferencesKey("permission_rationale_shown")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val THEME_ACCENT = stringPreferencesKey("theme_accent")
        val VIDEO_QUALITY = stringPreferencesKey("video_quality")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_mode")
        val WARN_MOBILE_DATA = booleanPreferencesKey("warn_mobile_data")
        val LARGE_FILE_MB = intPreferencesKey("large_file_warning_mb")
        val SPEED_LIMIT = stringPreferencesKey("download_speed_limit")
        val BATTERY_AWARE = booleanPreferencesKey("battery_aware_mode")
        val KEEP_HISTORY = booleanPreferencesKey("keep_extraction_history")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_LOCK_SECONDS = intPreferencesKey("auto_lock_seconds")
        val PIN_HASH = stringPreferencesKey("vault_pin_hash")
        val PIN_SALT = stringPreferencesKey("vault_pin_salt")
        val CUSTOM_FOLDER_URI = stringPreferencesKey("custom_saf_folder_uri")
        val CUSTOM_FOLDER_LABEL = stringPreferencesKey("custom_saf_folder_label")
        val LIBRARY_GRID_VIEW = booleanPreferencesKey("library_grid_view")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
    }

    val animationQualityMode: Flow<AnimationQualityMode> =
        context.blackHoleDataStore.data.map { prefs ->
            val stored = prefs[Keys.ANIMATION_QUALITY]
            when (stored) {
                "ULTRA" -> AnimationQualityMode.HIGH
                else -> AnimationQualityMode.entries.firstOrNull { it.name == stored }
                    ?: AnimationQualityMode.BALANCED
            }
        }

    val hasSeenPermissionRationale: Flow<Boolean> =
        context.blackHoleDataStore.data.map { prefs -> prefs[Keys.PERMISSION_RATIONALE_SHOWN] ?: false }

    val onboardingCompleted: Flow<Boolean> =
        context.blackHoleDataStore.data.map { prefs -> prefs[Keys.ONBOARDING_COMPLETED] ?: false }

    val themeAccent: Flow<AppThemeAccent> =
        context.blackHoleDataStore.data.map { prefs ->
            AppThemeAccent.entries.firstOrNull { it.name == prefs[Keys.THEME_ACCENT] } ?: AppThemeAccent.ORANGE
        }

    val videoQuality: Flow<VideoQualityOption> =
        context.blackHoleDataStore.data.map { prefs ->
            VideoQualityOption.entries.firstOrNull { it.name == prefs[Keys.VIDEO_QUALITY] } ?: VideoQualityOption.P1080
        }

    val networkPreferences: Flow<NetworkPreferences> =
        context.blackHoleDataStore.data.map { prefs ->
            val limit = SpeedLimitOption.entries.firstOrNull { it.name == prefs[Keys.SPEED_LIMIT] }
                ?: SpeedLimitOption.UNLIMITED
            NetworkPreferences(
                wifiOnlyMode = prefs[Keys.WIFI_ONLY] ?: false,
                warnOnMobileData = prefs[Keys.WARN_MOBILE_DATA] ?: true,
                largeFileWarningMb = prefs[Keys.LARGE_FILE_MB] ?: 200,
                speedLimit = limit,
                batteryAwareMode = prefs[Keys.BATTERY_AWARE] ?: true
            )
        }

    val keepExtractionHistory: Flow<Boolean> =
        context.blackHoleDataStore.data.map { prefs -> prefs[Keys.KEEP_HISTORY] ?: true }

    val securityPreferences: Flow<SecurityPreferences> =
        context.blackHoleDataStore.data.map { prefs ->
            SecurityPreferences(
                appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
                biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
                autoLockSeconds = prefs[Keys.AUTO_LOCK_SECONDS] ?: 60,
                pinHash = prefs[Keys.PIN_HASH].orEmpty(),
                pinSalt = prefs[Keys.PIN_SALT].orEmpty()
            )
        }

    val customFolderUri: Flow<String?> =
        context.blackHoleDataStore.data.map { prefs -> prefs[Keys.CUSTOM_FOLDER_URI]?.takeIf { it.isNotBlank() } }

    val customFolderLabel: Flow<String?> =
        context.blackHoleDataStore.data.map { prefs -> prefs[Keys.CUSTOM_FOLDER_LABEL]?.takeIf { it.isNotBlank() } }

    val libraryGridView: Flow<Boolean> =
        context.blackHoleDataStore.data.map { prefs -> prefs[Keys.LIBRARY_GRID_VIEW] ?: false }

    suspend fun setAnimationQualityMode(mode: AnimationQualityMode) {
        context.blackHoleDataStore.edit { it[Keys.ANIMATION_QUALITY] = mode.name }
    }

    suspend fun markPermissionRationaleShown() {
        context.blackHoleDataStore.edit { it[Keys.PERMISSION_RATIONALE_SHOWN] = true }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.blackHoleDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setThemeAccent(accent: AppThemeAccent) {
        context.blackHoleDataStore.edit { it[Keys.THEME_ACCENT] = accent.name }
    }

    suspend fun setVideoQuality(quality: VideoQualityOption) {
        context.blackHoleDataStore.edit { it[Keys.VIDEO_QUALITY] = quality.name }
    }

    suspend fun setWifiOnlyMode(enabled: Boolean) {
        context.blackHoleDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setWarnOnMobileData(enabled: Boolean) {
        context.blackHoleDataStore.edit { it[Keys.WARN_MOBILE_DATA] = enabled }
    }

    suspend fun setLargeFileWarningMb(mb: Int) {
        context.blackHoleDataStore.edit { it[Keys.LARGE_FILE_MB] = mb.coerceIn(25, 4096) }
    }

    suspend fun setSpeedLimit(limit: SpeedLimitOption) {
        context.blackHoleDataStore.edit { it[Keys.SPEED_LIMIT] = limit.name }
    }

    suspend fun setBatteryAwareMode(enabled: Boolean) {
        context.blackHoleDataStore.edit { it[Keys.BATTERY_AWARE] = enabled }
    }

    suspend fun setKeepExtractionHistory(enabled: Boolean) {
        context.blackHoleDataStore.edit { it[Keys.KEEP_HISTORY] = enabled }
    }

    suspend fun savePin(hashBase64: String, saltBase64: String) {
        context.blackHoleDataStore.edit {
            it[Keys.PIN_HASH] = hashBase64
            it[Keys.PIN_SALT] = saltBase64
        }
    }

    suspend fun clearPinAndLock() {
        context.blackHoleDataStore.edit {
            it[Keys.PIN_HASH] = ""
            it[Keys.PIN_SALT] = ""
            it[Keys.APP_LOCK_ENABLED] = false
            it[Keys.BIOMETRIC_ENABLED] = false
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.blackHoleDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.blackHoleDataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setAutoLockSeconds(seconds: Int) {
        context.blackHoleDataStore.edit { it[Keys.AUTO_LOCK_SECONDS] = seconds }
    }

    suspend fun setCustomFolder(uriString: String?, label: String?) {
        context.blackHoleDataStore.edit {
            it[Keys.CUSTOM_FOLDER_URI] = uriString.orEmpty()
            it[Keys.CUSTOM_FOLDER_LABEL] = label.orEmpty()
        }
    }

    suspend fun setLibraryGridView(isGrid: Boolean) {
        context.blackHoleDataStore.edit { it[Keys.LIBRARY_GRID_VIEW] = isGrid }
    }

    suspend fun markUpdateCheckedNow() {
        context.blackHoleDataStore.edit { it[Keys.LAST_UPDATE_CHECK_MS] = System.currentTimeMillis() }
    }
}
