package com.livenews.core.data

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
    /** Radio: the streams are plain audio (e.g. Icecast MP3), not HLS or DASH. */
    val audioOnly: Boolean = false,
    /** 16:9 image shown in place of video for an audio-only channel. */
    val artwork: String? = null,
    /** Sent as the Referer header with every stream request, for CDNs that refuse requests without it. */
    val referer: String? = null,
    /** HLS URLs in priority order (audio URLs if [audioOnly]); later entries are backups. */
    val streams: List<String>,
) {
    /** The picture to show instead of video, or null for a normal TV channel. */
    val stillImage: String? get() = artwork?.takeIf { audioOnly }
}
