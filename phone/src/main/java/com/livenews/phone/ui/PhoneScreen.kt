package com.livenews.phone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livenews.core.data.Channel
import com.livenews.phone.SessionState

/** What the screen asks of the activity: rotation and picture-in-picture. */
interface ScreenActions {
    fun enterFullscreen()
    fun exitFullscreen()
    fun enterPip()
}

/**
 * Portrait: video on top, the channel guide below. Landscape: full-screen video with
 * tap-to-show controls, or the multi-view grid. In a PiP window, just the video.
 */
@Composable
fun PhoneScreen(vm: PhoneViewModel, landscape: Boolean, inPip: Boolean, actions: ScreenActions) {
    val state by vm.session.state.collectAsStateWithLifecycle()
    val screen by vm.screen.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(if (landscape || inPip) Color.Black else Palette.Background)) {
        when {
            inPip -> VideoPane(
                player = vm.session.player,
                channel = state.current,
                videoOff = state.videoOff,
                compact = true,
                onResume = vm.session::resumeLive,
                modifier = Modifier.fillMaxSize(),
            )
            state.current == null && state.error != null -> ErrorMessage(state.error!!, onRetry = vm.session::load)
            state.current == null -> Spinner(Modifier.align(Alignment.Center))
            landscape && screen.multi != null -> MultiViewScreen(vm, state, screen)
            landscape -> FullScreen(vm, state, screen, actions)
            else -> PortraitScreen(vm, state, actions)
        }

        if (!inPip) {
            screen.toast?.let { Toast(it, landscape) }
        }
    }

    if (landscape && !inPip) {
        BackHandler {
            when {
                screen.panel != Panel.None -> vm.closePanel()
                screen.multi != null -> vm.leaveMulti()
                else -> actions.exitFullscreen()
            }
        }
    }
}

// ---- Portrait -------------------------------------------------------------------------------

@Composable
private fun PortraitScreen(vm: PhoneViewModel, state: SessionState, actions: ScreenActions) {
    val current = state.current ?: return
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
        VideoPane(
            player = vm.session.player,
            channel = current,
            videoOff = state.videoOff,
            compact = false,
            onResume = vm.session::resumeLive,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        )
        Row(
            Modifier.fillMaxWidth().background(Palette.Panel).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NowPlaying(current, state, Modifier.weight(1f))
            val favorite = current.id in state.favorites
            IconAction(
                if (favorite) AppIcons.Star else AppIcons.StarOutline,
                if (favorite) "Remove from Favorites" else "Add to Favorites",
                onClick = { vm.toggleFavorite(current) },
                tint = if (favorite) Palette.Star else Palette.Text,
            )
            VideoToggle(state.videoOff, enabled = !current.audioOnly, onClick = vm::toggleVideo)
            IconAction(AppIcons.MultiView, "Multi-view", onClick = {
                if (vm.canOpenMulti()) {
                    actions.enterFullscreen()
                    vm.openMultiPicker()
                }
            })
            IconAction(AppIcons.Fullscreen, "Full screen", onClick = actions::enterFullscreen)
        }
        ChannelGuide(
            state = state,
            onSelect = vm::select,
            onLongPress = vm::toggleFavorite,
            modifier = Modifier.weight(1f),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        )
    }
}

