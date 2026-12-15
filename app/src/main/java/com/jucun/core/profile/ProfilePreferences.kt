package com.jucun.core.profile

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.profileDataStore by preferencesDataStore(
    name = "profile_preferences"
)

class ProfilePreferences(private val context: Context) {

    companion object {
        private val AVATAR_URI = stringPreferencesKey("avatar_uri")
    }

    val avatarUri: Flow<String?> =
        context.profileDataStore.data.map { preferences ->
            preferences[AVATAR_URI]
        }

    suspend fun saveAvatar(uri: String) {
        context.profileDataStore.edit { preferences ->
            preferences[AVATAR_URI] = uri
        }
    }

    suspend fun clearAvatar() {
        context.profileDataStore.edit { preferences ->
            preferences.remove(AVATAR_URI)
        }
    }
}