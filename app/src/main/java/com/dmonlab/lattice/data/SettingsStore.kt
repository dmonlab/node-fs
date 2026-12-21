package com.dmonlab.lattice.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dmonlab.lattice.data.model.AppSettings
import com.dmonlab.lattice.data.model.SortDirection
import com.dmonlab.lattice.data.model.SortField
import com.dmonlab.lattice.data.model.SortOrder
import com.dmonlab.lattice.data.model.ThemeMode
import com.dmonlab.lattice.data.model.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.latticeDataStore: DataStore<Preferences> by preferencesDataStore(name = "lattice_settings")

class SettingsStore(context: Context) {
    private val dataStore = context.applicationContext.latticeDataStore

    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val viewMode = stringPreferencesKey("view_mode")
        val sortField = stringPreferencesKey("sort_field")
        val sortDirection = stringPreferencesKey("sort_direction")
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
                viewMode = prefs[Keys.viewMode]?.let { value -> ViewMode.entries.firstOrNull { it.name == value } } ?: ViewMode.LIST,
                sortOrder = SortOrder(
                    field = prefs[Keys.sortField]?.let { value -> SortField.entries.firstOrNull { it.name == value } } ?: SortField.NAME,
                    direction = prefs[Keys.sortDirection]?.let { value -> SortDirection.entries.firstOrNull { it.name == value } } ?: SortDirection.ASCENDING,
                ),
                heroDismissed = prefs[Keys.heroDismissed] ?: false,
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.themeMode] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.dynamicColor] = enabled }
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

    suspend fun setHeroDismissed(dismissed: Boolean = true) {
        dataStore.edit { it[Keys.heroDismissed] = dismissed }
    }
}
