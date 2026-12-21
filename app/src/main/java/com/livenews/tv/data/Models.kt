package com.livenews.tv.data

import kotlinx.serialization.Serializable

/** The channel list file (lineup/channels.json in this repo, downloaded at each launch). */
@Serializable
data class ChannelLineup(
    val version: Int = 1,
    val updated: String? = null,
    val categories: List<Category> = emptyList(),
    val channels: List<Channel> = emptyList(),
)

@Serializable
data class Category(
    val id: String,
    val name: String,
)

@Serializable
data class Channel(
    val id: String,
    val number: Int,
    val name: String,
    val category: String,
    /** Country of origin, shown beside the broadcast icon (falls back to the category name). */
    val country: String? = null,
    /** Broadcast language, e.g. "English". */
    val language: String? = null,
    val logo: String? = null,
    /** "official" = broadcaster's own CDN, "fast-partner" = third-party FAST distributor feed. */
    val source: String? = null,
    /** HLS URLs in priority order; later entries are backups. */
    val streams: List<String>,
)
