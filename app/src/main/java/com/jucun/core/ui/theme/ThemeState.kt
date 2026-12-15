package com.jucun.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.jucun.core.settings.AppSettings
import com.jucun.core.settings.SettingsPreferences

@Composable
fun rememberAppSettings(): AppSettings {
    val context = LocalContext.current
    val preferences = SettingsPreferences(context)

    val settings by preferences.settings.collectAsState(
        initial = AppSettings()
    )

    return settings
}