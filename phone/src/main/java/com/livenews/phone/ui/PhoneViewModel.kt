package com.livenews.phone.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.livenews.core.data.Channel
import com.livenews.core.player.LivePlayer
import com.livenews.phone.ChannelShortcuts
import com.livenews.phone.liveSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Side panels over the full-screen video. */
enum class Panel { None, Channels, MultiPicker }

/**
 * An active multi-view grid. [players] lines up with [channels]; a null entry is the tile shown
 * by the main player. [focus] is the tile with the sound.
 */
data class MultiState(
    val channels: List<Channel>,
    val players: List<LivePlayer?>,
    val focus: Int,
)

data class ScreenState(
    /** Full screen: the tap-to-show controls. */
    val controlsVisible: Boolean = false,
    val panel: Panel = Panel.None,
    /** Channels ticked in the multi-view picker, in tile order. */
    val multiPicks: List<String> = emptyList(),
    val multi: MultiState? = null,
    /** Short message at the bottom of the screen. */
    val toast: String? = null,
)

/** What the screen shows on top of [com.livenews.phone.LiveSession]: controls, panels, multi-view. */
class PhoneViewModel(app: Application) : AndroidViewModel(app) {

    val session = app.liveSession

    private val _screen = MutableStateFlow(ScreenState())
    val screen: StateFlow<ScreenState> = _screen.asStateFlow()

    private var controlsJob: Job? = null
    private var toastJob: Job? = null

    // ---- Full-screen controls ---------------------------------------------------------------

    fun toggleControls() {
        if (_screen.value.controlsVisible) hideControls() else showControls()
    }

    /** Show the controls; they hide again after a few seconds without a touch. */
    fun showControls() {
        controlsJob?.cancel()
        _screen.update { it.copy(controlsVisible = true) }
        controlsJob = viewModelScope.launch {
            delay(CONTROLS_MS)
            _screen.update { it.copy(controlsVisible = false) }
        }
    }

    fun hideControls() {
        controlsJob?.cancel()
        _screen.update { it.copy(controlsVisible = false) }
    }

    /** A control was used: keep the controls up for another few seconds. */
    fun touchControls() {
        if (_screen.value.controlsVisible) showControls()
    }

    fun step(delta: Int) {
        session.step(delta)
        touchControls()
    }

    fun toggleVideo() {
        val off = !session.state.value.videoOff
        if (off && _screen.value.multi != null) leaveMulti()
        session.setVideoOff(off)
        touchControls()
    }

    fun toggleFavorite(ch: Channel) {
        val adding = ch.id !in session.state.value.favorites
        session.toggleFavorite(ch)
        flash(if (adding) "Added ${ch.name} to Favorites" else "Removed ${ch.name} from Favorites")
    }

    /** Swiped guide row: ask the launcher to put the channel on the home screen. */
    fun pinToHome(ch: Channel) {
        viewModelScope.launch {
            when (session.pinToHome(ch)) {
                ChannelShortcuts.PinResult.Requested -> Unit // the launcher shows its own dialog
                ChannelShortcuts.PinResult.AlreadyPinned -> flash("${ch.name} is already on the home screen")
                ChannelShortcuts.PinResult.Unsupported -> flash("This home screen doesn't support pinning")
            }
        }
    }

    // ---- Panels -----------------------------------------------------------------------------

    fun openChannels() {
        hideControls()
        _screen.update { it.copy(panel = Panel.Channels) }
    }

    fun closePanel() {
        _screen.update { it.copy(panel = Panel.None) }
    }

    /** Tap a channel in the guide or the channel panel. */
    fun select(ch: Channel) {
        _screen.update { it.copy(panel = Panel.None) }
        session.tune(ch)
    }

    /** Opened from a channel shortcut (app icon menu or home screen): that channel, on its own. */
    fun openFromShortcut(channelId: String) {
        val multi = _screen.value.multi
        if (multi != null) {
            multi.players.forEach { it?.release() }
            session.player.clearMaxVideoSize()
            session.player.setAudioEnabled(true)
        }
        _screen.update { it.copy(multi = null, panel = Panel.None) }
        session.openFromShortcut(channelId)
    }

    // ---- Multi-view -------------------------------------------------------------------------

    /** Whether multi-view can open now; says why not otherwise. */
    fun canOpenMulti(): Boolean {
        val s = session.state.value
        return when {
            s.multiMax < 2 -> { flash("Multi-view isn't supported on this phone"); false }
            s.videoOff -> { flash("Turn video on to use multi-view"); false }
            else -> true
        }
    }

