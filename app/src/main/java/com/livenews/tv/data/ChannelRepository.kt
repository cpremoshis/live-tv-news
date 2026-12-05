package com.livenews.tv.data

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
 * Loads the channel lineup. Order of preference:
 *  1. the hosted file at [remoteUrl] (cached on success),
 *  2. the last successfully fetched copy,
 *  3. the copy bundled in assets/channels.json.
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
        fetchRemote() ?: readCache() ?: readBundled()
    }

    /** File names under assets/logos, used to prefer bundled logos over remote URLs. */
    fun bundledLogos(): Set<String> =
        context.assets.list("logos")?.toSet() ?: emptySet()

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

    private fun readBundled(): ChannelLineup =
        parse(context.assets.open("channels.json").bufferedReader().use { it.readText() })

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
