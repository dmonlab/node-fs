package com.dmonlab.nodefs.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dmonlab.nodefs.data.model.AppSettings
import com.dmonlab.nodefs.data.model.RecentLocation
import com.dmonlab.nodefs.data.model.MaterialYouStyle
import com.dmonlab.nodefs.data.model.RefreshControls
import com.dmonlab.nodefs.data.model.SortDirection
import com.dmonlab.nodefs.data.model.SortField
import com.dmonlab.nodefs.data.model.SortOrder
import com.dmonlab.nodefs.data.model.ThemeMode
import com.dmonlab.nodefs.data.model.TimestampFormat
import com.dmonlab.nodefs.data.model.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.nodeFsDataStore: DataStore<Preferences> by preferencesDataStore(name = "nodefs_settings")

class SettingsStore(context: Context) {
    private val dataStore = context.applicationContext.nodeFsDataStore

    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val materialYouStyle = stringPreferencesKey("material_you_style")
        val viewMode = stringPreferencesKey("view_mode")
        val sortField = stringPreferencesKey("sort_field")
        val sortDirection = stringPreferencesKey("sort_direction")
        val timestampFormat = stringPreferencesKey("timestamp_format")
        val refreshControls = stringPreferencesKey("refresh_controls")
        val showHiddenFiles = booleanPreferencesKey("show_hidden_files")
        val recentLocations = stringPreferencesKey("recent_locations")
        val searchHistory = stringPreferencesKey("search_history")
        val heroDismissed = booleanPreferencesKey("hero_dismissed")
    }

    val settings: Flow<AppSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            AppSettings(
                themeMode = prefs[Keys.themeMode]?.let { value -> ThemeMode.entries.firstOrNull { it.name == value } } ?: ThemeMode.SYSTEM,
                dynamicColor = prefs[Keys.dynamicColor] ?: true,
                materialYouStyle = prefs[Keys.materialYouStyle]?.let { value -> MaterialYouStyle.entries.firstOrNull { it.name == value } } ?: MaterialYouStyle.SYSTEM,
                viewMode = prefs[Keys.viewMode]?.let { value -> ViewMode.entries.firstOrNull { it.name == value } } ?: ViewMode.LIST,
                sortOrder = SortOrder(
                    field = prefs[Keys.sortField]?.let { value -> SortField.entries.firstOrNull { it.name == value } } ?: SortField.NAME,
                    direction = prefs[Keys.sortDirection]?.let { value -> SortDirection.entries.firstOrNull { it.name == value } } ?: SortDirection.ASCENDING,
                ),
                timestampFormat = prefs[Keys.timestampFormat]?.let { value -> TimestampFormat.entries.firstOrNull { it.name == value } } ?: TimestampFormat.DATE_ONLY,
                refreshControls = prefs[Keys.refreshControls]?.let { value -> RefreshControls.entries.firstOrNull { it.name == value } } ?: RefreshControls.PULL_ONLY,
                showHiddenFiles = prefs[Keys.showHiddenFiles] ?: false,
                recentLocations = prefs[Keys.recentLocations].orEmpty().lines().mapNotNull { decodeRecent(it) },
                searchHistory = prefs[Keys.searchHistory].orEmpty().lines().filter { it.isNotBlank() },
                heroDismissed = prefs[Keys.heroDismissed] ?: false,
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.themeMode] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.dynamicColor] = enabled }
    }

    suspend fun setMaterialYouStyle(style: MaterialYouStyle) {
        dataStore.edit { it[Keys.materialYouStyle] = style.name }
    }

    suspend fun setViewMode(mode: ViewMode) {
        dataStore.edit { it[Keys.viewMode] = mode.name }
    }

    suspend fun setSortOrder(order: SortOrder) {
        dataStore.edit {
            it[Keys.sortField] = order.field.name
            it[Keys.sortDirection] = order.direction.name
        }
    }

    suspend fun setTimestampFormat(format: TimestampFormat) {
        dataStore.edit { it[Keys.timestampFormat] = format.name }
    }

    suspend fun setRefreshControls(controls: RefreshControls) {
        dataStore.edit { it[Keys.refreshControls] = controls.name }
    }

    suspend fun setShowHiddenFiles(show: Boolean) {
        dataStore.edit { it[Keys.showHiddenFiles] = show }
    }

    suspend fun setHeroDismissed(dismissed: Boolean = true) {
        dataStore.edit { it[Keys.heroDismissed] = dismissed }
    }

    suspend fun recordRecent(location: RecentLocation) {
        dataStore.edit { prefs ->
            val existing = prefs[Keys.recentLocations].orEmpty().lines().mapNotNull { decodeRecent(it) }
            val updated = (listOf(location) + existing.filterNot { it.key == location.key }).take(MAX_RECENT)
            prefs[Keys.recentLocations] = updated.joinToString("\n") { encodeRecent(it) }
        }
    }

    suspend fun clearRecent() {
        dataStore.edit { it[Keys.recentLocations] = "" }
    }

    suspend fun addSearchHistory(query: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            val existing = prefs[Keys.searchHistory].orEmpty().lines().filter { it.isNotBlank() }
            val updated = (listOf(cleaned) + existing.filterNot { it.equals(cleaned, ignoreCase = true) }).take(MAX_SEARCH_HISTORY)
            prefs[Keys.searchHistory] = updated.joinToString("\n")
        }
    }

    suspend fun clearSearchHistory() {
        dataStore.edit { it[Keys.searchHistory] = "" }
    }

    private fun encodeRecent(location: RecentLocation): String =
        listOf(location.kind, location.value, location.title).joinToString(SEP) { it.replace(SEP, " ") }

    private fun decodeRecent(line: String): RecentLocation? {
        val parts = line.split(SEP)
        if (parts.size < 3) return null
        return RecentLocation(kind = parts[0], value = parts[1], title = parts[2])
    }

    private companion object {
        const val SEP = "\u001F"
        const val MAX_RECENT = 12
        const val MAX_SEARCH_HISTORY = 8
    }
}