/** Number, name and LIVE, with the country and language underneath. */
@Composable
private fun NowPlaying(channel: Channel, state: SessionState, modifier: Modifier = Modifier, large: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${channel.number}", color = Palette.TextDim, fontSize = if (large) 18.sp else 15.sp, fontWeight = FontWeight.Medium)
            Text(
                channel.name,
                color = Palette.Text,
                fontSize = if (large) 20.sp else 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            LiveBadge()
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BroadcastIcon(Palette.TextDim, size = 12.dp)
            Spacer(Modifier.width(5.dp))
            Text(state.location(channel), color = Palette.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Video on/off. Radio channels have no video, so it is greyed out there. */
@Composable
private fun VideoToggle(videoOff: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconAction(
        if (videoOff) AppIcons.VideoOff else AppIcons.VideoOn,
        if (videoOff) "Turn video on" else "Turn video off (audio only)",
        onClick = onClick,
        tint = if (videoOff) Palette.Live else Palette.Text,
        enabled = enabled,
    )
}

// ---- Full screen ----------------------------------------------------------------------------

@Composable
private fun FullScreen(vm: PhoneViewModel, state: SessionState, screen: ScreenState, actions: ScreenActions) {
    val current = state.current ?: return
    Box(Modifier.fillMaxSize()) {
        VideoPane(
            player = vm.session.player,
            channel = current,
            videoOff = state.videoOff,
            compact = false,
            onResume = vm.session::resumeLive,
            modifier = Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = vm::toggleControls),
        )

        // Controls appear and disappear at once: no fades over the video.
        if (screen.controlsVisible) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Palette.Background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelLogo(current.logo, current.name, Modifier.size(width = 72.dp, height = 42.dp))
                Spacer(Modifier.width(12.dp))
                NowPlaying(current, state, Modifier.weight(1f), large = true)
                IconAction(AppIcons.Previous, "Previous channel", onClick = { vm.step(-1) })
                IconAction(AppIcons.Next, "Next channel", onClick = { vm.step(+1) })
                IconAction(AppIcons.ChannelList, "Channel list", onClick = vm::openChannels)
                VideoToggle(state.videoOff, enabled = !current.audioOnly, onClick = vm::toggleVideo)
                IconAction(AppIcons.MultiView, "Multi-view", onClick = vm::openMultiPicker)
                IconAction(
                    AppIcons.Pip,
                    "Picture-in-picture",
                    onClick = actions::enterPip,
                    enabled = !state.videoOff && !current.audioOnly,
                )
                IconAction(AppIcons.FullscreenExit, "Exit full screen", onClick = actions::exitFullscreen)
            }
        }

        Panels(vm, state, screen)
    }
}

/** The channel list (from the left) and multi-view picker (from the right) over the video. */
@Composable
private fun BoxScope.Panels(vm: PhoneViewModel, state: SessionState, screen: ScreenState) {
    if (screen.panel != Panel.None) {
        // Tap outside a panel to close it. Nothing is drawn, so the video stays undimmed.
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = vm::closePanel))
    }
    AnimatedVisibility(
        visible = screen.panel == Panel.Channels,
        enter = slideInHorizontally { -it },
        exit = slideOutHorizontally { -it },
        modifier = Modifier.align(Alignment.CenterStart),
    ) {
        SidePanel(title = "Channels", onClose = vm::closePanel, start = true) {
            ChannelGuide(state = state, onSelect = vm::select, onLongPress = vm::toggleFavorite)
        }
    }
    AnimatedVisibility(
        visible = screen.panel == Panel.MultiPicker,
        enter = slideInHorizontally { it },
        exit = slideOutHorizontally { it },
        modifier = Modifier.align(Alignment.CenterEnd),
    ) {
        SidePanel(
            title = "Multi-view",
            subtitle = "Pick 2–${state.multiMax} channels",
            onClose = vm::closePanel,
            start = false,
            action = {
                Text(
                    "Start",
                    color = Palette.OnHighlight,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .background(Palette.Highlight, RoundedCornerShape(50))
                        .clickable(onClick = vm::startMultiFromPicks)
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                )
            },
        ) {
            ChannelGuide(
                state = state,
                onSelect = vm::toggleMultiPick,
                onLongPress = null,
                picks = screen.multiPicks,
            )
        }
    }
}

