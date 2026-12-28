package com.livenews.phone.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Size
import com.livenews.core.data.Channel
import com.livenews.core.player.LivePlayer
import com.livenews.core.player.PlaybackStatus
import kotlinx.coroutines.delay

private const val PAUSE_ICON_MS = 700L

/**
 * The live video, letterboxed to its aspect ratio, with loading / retry status on top.
 * An audio-only channel shows its artwork; with video switched off, the channel's logo.
 * A paused stream shows a play button. With [onPause] set, a tap anywhere pauses or resumes;
 * streams are also paused from the notification, or by another app taking the audio.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPane(
    player: LivePlayer,
    channel: Channel?,
    videoOff: Boolean,
    compact: Boolean,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
    onPause: (() -> Unit)? = null,
) {
    val status by player.status.collectAsStateWithLifecycle()
    val stillImage by player.stillImage.collectAsStateWithLifecycle()
    val presentation = rememberPresentationState(player.player)
    val playWhenReady by player.playWhenReady.collectAsStateWithLifecycle()
    // Just paused by a tap: the pause icon shows briefly before the play button takes its place.
    var justPaused by remember(player) { mutableStateOf(false) }
    LaunchedEffect(justPaused, playWhenReady) {
        if (playWhenReady) {
            justPaused = false
        } else if (justPaused) {
            delay(PAUSE_ICON_MS)
            justPaused = false
        }
    }
    val tapToPause = if (onPause == null) Modifier else Modifier.clickable(
        interactionSource = null,
        indication = null,
        onClickLabel = if (playWhenReady) "Pause" else "Play",
    ) {
        if (playWhenReady && status != PlaybackStatus.Idle) {
            onPause()
            justPaused = true
        } else {
            onResume()
        }
    }

    Box(modifier.then(tapToPause).clipToBounds().background(Color.Black), contentAlignment = Alignment.Center) {
        PlayerSurface(
            player = player.player,
            surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            modifier = Modifier.resizeWithContentScale(ContentScale.Fit, presentation.videoSizeDp),
        )
        if (presentation.coverSurface) {
            Box(Modifier.fillMaxSize().background(Color.Black))
        }
        val still = stillImage
        when {
            still != null -> {
                // Decoded at full size, so it stays sharp when the pane grows to full screen.
                val context = LocalPlatformContext.current
                AsyncImage(
                    model = remember(still) { ImageRequest.Builder(context).data(still).size(Size.ORIGINAL).build() },
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            videoOff && channel != null -> VideoOffCard(channel, compact)
        }
        when {
            status != PlaybackStatus.Idle && !playWhenReady -> Box(
                Modifier
                    .size(if (compact) 44.dp else 64.dp)
                    .background(Palette.Background, CircleShape)
                    .clickable(onClick = onResume),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (justPaused) AppIcons.Pause else AppIcons.Play,
                    if (justPaused) "Paused" else "Play",
                    tint = Palette.Text,
                    modifier = Modifier.size(if (compact) 26.dp else 36.dp),
                )
            }
            status is PlaybackStatus.Retrying -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.background(Color.Black).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text("Stream unavailable", color = Palette.Text, fontSize = if (compact) 13.sp else 18.sp)
                Text(
                    "Retrying in ${(status as PlaybackStatus.Retrying).secondsLeft}s",
                    color = Palette.TextDim,
                    fontSize = if (compact) 11.sp else 14.sp,
                )
            }
            status == PlaybackStatus.Loading ->
                if (compact) Text("Loading…", color = Palette.TextDim, fontSize = 13.sp)
                else Spinner(size = 44.dp)
        }
    }
}

/** Stand-in for the picture while video is off: the channel's logo and a "Video off" line. */
@Composable
private fun VideoOffCard(channel: Channel, compact: Boolean) {
    Box(Modifier.fillMaxSize().background(Palette.Panel), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ChannelLogo(
                model = channel.logo,
                name = channel.name,
                modifier = Modifier.widthIn(max = if (compact) 120.dp else 200.dp).fillMaxWidth().aspectRatio(16f / 9f),
                padding = 10.dp,
            )
            if (!compact) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(AppIcons.VideoOff, null, tint = Palette.TextDim, modifier = Modifier.size(18.dp))
                    Text("Video off", color = Palette.TextDim, fontSize = 14.sp)
                }
            }
        }
    }
}
