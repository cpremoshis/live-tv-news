package com.livenews.tv.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState
import androidx.tv.material3.Text
import com.livenews.tv.player.PlaybackStatus

/** The live video, letterboxed to its aspect ratio, with loading / retry status on top. */
@OptIn(UnstableApi::class)
@Composable
fun VideoPane(
    player: Player,
    status: PlaybackStatus,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val presentation = rememberPresentationState(player)
    // clipToBounds: on Android 11 and older, a SurfaceView makes its see-through hole by
    // clearing everything inside its clip, and Compose doesn't clip embedded views. Without
    // this, the guide preview erased the whole guide on the Shield (Android 11).
    Box(modifier.clipToBounds().background(Color.Black), contentAlignment = Alignment.Center) {
        PlayerSurface(
            player = player,
            surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            modifier = Modifier.resizeWithContentScale(ContentScale.Fit, presentation.videoSizeDp),
        )
        if (presentation.coverSurface) {
            Box(Modifier.fillMaxSize().background(Color.Black))
        }
        when (status) {
            // Compact panes (guide preview, multi-view tiles) get a static label: no per-frame
            // work while streams load, when the CPU is busiest. Full screen keeps the spinner.
            PlaybackStatus.Loading ->
                if (compact) Text("Loading…", color = Palette.TextDim, fontSize = 13.sp)
                else Spinner(size = 48.dp)
            is PlaybackStatus.Retrying -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.background(Color.Black).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text("Stream unavailable", color = Palette.Text, fontSize = if (compact) 13.sp else 20.sp)
                Text(
                    "Retrying in ${status.secondsLeft}s",
                    color = Palette.TextDim,
                    fontSize = if (compact) 11.sp else 14.sp,
                )
            }
            PlaybackStatus.Idle, PlaybackStatus.Playing -> Unit
        }
    }
}
