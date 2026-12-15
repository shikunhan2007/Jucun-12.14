
package com.jucun.core.settings

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by
preferencesDataStore(name = "jucun_settings")

data class AppSettings(
    val theme: String = "SYSTEM",
    val color: String = "BLUE",
    val fontSize: String = "MEDIUM",
    val notifications: Boolean = true
)

class SettingsPreferences(
    private val context: Context
) {
    companion object {
        val THEME = stringPreferencesKey("theme")
        val COLOR = stringPreferencesKey("color")
        val FONT_SIZE = stringPreferencesKey("font_size")
        val NOTIFICATIONS = booleanPreferencesKey("notifications")
    }

    val settings: Flow<AppSettings> =
        context.settingsDataStore.data.map { p ->
            AppSettings(
                theme = p[THEME] ?: "SYSTEM",
                color = p[COLOR] ?: "BLUE",
                fontSize = p[FONT_SIZE] ?: "MEDIUM",
                notifications = p[NOTIFICATIONS] ?: true
            )
        }

    suspend fun setTheme(value: String) {
        context.settingsDataStore.edit {
            it[THEME] = value
        }
    }

    suspend fun setColor(value: String) {
        context.settingsDataStore.edit {
            it[COLOR] = value
        }
    }

    suspend fun setFontSize(value: String) {
        context.settingsDataStore.edit {
            it[FONT_SIZE] = value
        }
    }

    suspend fun setNotifications(value: Boolean) {
        context.settingsDataStore.edit {
            it[NOTIFICATIONS] = value
        }
    }

    suspend fun reset() {
        context.settingsDataStore.edit {
            it.clear()
        }
    }
}
