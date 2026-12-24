package com.kindred.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.foliStore by preferencesDataStore(
    name = "foli",
    // A damaged file (e.g. the phone died mid-write) must not stop the app from opening: start fresh instead.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** What this phone remembers about Foli: shown or hidden, where it sits, and which tips it has already given. */
@Singleton
class FoliStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val shownKey = booleanPreferencesKey("shown")
    private val seenKey = stringSetPreferencesKey("seen")
    private val rightKey = booleanPreferencesKey("right")
    private val heightKey = floatPreferencesKey("height")

    val shown: Flow<Boolean> = context.foliStore.data.map { it[shownKey] ?: true }
    suspend fun setShown(on: Boolean) { context.foliStore.edit { it[shownKey] = on } }

    suspend fun seen(id: String) = context.foliStore.data.first()[seenKey].orEmpty().contains(id)
    suspend fun markSeen(id: String) { context.foliStore.edit { it[seenKey] = it[seenKey].orEmpty() + id } }

    /** Which side Foli floats on, and how far down (0 top … 1 bottom). */
    suspend fun place(): Pair<Boolean, Float> = context.foliStore.data.first().let { (it[rightKey] ?: true) to (it[heightKey] ?: 1f) }
    suspend fun setPlace(right: Boolean, height: Float) { context.foliStore.edit { it[rightKey] = right; it[heightKey] = height } }

    /** Forget everything when the account is deleted. */
    suspend fun clear() { context.foliStore.edit { it.clear() } }
}
