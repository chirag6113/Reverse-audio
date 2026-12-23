package com.kindred.app.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(
    name = "session",
    // A damaged file (e.g. the phone died mid-write) must not stop the app from opening: start fresh instead.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** This install's account token. The profile itself lives on the server. */
@Singleton
class SessionStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val tokenKey = stringPreferencesKey("token")

    /** null while loading, then true/false. */
    val signedIn: Flow<Boolean> = context.dataStore.data.map { !it[tokenKey].isNullOrBlank() }

    suspend fun token(): String? = context.dataStore.data.first()[tokenKey]

    suspend fun save(token: String) {
        context.dataStore.edit { it[tokenKey] = token }
    }

    suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }
}
