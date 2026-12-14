package com.freemusicplayer.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("settings")

data class AppSettings(
    val theme: String = "dark",                 // dark | light | system
    val notifyUpdates: Boolean = true,
    val notifyEpisodes: Boolean = true,
    val notifyDownloads: Boolean = true,
    val notifyAnnouncements: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val wifiOnlyDownloads: Boolean = false,
    val podcastCountry: String = "us",
    val lastNotifiedVersion: Long = 0,
    val notifyReleases: Boolean = true,
    val autoDownloadEpisodes: Boolean = false,
    val geminiKey: String = "",
    val geminiModel: String = "",          // auto-picked & cached
    val eqEnabled: Boolean = false,
    val eqPreset: Int = -1,                // -1 = custom levels
    val eqLevels: List<Int> = emptyList(), // millibels per band
)

class SettingsStore(private val context: Context) {
    private object K {
        val theme = stringPreferencesKey("theme")
        val nUpd = booleanPreferencesKey("notify_updates")
        val nEp = booleanPreferencesKey("notify_episodes")
        val nDl = booleanPreferencesKey("notify_downloads")
        val nAnn = booleanPreferencesKey("notify_announcements")
        val autoUpd = booleanPreferencesKey("auto_updates")
        val wifi = booleanPreferencesKey("wifi_only")
        val country = stringPreferencesKey("podcast_country")
        val lastVer = longPreferencesKey("last_notified_version")
        val nRel = booleanPreferencesKey("notify_releases")
        val autoEp = booleanPreferencesKey("auto_download_episodes")
        val gKey = stringPreferencesKey("gemini_key")
        val gModel = stringPreferencesKey("gemini_model")
        val eqOn = booleanPreferencesKey("eq_enabled")
        val eqPreset = androidx.datastore.preferences.core.intPreferencesKey("eq_preset")
        val eqLevels = stringPreferencesKey("eq_levels")
    }

    val flow: Flow<AppSettings> = context.store.data.map { p: Preferences ->
        AppSettings(
            theme = p[K.theme] ?: "dark",
            notifyUpdates = p[K.nUpd] ?: true,
            notifyEpisodes = p[K.nEp] ?: true,
            notifyDownloads = p[K.nDl] ?: true,
            notifyAnnouncements = p[K.nAnn] ?: true,
            autoCheckUpdates = p[K.autoUpd] ?: true,
            wifiOnlyDownloads = p[K.wifi] ?: false,
            podcastCountry = p[K.country] ?: java.util.Locale.getDefault().country.lowercase().ifBlank { "us" },
            lastNotifiedVersion = p[K.lastVer] ?: 0,
            notifyReleases = p[K.nRel] ?: true,
            autoDownloadEpisodes = p[K.autoEp] ?: false,
            geminiKey = p[K.gKey] ?: "",
            geminiModel = p[K.gModel] ?: "",
            eqEnabled = p[K.eqOn] ?: false,
            eqPreset = p[K.eqPreset] ?: -1,
            eqLevels = p[K.eqLevels]?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList(),
        )
    }

    suspend fun current() = flow.first()

    suspend fun setTheme(v: String) = context.store.edit { it[K.theme] = v }
    suspend fun setNotifyUpdates(v: Boolean) = context.store.edit { it[K.nUpd] = v }
    suspend fun setNotifyEpisodes(v: Boolean) = context.store.edit { it[K.nEp] = v }
    suspend fun setNotifyDownloads(v: Boolean) = context.store.edit { it[K.nDl] = v }
    suspend fun setNotifyAnnouncements(v: Boolean) = context.store.edit { it[K.nAnn] = v }
    suspend fun setAutoCheckUpdates(v: Boolean) = context.store.edit { it[K.autoUpd] = v }
    suspend fun setWifiOnly(v: Boolean) = context.store.edit { it[K.wifi] = v }
    suspend fun setCountry(v: String) = context.store.edit { it[K.country] = v }
    suspend fun setLastNotifiedVersion(v: Long) = context.store.edit { it[K.lastVer] = v }
    suspend fun setNotifyReleases(v: Boolean) = context.store.edit { it[K.nRel] = v }
    suspend fun setAutoDownloadEpisodes(v: Boolean) = context.store.edit { it[K.autoEp] = v }
    suspend fun setGeminiKey(v: String) = context.store.edit { it[K.gKey] = v.trim(); it.remove(K.gModel) }
    suspend fun setGeminiModel(v: String) = context.store.edit { it[K.gModel] = v }
    suspend fun setEqEnabled(v: Boolean) = context.store.edit { it[K.eqOn] = v }
    suspend fun setEqPreset(preset: Int, levels: List<Int>) = context.store.edit {
        it[K.eqPreset] = preset; it[K.eqLevels] = levels.joinToString(",")
    }
}
