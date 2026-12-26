package com.livenews.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text

private val PreviewWidth = 336.dp
private val PreviewHeight = 189.dp // 16:9

@Composable
fun AppScreen(vm: TvViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val status by vm.livePlayer.status.collectAsStateWithLifecycle()
    val stillImage by vm.livePlayer.stillImage.collectAsStateWithLifecycle()

    // BACK: closes panels; in multi-view leaves the grid; full screen opened from multi-view
    // returns to the grid; otherwise opens the guide. In the guide it is not handled (exits).
    BackHandler(enabled = state.mode != Mode.Guide) {
        when (state.mode) {
            Mode.QuickList -> vm.closeQuickList()
            Mode.MultiPicker -> vm.closeMultiPicker()
            Mode.MultiView -> vm.multiBack()
            else -> if (state.returnToMulti != null) vm.returnToMultiView() else vm.openGuide()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        // The grid keeps playing behind the picker when the picker was opened from it.
        val multi = state.multi.takeIf { state.mode == Mode.MultiView || state.mode == Mode.MultiPicker }
        val layout = multi?.let { multiLayout(it.channels.size, maxWidth, maxHeight) }

        if (state.mode == Mode.Guide) {
            GuideScreen(
                state = state,
                videoSize = PreviewWidth to PreviewHeight,
                onFocusChannel = vm::previewInGuide,
                onSelect = vm::select,
                onToggleFavorite = vm::toggleFavorite,
            )
        }

        // The main player surface: full screen, the guide preview, or its multi-view tile.
        VideoPane(
            player = vm.livePlayer.player,
            status = status,
            stillImage = stillImage,
            compact = state.mode == Mode.Guide || multi != null,
            modifier = when {
                multi != null && layout != null -> Modifier
                    .align(Alignment.TopStart)
                    .tileAt(layout, multi.players.indexOf(null).coerceAtLeast(0))
                state.mode == Mode.Guide -> Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = SafeV, end = SafeH)
                    .size(PreviewWidth, PreviewHeight)
                else -> Modifier.fillMaxSize()
            },
        )

        // Extra multi-view tiles.
        if (multi != null && layout != null) {
            multi.players.forEachIndexed { i, player ->
                if (player != null) {
                    key(multi.channels[i].id) {
                        TileVideo(player, Modifier.align(Alignment.TopStart).tileAt(layout, i))
                    }
                }
            }
            MultiViewOverlay(multi, layout)
        }

        val current = state.current
        AnimatedVisibility(
            visible = state.mode == Mode.Watching && state.bannerVisible && current != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (current != null) {
                InfoBanner(
                    channel = current,
                    logo = state.logos[current.id],
                    location = state.location(current),
                    isFavorite = current.id in state.favorites,
                )
            }
        }

        AnimatedVisibility(
            visible = state.mode == Mode.QuickList,
            enter = slideInHorizontally { -it },
            exit = slideOutHorizontally { -it },
        ) {
            QuickList(
                state = state,
                onSelect = vm::select,
                onToggleFavorite = vm::toggleFavorite,
                onClose = vm::closeQuickList,
            )
        }

        AnimatedVisibility(
            visible = state.mode == Mode.MultiPicker,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            MultiPicker(
                state = state,
                onToggle = vm::toggleMultiPick,
                onStart = vm::startMultiViewFromPicks,
                onClose = vm::closeMultiPicker,
            )
        }

        state.toast?.let {
            Text(
                it,
                color = Palette.Text,
                fontSize = 15.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = SafeV)
                    .background(Palette.Panel, RoundedCornerShape(6.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        if (state.loading) {
            Spinner(Modifier.align(Alignment.Center))
        }
        state.error?.let {
            Text(it, color = Palette.Text, fontSize = 20.sp, modifier = Modifier.align(Alignment.Center))
        }
    }
}
