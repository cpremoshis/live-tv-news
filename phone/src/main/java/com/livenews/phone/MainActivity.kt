package com.livenews.phone

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.livenews.core.player.PlaybackStatus
import com.livenews.phone.ui.LiveNewsTheme
import com.livenews.phone.ui.PhoneScreen
import com.livenews.phone.ui.PhoneViewModel
import com.livenews.phone.ui.ScreenActions

/**
 * Leaving the app with video on the screen shrinks it to a PiP window; otherwise (video off,
 * radio, screen off) the audio carries on with a media notification. Closing the PiP window or
 * swiping the app away stops playback.
 */
class MainActivity : ComponentActivity(), ScreenActions {

    private val vm: PhoneViewModel by viewModels()
    private lateinit var rotation: RotationController
    private var controller: ListenableFuture<MediaController>? = null

    private var inPip by mutableStateOf(false)
    /** Whether a PiP window can open now (video is showing). */
    private var canPip = false
    /** Whether going home opens the PiP window by itself: not while paused. */
    private var autoPip = false
    /** The PiP window went away without the app coming back: the user closed it. */
    private var pipClosedPending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        rotation = RotationController(this)
        inPip = isInPictureInPictureMode
        if (savedInstanceState == null) openShortcut(intent)
        // Connecting a controller starts the media service while the app is in the foreground,
        // so it can keep playing (with its notification) once the app goes to the background.
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .buildAsync()

        setContent {
            LiveNewsTheme {
                val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                val state by vm.session.state.collectAsStateWithLifecycle()
                val screen by vm.screen.collectAsStateWithLifecycle()
                val status by vm.session.player.status.collectAsStateWithLifecycle()
                val playWhenReady by vm.session.player.playWhenReady.collectAsStateWithLifecycle()
                val videoShowing = !state.videoOff && state.current?.audioOnly == false && status != PlaybackStatus.Idle

                // Full screen hides the status and navigation bars; a swipe from the edge shows them.
                LaunchedEffect(landscape, inPip) {
                    val bars = WindowCompat.getInsetsController(window, window.decorView)
                    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (landscape || inPip) bars.hide(WindowInsetsCompat.Type.systemBars())
                    else bars.show(WindowInsetsCompat.Type.systemBars())
                }
                // Multi-view only exists sideways.
                LaunchedEffect(screen.multi != null) { rotation.setMultiViewLock(screen.multi != null) }
                LaunchedEffect(videoShowing, playWhenReady) { updatePip(videoShowing, playWhenReady) }
                // The screen may sleep while only audio plays, or while paused. Other multi-view
                // tiles keep playing when the main player is paused.
                val keepOn = videoShowing && (playWhenReady || screen.multi != null)
                val view = LocalView.current
                SideEffect { view.keepScreenOn = keepOn }

                PhoneScreen(vm, landscape, inPip, this@MainActivity)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openShortcut(intent)
    }

    /** A channel shortcut names the channel to open. Reopening from Recents doesn't repeat it. */
    private fun openShortcut(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val id = intent.getStringExtra(ChannelShortcuts.EXTRA_CHANNEL_ID) ?: return
        intent.removeExtra(ChannelShortcuts.EXTRA_CHANNEL_ID)
        vm.openFromShortcut(id)
    }

    // ---- ScreenActions ----------------------------------------------------------------------

    override fun enterFullscreen() = rotation.enterFullscreen()

    override fun exitFullscreen() = rotation.exitFullscreen()

    override fun enterPip() {
        if (!canPip) return
        prepareForPip()
        enterPictureInPictureMode(pipParams())
    }

    // ---- Picture-in-picture -----------------------------------------------------------------

    private fun pipParams(): PictureInPictureParams =
        PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .apply {
                if (Build.VERSION.SDK_INT >= 31) {
                    setAutoEnterEnabled(autoPip)
                    setSeamlessResizeEnabled(false)
                }
            }
            .build()

    private fun updatePip(videoShowing: Boolean, playing: Boolean) {
        canPip = videoShowing
        autoPip = videoShowing && playing
        // Android 12+ opens PiP by itself on the way home, with a smoother animation.
        if (Build.VERSION.SDK_INT >= 31) setPictureInPictureParams(pipParams())
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && autoPip) enterPip()
    }

    /** PiP shows a single channel with no controls. */
    private fun prepareForPip() {
        vm.leaveMulti()
        vm.closePanel()
        vm.hideControls()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        when {
            isInPictureInPictureMode -> prepareForPip()
            // Closing the window stops the activity; expanding it brings the app back. Depending
            // on the Android version, the stop comes before or after this call.
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> liveSession.stopPlayback()
            else -> pipClosedPending = true
        }
    }

    // ---- Lifecycle --------------------------------------------------------------------------

    override fun onStart() {
        super.onStart()
        liveSession.onForeground()
    }

    override fun onResume() {
        super.onResume()
        pipClosedPending = false
    }

    override fun onStop() {
        super.onStop()
        if (pipClosedPending) {
            pipClosedPending = false
            liveSession.stopPlayback()
            return
        }
        // Not on screen any more: one channel, sound only, until the app comes back.
        vm.leaveMulti()
        liveSession.onBackground()
    }

    override fun onDestroy() {
        rotation.release()
        controller?.let(MediaController::releaseFuture)
        super.onDestroy()
    }
}
