package com.livenews.phone

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Hosts the media session for the main player: the media notification and lock-screen controls,
 * the PiP window's controls, and headset buttons. It keeps the app's audio playing in the
 * background. The player belongs to [LiveSession], not to this service.
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val live = liveSession
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, ChannelPlayer(live))
            .setSessionActivity(openApp)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiping the app away from Recents ends playback. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        liveSession.stopPlayback()
        stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}

/**
 * The main player as the media controls see it: next / previous change channel, and play after
 * a pause rejoins the live broadcast instead of resuming minutes behind.
 */
@OptIn(UnstableApi::class)
private class ChannelPlayer(private val live: LiveSession) : ForwardingPlayer(live.player.player) {

    private val channelCommands = Player.Commands.Builder()
        .addAll(
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        )
        .build()

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
            .addAll(channelCommands)
            .build()

    override fun isCommandAvailable(command: Int): Boolean =
        channelCommands.contains(command) || super.isCommandAvailable(command)

    override fun seekToNext() = live.step(+1)
    override fun seekToNextMediaItem() = live.step(+1)
    override fun seekToPrevious() = live.step(-1)
    override fun seekToPreviousMediaItem() = live.step(-1)

    override fun play() = live.resumeLive()

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) live.resumeLive() else super.setPlayWhenReady(false)
    }

    override fun stop() = live.stopPlayback()
}