@Composable
private fun SidePanel(
    title: String,
    onClose: () -> Unit,
    start: Boolean,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val sides = if (start) WindowInsetsSides.Start else WindowInsetsSides.End
    Column(
        Modifier
            .width(400.dp)
            .fillMaxHeight()
            .background(Palette.Background)
            .clickable(interactionSource = null, indication = null) {} // don't close when tapping the panel
            .windowInsetsPadding(WindowInsets.safeDrawing.only(sides + WindowInsetsSides.Vertical)),
    ) {
        Row(
            Modifier.fillMaxWidth().background(Palette.Panel).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) Text(subtitle, color = Palette.TextDim, fontSize = 13.sp)
            }
            action?.invoke()
            IconAction(AppIcons.Close, "Close", onClick = onClose)
        }
        content()
    }
}

// ---- Multi-view -----------------------------------------------------------------------------

/**
 * Tile size and top-left positions for a 2-up row or 2x2 grid, as on the TV: tiles touch, as
 * large as 16:9 allows, centred; with three, the bottom one is centred under the top two.
 */
private data class MultiLayout(val tileWidth: Dp, val tileHeight: Dp, val positions: List<DpOffset>)

private fun multiLayout(count: Int, width: Dp, height: Dp): MultiLayout {
    val rows = if (count <= 2) 1 else 2
    val tileW = minOf(width / 2, (height / rows) * (16f / 9f))
    val tileH = tileW * (9f / 16f)
    val left = (width - tileW * 2) / 2
    val top = (height - tileH * rows) / 2
    val positions = (0 until count).map { i ->
        val x = if (count == 3 && i == 2) (width - tileW) / 2 else left + tileW * (i % 2)
        DpOffset(x, top + tileH * (i / 2))
    }
    return MultiLayout(tileW, tileH, positions)
}

private fun Modifier.tileAt(layout: MultiLayout, index: Int): Modifier {
    val p = layout.positions[index]
    return this.offset(p.x, p.y).size(layout.tileWidth, layout.tileHeight)
}

/** Tap a tile for its sound (and the controls); double-tap to watch it full screen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MultiViewScreen(vm: PhoneViewModel, state: SessionState, screen: ScreenState) {
    val multi = screen.multi ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = multiLayout(multi.channels.size, maxWidth, maxHeight)
        multi.channels.forEachIndexed { i, ch ->
            val player = multi.players[i] ?: vm.session.player
            key(ch.id) {
                VideoPane(
                    player = player,
                    channel = ch,
                    videoOff = false,
                    compact = true,
                    onResume = { if (multi.players[i] == null) vm.session.resumeLive() else player.play(ch, force = true) },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .tileAt(layout, i)
                        .combinedClickable(
                            interactionSource = null,
                            indication = null,
                            onClick = { vm.focusTile(i); vm.showControls() },
                            onDoubleClick = { vm.focusTile(i); vm.leaveMulti() },
                        ),
                )
            }
        }
        // The tile with the sound.
        Box(Modifier.align(Alignment.TopStart).tileAt(layout, multi.focus).border(3.dp, Palette.Highlight))

        if (screen.controlsVisible) {
            val focused = multi.channels[multi.focus]
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Palette.Background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NowPlaying(focused, state, Modifier.weight(1f))
                IconAction(AppIcons.MultiView, "Change channels", onClick = vm::openMultiPicker)
                IconAction(AppIcons.Fullscreen, "Watch full screen", onClick = vm::leaveMulti)
            }
        }

        Panels(vm, state, screen)
    }
}

// ---- Misc -----------------------------------------------------------------------------------

@Composable
private fun BoxScope.Toast(message: String, landscape: Boolean) {
    Text(
        message,
        color = Palette.Text,
        fontSize = 14.sp,
        modifier = Modifier
            .align(if (landscape) Alignment.TopCenter else Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp)
            .background(Palette.Block, RoundedCornerShape(8.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun BoxScope.ErrorMessage(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.align(Alignment.Center).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(message, color = Palette.Text, fontSize = 16.sp)
        Text(
            "Try again",
            color = Palette.OnHighlight,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .background(Palette.Highlight, RoundedCornerShape(50))
                .clickable(onClick = onRetry)
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}
