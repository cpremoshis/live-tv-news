package com.livenews.core.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Loads the channel lineup: the hosted file at [remoteUrl] (cached on success), else the last
 * successfully fetched copy. Nothing is bundled, so the first launch needs the network.
 */
class ChannelRepository(
    private val context: Context,
    private val remoteUrl: String,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cacheFile = File(context.filesDir, "channels.json")
    private val http = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun load(): ChannelLineup = withContext(Dispatchers.IO) {
        fetchRemote() ?: readCache() ?: error("Channel list unavailable and nothing cached yet")
    }

    private fun fetchRemote(): ChannelLineup? {
        if (remoteUrl.isBlank()) return null
        return runCatching {
            http.newCall(Request.Builder().url(remoteUrl).build()).execute().use { response ->
                check(response.isSuccessful) { "HTTP ${response.code}" }
                val text = response.body.string()
                parse(text).also { cacheFile.writeText(text) }
            }
        }.onFailure { Log.w(TAG, "Remote channel list unavailable, falling back", it) }
            .getOrNull()
    }

    private fun readCache(): ChannelLineup? {
        if (!cacheFile.exists()) return null
        return runCatching { parse(cacheFile.readText()) }
            .onFailure { Log.w(TAG, "Cached channel list unreadable", it) }
            .getOrNull()
    }

    private fun parse(text: String): ChannelLineup {
        val lineup = json.decodeFromString<ChannelLineup>(text)
        val usable = lineup.channels.filter { it.streams.isNotEmpty() }.sortedBy { it.number }
        require(usable.isNotEmpty()) { "Channel list has no playable channels" }
        return lineup.copy(channels = usable)
    }

    private companion object {
        const val TAG = "ChannelRepository"
    }
}
