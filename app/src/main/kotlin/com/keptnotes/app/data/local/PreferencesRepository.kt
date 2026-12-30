package com.keptnotes.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "kept_notes_prefs")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppPreferences(
    val lanUrl: String = DEFAULT_LAN_URL,
    val tailscaleUrl: String = DEFAULT_TAILSCALE_URL,
    val activeRoute: String = "",
    val authToken: String = "",
    val username: String = "",
    val displayName: String = "",
    val autoSync: Boolean = true,
    val lastSyncEpochMs: Long = 0L,
    val lastSyncError: String = "",
    val isGridView: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
) {
    val isSignedIn: Boolean get() = authToken.isNotBlank()

    companion object {
        const val DEFAULT_LAN_URL = ""
        const val DEFAULT_TAILSCALE_URL = ""
    }
}

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val LAN_URL = stringPreferencesKey("lan_url")
        val TAILSCALE_URL = stringPreferencesKey("tailscale_url")
        val ACTIVE_ROUTE = stringPreferencesKey("active_route")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val USERNAME = stringPreferencesKey("username")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val AUTO_SYNC = booleanPreferencesKey("auto_sync")
        val LAST_SYNC_MS = longPreferencesKey("last_sync_ms")
        val LAST_SYNC_ERROR = stringPreferencesKey("last_sync_error")
        val IS_GRID_VIEW = booleanPreferencesKey("is_grid_view")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val preferences: Flow<AppPreferences> = context.dataStore.data.map { prefs ->
        AppPreferences(
            lanUrl = prefs[Keys.LAN_URL] ?: AppPreferences.DEFAULT_LAN_URL,
            tailscaleUrl = prefs[Keys.TAILSCALE_URL] ?: AppPreferences.DEFAULT_TAILSCALE_URL,
            activeRoute = prefs[Keys.ACTIVE_ROUTE] ?: "",
            authToken = prefs[Keys.AUTH_TOKEN] ?: "",
            username = prefs[Keys.USERNAME] ?: "",
            displayName = prefs[Keys.DISPLAY_NAME] ?: "",
            autoSync = prefs[Keys.AUTO_SYNC] ?: true,
            lastSyncEpochMs = prefs[Keys.LAST_SYNC_MS] ?: 0L,
            lastSyncError = prefs[Keys.LAST_SYNC_ERROR] ?: "",
            isGridView = prefs[Keys.IS_GRID_VIEW] ?: true,
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM),
        )
    }

    suspend fun current(): AppPreferences = preferences.first()

    suspend fun saveServerUrls(lanUrl: String, tailscaleUrl: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAN_URL] = lanUrl.trim()
            prefs[Keys.TAILSCALE_URL] = tailscaleUrl.trim()
        }
    }

    suspend fun saveSession(
        lanUrl: String,
        tailscaleUrl: String,
        activeRoute: String,
        token: String,
        username: String,
        displayName: String,
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAN_URL] = lanUrl.trim()
            prefs[Keys.TAILSCALE_URL] = tailscaleUrl.trim()
            prefs[Keys.ACTIVE_ROUTE] = activeRoute
            prefs[Keys.AUTH_TOKEN] = token
            prefs[Keys.USERNAME] = username
            prefs[Keys.DISPLAY_NAME] = displayName
            prefs[Keys.LAST_SYNC_ERROR] = ""
        }
    }

    suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTH_TOKEN] = ""
            prefs[Keys.ACTIVE_ROUTE] = ""
            prefs[Keys.LAST_SYNC_ERROR] = ""
        }
    }

    suspend fun recordSyncResult(activeRoute: String?, error: String?) {
        context.dataStore.edit { prefs ->
            if (activeRoute != null) {
                prefs[Keys.ACTIVE_ROUTE] = activeRoute
                prefs[Keys.LAST_SYNC_MS] = System.currentTimeMillis()
                prefs[Keys.LAST_SYNC_ERROR] = ""
            } else {
                prefs[Keys.LAST_SYNC_ERROR] = error.orEmpty()
            }
        }
    }

    suspend fun setAutoSync(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SYNC] = enabled }
    }

    suspend fun setGridView(isGrid: Boolean) {
        context.dataStore.edit { it[Keys.IS_GRID_VIEW] = isGrid }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }
}
