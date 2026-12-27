package com.livenews.core.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "user_prefs")

/**
 * Small persisted user state: last watched channel, favorites, last multi-view set and (phone)
 * whether video is switched off and the recently watched channels.
 */
class UserPrefs(context: Context) {
    private val store = context.applicationContext.dataStore

    val lastChannelId: Flow<String?> = store.data.map { it[LAST_CHANNEL] }
    val favorites: Flow<Set<String>> = store.data.map { it[FAVORITES] ?: emptySet() }

    /** Last multi-view selection, in tile order. */
    val multiView: Flow<List<String>> = store.data.map { prefs ->
        prefs[MULTI_VIEW]?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
    }

    /** Phone: audio only. Stays on across channel changes and restarts until switched back. */
    val videoOff: Flow<Boolean> = store.data.map { it[VIDEO_OFF] ?: false }

    /** Phone: recently watched channel ids, most recent first. */
    val recentChannels: Flow<List<String>> = store.data.map { prefs ->
        prefs[RECENT]?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
    }

    /** Move [id] to the front of the recent channels, keeping the [keep] most recent. */
    suspend fun addRecent(id: String, keep: Int) {
        store.edit { prefs ->
            val old = prefs[RECENT]?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
            prefs[RECENT] = (listOf(id) + (old - id)).take(keep).joinToString(",")
        }
    }

    suspend fun setVideoOff(off: Boolean) {
        store.edit { it[VIDEO_OFF] = off }
    }

    suspend fun setMultiView(ids: List<String>) {
        store.edit { it[MULTI_VIEW] = ids.joinToString(",") }
    }

    suspend fun setLastChannel(id: String) {
        store.edit { it[LAST_CHANNEL] = id }
    }

    suspend fun toggleFavorite(id: String) {
        store.edit { prefs ->
            val current = prefs[FAVORITES] ?: emptySet()
            prefs[FAVORITES] = if (id in current) current - id else current + id
        }
    }

    private companion object {
        val LAST_CHANNEL = stringPreferencesKey("last_channel")
        val FAVORITES = stringSetPreferencesKey("favorites")
        val MULTI_VIEW = stringPreferencesKey("multi_view")
        val VIDEO_OFF = booleanPreferencesKey("video_off")
        val RECENT = stringPreferencesKey("recent_channels")
    }
}