    /** Open the picker: ticked with the open grid's channels, else the current channel. */
    fun openMultiPicker() {
        if (!canOpenMulti()) return
        hideControls()
        val s = session.state.value
        val picks = _screen.value.multi?.channels?.map { it.id }
            ?: listOfNotNull(s.current?.id)
        _screen.update { it.copy(panel = Panel.MultiPicker, multiPicks = picks) }
    }

    fun toggleMultiPick(ch: Channel) {
        val max = session.state.value.multiMax
        val picks = _screen.value.multiPicks
        when {
            ch.id in picks -> _screen.update { it.copy(multiPicks = picks - ch.id) }
            picks.size >= max -> flash("Up to $max channels")
            else -> _screen.update { it.copy(multiPicks = picks + ch.id) }
        }
    }

    fun startMultiFromPicks() {
        val channels = session.state.value.channels
        val chosen = _screen.value.multiPicks.mapNotNull { id -> channels.firstOrNull { it.id == id } }
        if (chosen.size < 2) {
            flash("Pick at least 2 channels")
            return
        }
        startMulti(chosen)
    }

    private fun startMulti(channels: List<Channel>) {
        val main = session.player
        // When changing an open grid, channels that stay keep their running players.
        val old = _screen.value.multi
        val reusable = old?.channels.orEmpty().zip(old?.players.orEmpty())
            .mapNotNull { (ch, p) -> p?.let { ch.id to it } }
            .toMap(mutableMapOf())
        val (w, h) = if (channels.size <= 2) 1280 to 720 else 960 to 540
        // The main player keeps whichever chosen channel it is already showing.
        var mainIndex = channels.indexOfFirst { it.id == main.channel?.id }
        if (mainIndex < 0) {
            mainIndex = channels.indexOfFirst { it.id !in reusable }.takeIf { it >= 0 } ?: 0
            session.tune(channels[mainIndex])
        }
        // Paused in portrait just before: the grid starts with every tile playing.
        if (!main.playWhenReady.value) session.resumeLive()
        main.setMaxVideoSize(w, h)
        val players = channels.mapIndexed { i, ch ->
            if (i == mainIndex) null
            else (reusable.remove(ch.id) ?: LivePlayer(getApplication(), viewModelScope, tile = true, phone = true).apply { play(ch) })
                .apply { setMaxVideoSize(w, h) }
        }
        reusable.values.forEach { it.release() }
        // Keep the sound on the same channel if it is still in the grid.
        val focusId = old?.let { it.channels[it.focus].id }
        val focus = channels.indexOfFirst { it.id == focusId }.takeIf { it >= 0 } ?: mainIndex
        val multi = MultiState(channels, players, focus)
        applyMultiAudio(multi)
        _screen.update { it.copy(panel = Panel.None, multi = multi, controlsVisible = false) }
    }

    /** Tap a tile: it gets the sound. Tapping the tile that already has it shows the controls. */
    fun tapTile(index: Int) {
        if (index == _screen.value.multi?.focus) {
            toggleControls()
        } else {
            hideControls()
            focusTile(index)
        }
    }

    fun focusTile(index: Int) {
        val multi = _screen.value.multi ?: return
        if (index == multi.focus || index !in multi.channels.indices) return
        val updated = multi.copy(focus = index)
        applyMultiAudio(updated)
        _screen.update { it.copy(multi = updated) }
    }

    /**
     * Leave multi-view, full screen on the channel with the sound. Also used before PiP and
     * when the app goes to the background, which show a single channel.
     */
    fun leaveMulti() {
        val multi = _screen.value.multi ?: return
        val ch = multi.channels[multi.focus]
        multi.players.forEach { it?.release() }
        session.player.clearMaxVideoSize()
        session.player.setAudioEnabled(true)
        _screen.update { it.copy(multi = null, panel = Panel.None) }
        session.tune(ch)
    }

    /** Sound follows the focused tile; the others have their audio track switched off. */
    private fun applyMultiAudio(multi: MultiState) {
        multi.players.forEachIndexed { i, p ->
            (p ?: session.player).setAudioEnabled(i == multi.focus)
        }
    }

    // ---- Misc -------------------------------------------------------------------------------

    fun flash(message: String) {
        toastJob?.cancel()
        _screen.update { it.copy(toast = message) }
        toastJob = viewModelScope.launch {
            delay(2_500)
            _screen.update { it.copy(toast = null) }
        }
    }

    override fun onCleared() {
        leaveMulti()
    }

    private companion object {
        const val CONTROLS_MS = 4_000L
    }
}
