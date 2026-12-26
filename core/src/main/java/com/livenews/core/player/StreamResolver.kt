package com.livenews.core.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Some broadcasters hand out signed stream links that expire after a few hours, so the lineup
 * stores a stable ID instead and the link is fetched fresh at tune time, as the broadcaster's
 * own web player does.
 *
 * `tvp:<videoId>`: TVP (Poland), via TVP's public tokenizer API.
 */
object StreamResolver {
    private const val TVP_PREFIX = "tvp:"

    fun needsResolving(stream: String): Boolean = stream.startsWith(TVP_PREFIX)

    /** Returns a playable URL for [stream], or throws if the broadcaster doesn't offer one. */
    suspend fun resolve(stream: String): String = withContext(Dispatchers.IO) {
        val id = stream.removePrefix(TVP_PREFIX)
        val conn = URL("https://api.tvp.pl/tokenizer/token/$id").openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        try {
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val status = json.optString("status")
            check(status == "OK") { "TVP tokenizer returned $status for $id" }
            val formats = json.optJSONArray("formats")
            val hls = (0 until (formats?.length() ?: 0))
                .map { formats!!.getJSONObject(it) }
                .firstOrNull { it.optString("mimeType") == "application/x-mpegurl" }
                ?.optString("url")
            hls?.takeIf { it.isNotEmpty() }
                ?: json.optString("url").takeIf { it.isNotEmpty() }
                ?: error("TVP tokenizer gave no stream for $id")
        } finally {
            conn.disconnect()
        }
    }
}
