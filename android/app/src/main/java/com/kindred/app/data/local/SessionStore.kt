package com.kindred.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "session")

/** Minimal local session (stub auth for the first slice; swap for real auth later). */
@Singleton
class SessionStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val signedIn = booleanPreferencesKey("signed_in")
    private val displayName = stringPreferencesKey("display_name")

    val isSignedIn: Flow<Boolean> = context.dataStore.data.map { it[signedIn] ?: false }
    val name: Flow<String> = context.dataStore.data.map { it[displayName] ?: "" }

    suspend fun signIn(name: String) {
        context.dataStore.edit {
            it[signedIn] = true
            it[displayName] = name
        }
    }

    suspend fun signOut() {
        context.dataStore.edit {
            it[signedIn] = false
            it[displayName] = ""
        }
    }
}
