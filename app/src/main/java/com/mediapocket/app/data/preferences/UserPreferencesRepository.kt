package com.mediapocket.app.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "mediapocket_prefs")

class UserPreferencesRepository(
    private val context: Context,
) {
    private object Keys {
        val ACCEPTED_RESPONSIBLE_USE = booleanPreferencesKey("accepted_responsible_use")
        val LAST_EXTRACTOR_UPDATE = longPreferencesKey("last_extractor_update")
    }

    val acceptedResponsibleUse: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.ACCEPTED_RESPONSIBLE_USE] ?: false
    }

    val lastExtractorUpdate: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[Keys.LAST_EXTRACTOR_UPDATE] ?: 0L
    }

    suspend fun setAcceptedResponsibleUse(accepted: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACCEPTED_RESPONSIBLE_USE] = accepted
        }
    }

    suspend fun recordExtractorUpdate(timestampMillis: Long = System.currentTimeMillis()) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_EXTRACTOR_UPDATE] = timestampMillis
        }
    }
}
