package com.livenews.core.player

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.livenews.core.BuildConfig
import com.livenews.core.data.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface PlaybackStatus {
    data object Idle : PlaybackStatus
    data object Loading : PlaybackStatus
    data object Playing : PlaybackStatus
    data class Retrying(val secondsLeft: Int) : PlaybackStatus
}

/**
 * Wraps a single ExoPlayer for live HLS channels.
 *
 * On a playback error it moves to the channel's next backup URL; once every URL has failed
 * it waits (3s, 6s, 12s, 24s, then 30s) and starts again from the first URL.
 *
 * [tile] players (extra multi-view feeds) use smaller buffers to save memory.
 *
 * [phone] players behave like a phone media app: they pause for calls and other apps' audio
 * (audio focus) and when headphones are unplugged.
 */
@OptIn(UnstableApi::class)
class LivePlayer(
    context: Context,
    private val scope: CoroutineScope,
    tile: Boolean = false,
    phone: Boolean = false,
) {

    private val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(15_000)

    /**
     * The emulator's host-accelerated "goldfish" video decoder mishandles resolution changes
     * (new frames are drawn into part of the surface, leaving the previous channel visible).
     * On the emulator only, prefer the platform software decoders instead.
     */
    private val codecSelector = MediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
        val all = MediaCodecUtil.getDecoderInfos(mimeType, requiresSecure, requiresTunneling)
        if (!DeviceCaps.isEmulator) all else all.filterNot { it.name.contains("goldfish") }.ifEmpty { all }
    }

    val player: ExoPlayer = ExoPlayer.Builder(
        context,
        DefaultRenderersFactory(context).setMediaCodecSelector(codecSelector),
    )
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory)))
        .apply {
            if (tile) {
                setLoadControl(
                    DefaultLoadControl.Builder()
                        .setBufferDurationsMs(4_000, 10_000, 1_500, 2_500)
                        .build()
                )
            }
        }
        .build()
        .apply {
            if (phone) {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    /* handleAudioFocus = */ !tile,
                )
                setHandleAudioBecomingNoisy(!tile)
            }
        }

    private val _status = MutableStateFlow<PlaybackStatus>(PlaybackStatus.Idle)
    val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    /** The channel currently loaded into the player (may be a guide preview). */
    var channel: Channel? = null
        private set

    private val _stillImage = MutableStateFlow<String?>(null)
    /** Picture to show instead of video while an audio-only channel is loaded. */
    val stillImage: StateFlow<String?> = _stillImage.asStateFlow()

    private val _playWhenReady = MutableStateFlow(true)
    /** False while paused: by the user, or because another app took the audio. */
    val playWhenReady: StateFlow<Boolean> = _playWhenReady.asStateFlow()

    private var streamIndex = 0
    private var failedRounds = 0
    private var retryJob: Job? = null
    private var resolveJob: Job? = null
    private var stopped = false

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _playWhenReady.value = playWhenReady
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING ->
                    if (_status.value !is PlaybackStatus.Retrying) _status.value = PlaybackStatus.Loading
                Player.STATE_READY -> {
                    _status.value = PlaybackStatus.Playing
                    failedRounds = 0
                }
                // A live stream should never end; treat it like a failure and reconnect.
                Player.STATE_ENDED -> onStreamFailed()
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player.seekToDefaultPosition()
                player.prepare()
                return
            }
            Log.w(TAG, "Playback error on ${channel?.id} stream #$streamIndex: ${error.errorCodeName}", error)
            onStreamFailed()
        }
    }

    /** Debug builds: which rendition each player actually decodes, and how many frames it drops. */
    private val statsListener = object : AnalyticsListener {
        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            Log.i(STATS_TAG, "${channel?.id} video ${format.width}x${format.height} " +
                "${format.frameRate}fps ${format.bitrate / 1000}kbps ${format.codecs}")
        }
    }
    private var statsJob: Job? = null

    init {
        player.addListener(listener)
        player.playWhenReady = true
        if (BuildConfig.DEBUG) {
            player.addAnalyticsListener(statsListener)
            statsJob = scope.launch {
                var lastRendered = 0
                var lastDropped = 0
                var lastSkipped = 0
                while (true) {
                    delay(10_000)
                    val c = player.videoDecoderCounters ?: continue
                    c.ensureUpdated()
                    val rendered = c.renderedOutputBufferCount
                    val dropped = c.droppedBufferCount
                    val skipped = c.skippedOutputBufferCount
                    if (rendered < lastRendered || dropped < lastDropped || skipped < lastSkipped) {
                        lastRendered = 0; lastDropped = 0; lastSkipped = 0
                    }
                    Log.i(STATS_TAG, "${channel?.id} last 10s: rendered ${rendered - lastRendered}, " +
                        "dropped ${dropped - lastDropped}, skipped ${skipped - lastSkipped}, " +
                        "audio ${if (audioEnabled) "on" else "off"}")
                    lastRendered = rendered
                    lastDropped = dropped
                    lastSkipped = skipped
                }
            }
        }
    }

    /** Tune to [ch]. No-op if it is already loaded, unless [force] is set. */
    fun play(ch: Channel, force: Boolean = false) {
        if (!force && ch.id == channel?.id &&
            (player.playbackState != Player.STATE_IDLE || resolveJob?.isActive == true)) return
        stopped = false
        channel = ch
        _stillImage.value = ch.stillImage
        streamIndex = 0
        failedRounds = 0
        startCurrent()
        // Only here, not in load(): a reconnect after an error must not undo a pause.
        player.play()
    }

    /** Called when the app goes to the background: frees the decoder and network. */
    fun stop() {
        stopped = true
        retryJob?.cancel()
        resolveJob?.cancel()
        player.stop()
        _status.value = PlaybackStatus.Idle
    }

    /** Called when the app returns: reconnects to the live edge of the last channel. */
    fun resume() {
        if (!stopped) return
        stopped = false
        channel?.let { play(it, force = true) }
    }

    /** Cap the video resolution (multi-view tiles don't need full HD). */
    fun setMaxVideoSize(width: Int, height: Int) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(width, height)
            .build()
    }

    fun clearMaxVideoSize() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearVideoSizeConstraints()
            .build()
    }

    private var audioEnabled = true
    private var videoEnabled = true

    /**
     * Audio only: the video track is switched off (nothing is decoded) and the lowest-bitrate
     * rendition is picked, which saves battery and most of the data on HLS channels whose
     * renditions differ in video quality.
     */
    fun setVideoEnabled(enabled: Boolean) {
        if (enabled == videoEnabled) return
        videoEnabled = enabled
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
            .setForceLowestBitrate(!enabled)
            .build()
    }

    /**
     * Mute by disabling the audio track rather than zeroing the volume, so a muted multi-view
     * tile doesn't decode, sync and mix audio nobody hears. Re-enabling costs a brief gap.
     */
    fun setAudioEnabled(enabled: Boolean) {
        if (enabled == audioEnabled) return
        audioEnabled = enabled
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !enabled)
            .build()
    }

    fun release() {
        retryJob?.cancel()
        resolveJob?.cancel()
        statsJob?.cancel()
        player.removeListener(listener)
        player.release()
    }

    private fun startCurrent() {
        retryJob?.cancel()
        resolveJob?.cancel()
        val ch = channel ?: return
        _status.value = PlaybackStatus.Loading
        val stream = ch.streams[streamIndex]
        Log.i(TAG, "Loading ${ch.id} stream #$streamIndex: $stream")
        if (!StreamResolver.needsResolving(stream)) {
            load(ch, stream)
            return
        }
        // Stop the previous channel while the signed link is fetched.
        player.stop()
        val index = streamIndex
        resolveJob = scope.launch {
            val url = try {
                StreamResolver.resolve(stream)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not resolve ${ch.id} stream #$index", e)
                null
            }
            if (channel?.id != ch.id || streamIndex != index || stopped) return@launch
            if (url == null) onStreamFailed() else load(ch, url)
        }
    }

    private fun load(ch: Channel, url: String) {
        // Replaces the previous channel's headers; read by each request as it opens.
        httpFactory.setDefaultRequestProperties(ch.referer?.let { mapOf("Referer" to it) }.orEmpty())
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(url)
                .setMimeType(mimeTypeFor(ch, url))
                .setMediaId(ch.id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(ch.name)
                        .setArtist(listOfNotNull(ch.country, ch.language).joinToString("  ·  "))
                        .setStation(ch.name)
                        .setArtworkUri((ch.logo ?: ch.stillImage)?.let(android.net.Uri::parse))
                        .setIsPlayable(true)
                        .build()
                )
                .build()
        )
        player.prepare()
    }

    /**
     * Radio streams get no MIME type, so ExoPlayer plays them as a progressive stream and
     * sniffs the format. DASH for .mpd URLs; everything else is HLS (many HLS URLs lack a
     * .m3u8 extension).
     */
    private fun mimeTypeFor(ch: Channel, url: String): String? = when {
        ch.audioOnly -> null
        android.net.Uri.parse(url).path.orEmpty().endsWith(".mpd", ignoreCase = true) -> MimeTypes.APPLICATION_MPD
        else -> MimeTypes.APPLICATION_M3U8
    }

    private fun onStreamFailed() {
        val ch = channel ?: return
        if (streamIndex + 1 < ch.streams.size) {
            streamIndex++
            startCurrent()
            return
        }
        streamIndex = 0
        failedRounds++
        val waitSeconds = (3 shl (failedRounds - 1).coerceAtMost(4)).coerceAtMost(30)
        retryJob?.cancel()
        retryJob = scope.launch {
            for (s in waitSeconds downTo 1) {
                _status.value = PlaybackStatus.Retrying(s)
                delay(1_000)
            }
            startCurrent()
        }
    }

    private companion object {
        const val TAG = "LivePlayer"
        const val STATS_TAG = "LiveStats"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
    }
}
