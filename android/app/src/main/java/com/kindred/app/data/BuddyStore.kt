package com.kindred.app.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.buddyStore by preferencesDataStore(name = "buddy", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

/** What this phone keeps about the buddy: a copy to show while offline, and this phone's own choices. */
@Singleton
class BuddyStore @Inject constructor(@ApplicationContext private val context: Context, private val json: Json) {
    private val copyKey = stringPreferencesKey("copy")
    private val soundKey = booleanPreferencesKey("sound")
    private val remindersKey = booleanPreferencesKey("reminders")
    private val sentKey = intPreferencesKey("reminders_sent")

    suspend fun copy(): Buddy? = context.buddyStore.data.first()[copyKey]?.let { runCatching { json.decodeFromString(Buddy.serializer(), it) }.getOrNull() }
    suspend fun keep(buddy: Buddy?) {
        context.buddyStore.edit { if (buddy == null) it.remove(copyKey) else it[copyKey] = json.encodeToString(Buddy.serializer(), buddy) }
    }

    val sound: Flow<Boolean> = context.buddyStore.data.map { it[soundKey] ?: true }
    suspend fun setSound(on: Boolean) { context.buddyStore.edit { it[soundKey] = on } }

    /** Off until the player turns them on. */
    val reminders: Flow<Boolean> = context.buddyStore.data.map { it[remindersKey] ?: false }
    suspend fun setReminders(on: Boolean) { context.buddyStore.edit { it[remindersKey] = on } }

    /** How many reminders went out since the app was last opened. */
    suspend fun remindersSent(): Int = context.buddyStore.data.first()[sentKey] ?: 0
    suspend fun setRemindersSent(n: Int) { context.buddyStore.edit { it[sentKey] = n } }

    suspend fun clear() { context.buddyStore.edit { it.clear() } }
}
