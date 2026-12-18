package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.extraction.BackendConfig
import com.example.domain.model.AnimationQualityMode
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
    P720("720p HD", false, "720p", 720),
    P1080("1080p Full HD", false, "1080p", 1080),
    P1440("1440p QHD", true, "1440p", 1440),
    P2160("2160p 4K", true, "2160p", 2160)
}

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val ANIMATION_QUALITY = stringPreferencesKey("animation_quality_mode")
        val PERMISSION_RATIONALE_SHOWN = booleanPreferencesKey("permission_rationale_shown")
        val THEME_ACCENT = stringPreferencesKey("theme_accent")
        val VIDEO_QUALITY = stringPreferencesKey("video_quality")
        val BACKEND_URL = stringPreferencesKey("backend_base_url")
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
        context.blackHoleDataStore.data.map { prefs ->
            prefs[Keys.PERMISSION_RATIONALE_SHOWN] ?: false
        }

    val themeAccent: Flow<AppThemeAccent> =
        context.blackHoleDataStore.data.map { prefs ->
            val stored = prefs[Keys.THEME_ACCENT]
            AppThemeAccent.entries.firstOrNull { it.name == stored } ?: AppThemeAccent.ORANGE
        }

    val videoQuality: Flow<VideoQualityOption> =
        context.blackHoleDataStore.data.map { prefs ->
            val stored = prefs[Keys.VIDEO_QUALITY]
            VideoQualityOption.entries.firstOrNull { it.name == stored } ?: VideoQualityOption.P1080
        }

    val backendUrl: Flow<String> =
        context.blackHoleDataStore.data.map { prefs ->
            prefs[Keys.BACKEND_URL]?.trim().orEmpty()
        }

    suspend fun setAnimationQualityMode(mode: AnimationQualityMode) {
        context.blackHoleDataStore.edit { prefs ->
            prefs[Keys.ANIMATION_QUALITY] = mode.name
        }
    }

    suspend fun markPermissionRationaleShown() {
        context.blackHoleDataStore.edit { prefs ->
            prefs[Keys.PERMISSION_RATIONALE_SHOWN] = true
        }
    }

    suspend fun setThemeAccent(accent: AppThemeAccent) {
        context.blackHoleDataStore.edit { prefs ->
            prefs[Keys.THEME_ACCENT] = accent.name
        }
    }

    suspend fun setVideoQuality(quality: VideoQualityOption) {
        context.blackHoleDataStore.edit { prefs ->
            prefs[Keys.VIDEO_QUALITY] = quality.name
        }
    }

    suspend fun setBackendUrl(rawInput: String): String {
        val normalized = if (rawInput.isBlank()) {
            ""
        } else {
            BackendConfig.normalizeBackendUrl(rawInput) ?: rawInput.trim()
        }
        context.blackHoleDataStore.edit { prefs ->
            prefs[Keys.BACKEND_URL] = normalized
        }
        return normalized
    }
}
