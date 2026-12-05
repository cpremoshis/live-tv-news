package com.livenews.tv.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.livenews.tv.BuildConfig
import com.livenews.tv.data.Channel
import com.livenews.tv.data.ChannelLineup
import com.livenews.tv.data.ChannelRepository
import com.livenews.tv.data.UserPrefs
import com.livenews.tv.player.DeviceCaps
import com.livenews.tv.player.LivePlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Mode { Watching, QuickList, Guide, MultiPicker, MultiView }

/**
 * An active multi-view grid. [players] lines up with [channels]; a null entry is the tile
 * shown by the main player (the channel that was already playing, so it doesn't reload).
 */
data class MultiViewState(
    val channels: List<Channel>,
    val players: List<LivePlayer?>,
    val focus: Int,
    /** Non-null while the focused tile is being moved (long-press OK); holds the layout to restore on cancel. */
    val moveOrigin: MultiViewState? = null,
) {
    val moving: Boolean get() = moveOrigin != null
}

data class GuideSection(val id: String, val title: String, val channels: List<Channel>)

data class UiState(
    val loading: Boolean = true,
    val error: String? = null,
    val channels: List<Channel> = emptyList(),
    val sections: List<GuideSection> = emptyList(),
    val categoryNames: Map<String, String> = emptyMap(),
    /** Image model (asset URI or URL) per channel id; null = draw a monogram. */
    val logos: Map<String, String?> = emptyMap(),
    val favorites: Set<String> = emptySet(),
    val current: Channel? = null,
    val mode: Mode = Mode.Watching,
    val bannerVisible: Boolean = false,
    /** Most tiles this device can show at once (from its decoder limits); < 2 = no multi-view. */
    val multiMax: Int = 0,
    /** Channels ticked in the multi-view picker, in tile order. */
    val multiPicks: List<String> = emptyList(),
    val multi: MultiViewState? = null,
    /** Set after going full screen from multi-view: BACK returns to this grid. */
    val returnToMulti: List<Channel>? = null,
    /** Short transient message (e.g. "Up to 4 channels"). */
    val toast: String? = null,
) {
    fun categoryName(ch: Channel): String = categoryNames[ch.category] ?: ch.category

    /**
     * Per-channel location label: its country (or its category if no country is set), plus its
     * language.
     */
    fun location(ch: Channel): String {
        val place = ch.country ?: categoryName(ch)
        return if (ch.language != null) "$place  ·  ${ch.language}" else place
    }
}

class TvViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = ChannelRepository(app, BuildConfig.CHANNEL_LIST_URL)
    private val prefs = UserPrefs(app)
    val livePlayer = LivePlayer(app, viewModelScope)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var bannerJob: Job? = null
    private var previewJob: Job? = null
    private var toastJob: Job? = null

    init {
        viewModelScope.launch {
            val lineup = try {
                repo.load()
            } catch (e: Exception) {
                Log.e(TAG, "No channel list available", e)
                _state.update { it.copy(loading = false, error = "Couldn't load the channel list.") }
                return@launch
            }
            Log.i(TAG, "Loaded ${lineup.channels.size} channels")
            val assets = repo.bundledLogos()
            val logos = lineup.channels.associate { ch ->
                ch.id to ("${ch.id}.png".takeIf { it in assets }
                    ?.let { "file:///android_asset/logos/$it" } ?: ch.logo)
            }
            val multiMax = withContext(Dispatchers.Default) {
                DeviceCaps.maxConcurrentVideoDecoders().coerceIn(1, MAX_TILES)
            }
            val favorites = prefs.favorites.first()
            val lastId = prefs.lastChannelId.first()
            val start = lineup.channels.firstOrNull { it.id == lastId } ?: lineup.channels.first()

            _state.update {
                it.copy(
                    loading = false,
                    channels = lineup.channels,
                    categoryNames = lineup.categories.associate { c -> c.id to c.name },
                    logos = logos,
                    favorites = favorites,
                    sections = buildSections(lineup, favorites),
                    multiMax = multiMax,
                )
            }
            Log.i(TAG, "Starting on ${start.id}")
            tune(start)

            prefs.favorites.collect { favs ->
                _state.update { it.copy(favorites = favs, sections = buildSections(lineup, favs)) }
            }
        }
    }

    // ---- Watching ---------------------------------------------------------------------------

    fun tune(ch: Channel) {
        previewJob?.cancel()
        livePlayer.play(ch)
        _state.update { it.copy(current = ch) }
        showBanner()
        viewModelScope.launch { prefs.setLastChannel(ch.id) }
    }

    /** Move [delta] channels through the lineup (wrapping). -1 = up the guide, +1 = down. */
    fun step(delta: Int) {
        val s = _state.value
        if (s.channels.isEmpty()) return
        val i = s.channels.indexOfFirst { it.id == s.current?.id }.coerceAtLeast(0)
        tune(s.channels[(i + delta).mod(s.channels.size)])
    }

    fun showBanner() {
        bannerJob?.cancel()
        _state.update { it.copy(bannerVisible = true) }
        bannerJob = viewModelScope.launch {
            delay(BANNER_MS)
            _state.update { it.copy(bannerVisible = false) }
        }
    }

    // ---- Overlays ---------------------------------------------------------------------------

    fun openGuide() {
        bannerJob?.cancel()
        _state.update { it.copy(mode = Mode.Guide, bannerVisible = false, returnToMulti = null) }
    }

    fun openQuickList() {
        bannerJob?.cancel()
        _state.update { it.copy(mode = Mode.QuickList, bannerVisible = false) }
    }

    fun closeQuickList() {
        _state.update { it.copy(mode = Mode.Watching) }
    }

    /** Guide focus moved to [ch]: switch the preview once focus has rested there briefly. */
    fun previewInGuide(ch: Channel) {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(PREVIEW_DELAY_MS)
            livePlayer.play(ch)
        }
    }

    /** Pick a channel from the guide or quick list and go full screen on it. */
    fun select(ch: Channel) {
        _state.update { it.copy(mode = Mode.Watching) }
        tune(ch)
    }

    fun toggleFavorite(ch: Channel) {
        viewModelScope.launch { prefs.toggleFavorite(ch.id) }
    }

    // ---- Multi-view -------------------------------------------------------------------------

    /** RIGHT while watching: open the picker with the current channel and last set pre-ticked. */
    fun openMultiPicker() {
        val s = _state.value
        if (s.multiMax < 2) {
            flash("Multi-view isn't supported on this device")
            return
        }
        bannerJob?.cancel()
        viewModelScope.launch {
            val last = prefs.multiView.first().filter { id -> s.channels.any { it.id == id } }
            val picks = (listOfNotNull(s.current?.id) + last).distinct().take(s.multiMax)
            _state.update {
                it.copy(mode = Mode.MultiPicker, multiPicks = picks, bannerVisible = false, returnToMulti = null)
            }
        }
    }

    /** RIGHT on a right-hand tile: reopen the picker over the grid, ticked with the grid's channels. */
    private fun openMultiPickerFromGrid() {
        val multi = _state.value.multi ?: return
        _state.update { it.copy(mode = Mode.MultiPicker, multiPicks = multi.channels.map { ch -> ch.id }) }
    }

    /** LEFT/BACK in the picker: back to the grid if it was opened from one, else full screen. */
    fun closeMultiPicker() {
        _state.update { it.copy(mode = if (it.multi != null) Mode.MultiView else Mode.Watching) }
    }

    fun toggleMultiPick(ch: Channel) {
        val s = _state.value
        when {
            ch.id in s.multiPicks -> _state.update { it.copy(multiPicks = it.multiPicks - ch.id) }
            s.multiPicks.size >= s.multiMax -> flash("Up to ${s.multiMax} channels")
            else -> _state.update { it.copy(multiPicks = it.multiPicks + ch.id) }
        }
    }

    fun startMultiViewFromPicks() {
        val s = _state.value
        val chosen = s.multiPicks.mapNotNull { id -> s.channels.firstOrNull { it.id == id } }
        if (chosen.size < 2) {
            flash("Pick at least 2 channels")
            return
        }
        viewModelScope.launch { prefs.setMultiView(chosen.map { it.id }) }
        startMultiView(chosen)
    }

    private fun startMultiView(channels: List<Channel>) {
        previewJob?.cancel()
        bannerJob?.cancel()
        // When changing an open grid, channels that stay keep their running players.
        val old = _state.value.multi
        val reusable = old?.channels.orEmpty().zip(old?.players.orEmpty())
            .mapNotNull { (ch, p) -> p?.let { ch.id to it } }
            .toMap(mutableMapOf())
        val (w, h) = if (channels.size <= 2) 1280 to 720 else 960 to 540
        // The main player keeps whichever chosen channel it is already showing.
        var mainIndex = channels.indexOfFirst { it.id == livePlayer.channel?.id }
        if (mainIndex < 0) {
            mainIndex = channels.indexOfFirst { it.id !in reusable }.takeIf { it >= 0 } ?: 0
            livePlayer.play(channels[mainIndex])
        }
        livePlayer.setMaxVideoSize(w, h)
        val players = channels.mapIndexed { i, ch ->
            if (i == mainIndex) null
            else (reusable.remove(ch.id) ?: LivePlayer(getApplication(), viewModelScope, tile = true).apply { play(ch) })
                .apply { setMaxVideoSize(w, h) }
        }
        reusable.values.forEach { it.release() }
        // Keep the highlight (and sound) on the same channel if it is still in the grid.
        val focusId = old?.let { it.channels[it.focus].id }
        val focus = channels.indexOfFirst { it.id == focusId }.takeIf { it >= 0 } ?: mainIndex
        val multi = MultiViewState(channels, players, focus = focus)
        applyMultiAudio(multi)
        _state.update {
            it.copy(mode = Mode.MultiView, multi = multi, returnToMulti = null, bannerVisible = false)
        }
    }

    /** D-pad in the grid: moves the highlight, or the held tile when rearranging. */
    fun multiArrow(dx: Int, dy: Int) {
        val multi = _state.value.multi ?: return
        val count = multi.channels.size
        // RIGHT with nothing further right: reopen the picker to change the channels.
        val atRightEdge = multi.focus % 2 == 1 || (count == 3 && multi.focus == 2)
        if (dx > 0 && atRightEdge && !multi.moving) {
            openMultiPickerFromGrid()
            return
        }
        val next = if (count == 3 && multi.focus == 2) {
            // Centred bottom tile: UP goes to the top-left tile; LEFT does nothing.
            if (dy < 0) 0 else return
        } else {
            val col = (multi.focus % 2 + dx).coerceIn(0, 1)
            val row = (multi.focus / 2 + dy).coerceIn(0, 1)
            // With three feeds, DOWN from either top tile lands on the centred bottom tile.
            (row * 2 + col).let { if (count == 3 && it == 3) 2 else it }
        }
        if (next == multi.focus || next >= count) return
        val updated = if (multi.moving) {
            // Swap the held tile with its neighbour; it stays highlighted (and keeps the sound).
            multi.copy(
                channels = multi.channels.swapped(multi.focus, next),
                players = multi.players.swapped(multi.focus, next),
                focus = next,
            )
        } else {
            multi.copy(focus = next)
        }
        applyMultiAudio(updated)
        _state.update { it.copy(multi = updated) }
    }

    /** Long-press OK in the grid: pick up the highlighted tile so the D-pad moves it. */
    fun startMoveTile() {
        val multi = _state.value.multi ?: return
        if (multi.moving || multi.channels.size < 2) return
        _state.update { it.copy(multi = multi.copy(moveOrigin = multi)) }
    }

    /** OK in the grid: drop a held tile in place, otherwise go full screen on the highlighted tile. */
    fun multiOk() {
        val multi = _state.value.multi ?: return
        if (multi.moving) {
            _state.update { it.copy(multi = multi.copy(moveOrigin = null)) }
            viewModelScope.launch { prefs.setMultiView(multi.channels.map { it.id }) }
        } else {
            multiFullscreen()
        }
    }

    /** BACK in the grid: cancel a move in progress, otherwise leave multi-view. */
    fun multiBack() {
        val multi = _state.value.multi ?: return
        val origin = multi.moveOrigin
        if (origin != null) {
            applyMultiAudio(origin)
            _state.update { it.copy(multi = origin) }
        } else {
            exitMultiView()
        }
    }

    private fun <T> List<T>.swapped(a: Int, b: Int): List<T> =
        toMutableList().also { val t = it[a]; it[a] = it[b]; it[b] = t }

    /** Watch the highlighted tile full screen; BACK will return to the grid. */
    private fun multiFullscreen() {
        val multi = _state.value.multi ?: return
        val ch = multi.channels[multi.focus]
        leaveMultiView()
        _state.update { it.copy(mode = Mode.Watching, returnToMulti = multi.channels) }
        tune(ch)
    }

    /** BACK in the grid: leave multi-view, full screen on the main player's channel. */
    fun exitMultiView() {
        leaveMultiView()
        _state.update { it.copy(mode = Mode.Watching, returnToMulti = null, current = livePlayer.channel) }
        showBanner()
    }

    /** BACK after going full screen from the grid. */
    fun returnToMultiView() {
        val channels = _state.value.returnToMulti ?: return
        startMultiView(channels)
    }

    private fun leaveMultiView() {
        releaseTiles()
        livePlayer.clearMaxVideoSize()
        livePlayer.setAudioEnabled(true)
        _state.update { it.copy(multi = null) }
    }

    private fun releaseTiles() {
        _state.value.multi?.players?.forEach { it?.release() }
    }

    /** Sound follows the highlighted tile; the others have their audio track switched off. */
    private fun applyMultiAudio(multi: MultiViewState) {
        multi.players.forEachIndexed { i, p ->
            (p ?: livePlayer).setAudioEnabled(i == multi.focus)
        }
    }

    private fun flash(message: String) {
        toastJob?.cancel()
        _state.update { it.copy(toast = message) }
        toastJob = viewModelScope.launch {
            delay(2_500)
            _state.update { it.copy(toast = null) }
        }
    }

    // ---- Lifecycle --------------------------------------------------------------------------

    fun onStart() {
        livePlayer.resume()
        _state.value.multi?.players?.forEach { it?.resume() }
    }

    fun onStop() {
        livePlayer.stop()
        _state.value.multi?.players?.forEach { it?.stop() }
    }

    override fun onCleared() {
        releaseTiles()
        livePlayer.release()
    }

    private fun buildSections(lineup: ChannelLineup, favorites: Set<String>): List<GuideSection> {
        val sections = mutableListOf<GuideSection>()
        val favs = lineup.channels.filter { it.id in favorites }
        if (favs.isNotEmpty()) sections += GuideSection(FAVORITES_ID, "Favorites", favs)
        val known = lineup.categories.map { it.id }.toSet()
        lineup.categories.forEach { cat ->
            val chans = lineup.channels.filter { it.category == cat.id }
            if (chans.isNotEmpty()) sections += GuideSection(cat.id, cat.name, chans)
        }
        val other = lineup.channels.filter { it.category !in known }
        if (other.isNotEmpty()) sections += GuideSection("other", "Other", other)
        return sections
    }

    companion object {
        const val FAVORITES_ID = "favorites"
        private const val TAG = "TvViewModel"
        private const val BANNER_MS = 4_500L
        private const val PREVIEW_DELAY_MS = 500L
        private const val MAX_TILES = 4
    }
}
