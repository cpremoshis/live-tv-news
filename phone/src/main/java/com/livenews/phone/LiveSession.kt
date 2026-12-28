package com.livenews.phone

import android.app.Application
import android.util.Log
import com.livenews.core.BuildConfig
import com.livenews.core.data.Channel
import com.livenews.core.data.ChannelLineup
import com.livenews.core.data.ChannelRepository
import com.livenews.core.data.GuideSection
import com.livenews.core.data.UserPrefs
import com.livenews.core.data.buildSections
import com.livenews.core.data.locationLabel
import com.livenews.core.data.placeLabel
import com.livenews.core.player.DeviceCaps
import com.livenews.core.player.LivePlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SessionState(
    val loading: Boolean = true,
    val error: String? = null,
    val channels: List<Channel> = emptyList(),
    val sections: List<GuideSection> = emptyList(),
    val categoryNames: Map<String, String> = emptyMap(),
    val favorites: Set<String> = emptySet(),
    /** The channel on the main player. */
    val current: Channel? = null,
    /** Audio only, chosen by the user; stays on across channel changes until switched back. */
    val videoOff: Boolean = false,
    /** Most multi-view tiles this phone can decode at once; < 2 = no multi-view. */
    val multiMax: Int = 0,
) {
    fun location(ch: Channel): String = ch.locationLabel(categoryName(ch))
    fun place(ch: Channel): String = ch.placeLabel(categoryName(ch))
    private fun categoryName(ch: Channel): String = categoryNames[ch.category] ?: ch.category
}

/**
 * The app's playback, which outlives any screen: the lineup, the main player and the channel on
 * it. The activity draws it; [PlaybackService] exposes it to the media notification, so channels
 * can change and audio keeps playing while the app is in the background.
 */
class LiveSession(private val app: Application) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repo = ChannelRepository(app, BuildConfig.CHANNEL_LIST_URL)
    private val prefs = UserPrefs(app)
    val player = LivePlayer(app, scope, phone = true)
    private val shortcuts = ChannelShortcuts(app)

    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** No screen is showing the video (app in the background with no PiP window, or screen off). */
    private var inBackground = false
    private var loadJob: Job? = null
    private var shortcutJob: Job? = null
    private var recentJob: Job? = null
    /** Asked for (by a shortcut) before the lineup had loaded. */
    private var pendingChannelId: String? = null

    init {
        load()
    }

    /** Download the lineup (or use the cached copy) and start the last watched channel. */
    fun load() {
        if (loadJob?.isActive == true) return
        loadJob = scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val lineup: ChannelLineup = try {
                repo.load()
            } catch (e: Exception) {
                Log.e(TAG, "No channel list available", e)
                _state.update {
                    it.copy(loading = false, error = "Couldn't download the channel list. Check the internet connection and try again.")
                }
                return@launch
            }
            val multiMax = withContext(Dispatchers.Default) {
                DeviceCaps.maxConcurrentVideoDecoders().coerceIn(1, MAX_TILES)
            }
            val favorites = prefs.favorites.first()
            val videoOff = prefs.videoOff.first()
            val lastId = prefs.lastChannelId.first()
            val start = lineup.channels.firstOrNull { it.id == pendingChannelId }
                ?: lineup.channels.firstOrNull { it.id == lastId }
                ?: lineup.channels.first()
            pendingChannelId = null
            _state.update {
                it.copy(
                    loading = false,
                    channels = lineup.channels,
                    categoryNames = lineup.categories.associate { c -> c.id to c.name },
                    favorites = favorites,
                    sections = buildSections(lineup, favorites),
                    videoOff = videoOff,
                    multiMax = multiMax,
                )
            }
            applyVideo()
            tune(start)
            // Also on every start, so shortcuts pick up lineup changes (names, logos, removals).
            launch {
                prefs.recentChannels.distinctUntilChanged().collect { ids ->
                    val byId = lineup.channels.associateBy { it.id }
                    shortcutJob?.cancel()
                    shortcutJob = scope.launch { shortcuts.update(ids.mapNotNull(byId::get), lineup.channels) }
                }
            }
            prefs.favorites.collect { favs ->
                _state.update { it.copy(favorites = favs, sections = buildSections(lineup, favs)) }
            }
        }
    }

    fun tune(ch: Channel) {
        // Picking the channel that is already on, while it is paused, starts it again.
        player.play(ch, force = !player.playWhenReady.value)
        _state.update { it.copy(current = ch) }
        scope.launch { prefs.setLastChannel(ch.id) }
        // Counts as watched once it has stayed on a while, so flicking past doesn't.
        recentJob?.cancel()
        recentJob = scope.launch {
            delay(RECENT_AFTER_MS)
            prefs.addRecent(ch.id, keep = RECENT_KEEP)
        }
    }

    /** Ask the launcher to add [ch] to the home screen. */
    suspend fun pinToHome(ch: Channel): ChannelShortcuts.PinResult = shortcuts.requestPin(ch)

    /** Opened from a channel shortcut. An unknown channel (no longer in the lineup) is ignored. */
    fun openFromShortcut(channelId: String) {
        shortcuts.reportUsed(channelId)
        val s = _state.value
        if (s.channels.isEmpty()) {
            pendingChannelId = channelId
            return
        }
        s.channels.firstOrNull { it.id == channelId }?.let(::tune)
    }

    /** Move [delta] channels through the lineup (wrapping): +1 = next, -1 = previous. */
    fun step(delta: Int) {
        val s = _state.value
        if (s.channels.isEmpty()) return
        val i = s.channels.indexOfFirst { it.id == s.current?.id }.coerceAtLeast(0)
        tune(s.channels[(i + delta).mod(s.channels.size)])
    }

    fun toggleFavorite(ch: Channel) {
        scope.launch { prefs.toggleFavorite(ch.id) }
    }

    fun setVideoOff(off: Boolean) {
        _state.update { it.copy(videoOff = off) }
        applyVideo()
        scope.launch { prefs.setVideoOff(off) }
    }

    /** Tapped on the video: hold the picture and sound until [resumeLive]. */
    fun pause() {
        player.player.pause()
    }

    /** Pick up again at the live edge: after a pause, or after playback was stopped. */
    fun resumeLive() {
        val ch = _state.value.current ?: return
        player.play(ch, force = true)
    }

    /** A screen shows the video again. A paused or stopped stream restarts at the live edge. */
    fun onForeground() {
        inBackground = false
        applyVideo()
        if (!player.playWhenReady.value || player.status.value == com.livenews.core.player.PlaybackStatus.Idle) {
            resumeLive()
        }
    }

    /** Nothing shows the video: keep the sound going, but stop decoding pictures. */
    fun onBackground() {
        inBackground = true
        applyVideo()
    }

    /** The user closed the PiP window or swiped the app away: stop until the app is opened again. */
    fun stopPlayback() {
        player.stop()
    }

    private fun applyVideo() {
        player.setVideoEnabled(!inBackground && !_state.value.videoOff)
    }

    private companion object {
        const val TAG = "LiveSession"
        const val MAX_TILES = 4
        const val RECENT_AFTER_MS = 10_000L
        /** A few spare, in case recent channels leave the lineup. */
        const val RECENT_KEEP = 6
    }
}
