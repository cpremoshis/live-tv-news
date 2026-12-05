package com.livenews.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.livenews.tv.data.Channel
import com.livenews.tv.player.LivePlayer

// ---- Layout ---------------------------------------------------------------------------------

/** Tile size and top-left positions for a 2-up row or 2x2 grid on a [width] x [height] screen. */
data class MultiLayout(val tileWidth: Dp, val tileHeight: Dp, val positions: List<DpOffset>)

private val TileGap = 12.dp

fun multiLayout(count: Int, width: Dp, height: Dp): MultiLayout {
    val rows = if (count <= 2) 1 else 2
    val byWidth = (width - SafeH * 2 - TileGap) / 2
    val byHeight = ((height - SafeV * 2 - TileGap * (rows - 1)) / rows) * (16f / 9f)
    val tileW = minOf(byWidth, byHeight)
    val tileH = tileW * (9f / 16f)
    val gridW = tileW * 2 + TileGap
    val gridH = tileH * rows + TileGap * (rows - 1)
    val left = (width - gridW) / 2
    val top = (height - gridH) / 2
    val positions = (0 until count).map { i ->
        // With three feeds, the bottom one is centred under the top two.
        val x = if (count == 3 && i == 2) (width - tileW) / 2 else left + (tileW + TileGap) * (i % 2)
        DpOffset(x, top + (tileH + TileGap) * (i / 2))
    }
    return MultiLayout(tileW, tileH, positions)
}

fun Modifier.tileAt(layout: MultiLayout, index: Int): Modifier {
    val p = layout.positions[index]
    return this.offset(p.x, p.y).size(layout.tileWidth, layout.tileHeight)
}

// ---- Grid -----------------------------------------------------------------------------------

/** Video for an extra (non-main) multi-view tile. */
@Composable
fun TileVideo(player: LivePlayer, modifier: Modifier) {
    val status by player.status.collectAsStateWithLifecycle()
    VideoPane(player = player.player, status = status, compact = true, modifier = modifier)
}

/**
 * Border around the highlighted tile (the one with sound): white normally, thicker red while
 * the tile is being moved. Only that one tile draws anything.
 */
@Composable
fun BoxScope.MultiViewOverlay(multi: MultiViewState, layout: MultiLayout) {
    Box(
        Modifier
            .align(Alignment.TopStart)
            .tileAt(layout, multi.focus)
            .border(
                width = if (multi.moving) 5.dp else 3.dp,
                color = if (multi.moving) Palette.Live else Palette.Highlight,
                shape = RoundedCornerShape(4.dp),
            )
    )
}

// ---- Picker ---------------------------------------------------------------------------------

/** Right-hand panel for choosing 2–4 channels to watch together. OK ticks; RIGHT starts. */
@Composable
fun MultiPicker(
    state: UiState,
    onToggle: (Channel) -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val channels = state.channels
    val listState = rememberLazyListState()
    val rowFocus = remember(channels) { channels.map { FocusRequester() } }
    val count = state.multiPicks.size
    val canStart = count >= 2

    LaunchedEffect(Unit) {
        // Start on the highlighted tile's channel when opened from the grid.
        val startId = state.multi?.let { it.channels[it.focus].id } ?: state.current?.id
        val i = channels.indexOfFirst { it.id == startId }.coerceAtLeast(0)
        listState.scrollToItem((i - 2).coerceAtLeast(0))
        withFrameNanos { }
        runCatching { rowFocus[i].requestFocus() }
    }

    Box(
        modifier
            .fillMaxHeight()
            .width(400.dp)
            .background(Palette.Background)
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (it.key) {
                    Key.DirectionRight -> { onStart(); true }
                    Key.DirectionLeft -> { onClose(); true }
                    else -> false
                }
            }
    ) {
        Column(Modifier.padding(start = 40.dp, end = SafeH, top = SafeV, bottom = SafeV)) {
            Text("Multi-view", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Up to ${state.multiMax} channels  ·  ", color = Palette.TextDim, fontSize = 12.sp)
                KeyHint(setOf(DPad.Right), "to watch", prefix = "Press", color = Palette.TextDim)
            }
            Spacer(Modifier.height(12.dp))
            // Status bar (not focusable): RIGHT starts from anywhere in the list.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .background(if (canStart) Palette.Live else Palette.Block, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (canStart) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$count selected   ·   ", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        KeyHint(
                            setOf(DPad.Right),
                            "Watch",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            iconSize = 24.dp,
                            idle = Color(0xFF9E2421),
                            highlight = Color.White,
                        )
                    }
                } else {
                    Text("Pick at least 2 channels", color = Palette.TextDim, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(channels, key = { _, ch -> ch.id }) { index, ch ->
                    val order = state.multiPicks.indexOf(ch.id)
                    Surface(
                        onClick = { onToggle(ch) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .focusRequester(rowFocus[index]),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Palette.Background,
                            contentColor = Palette.Text,
                            focusedContainerColor = Palette.Highlight,
                            focusedContentColor = Palette.OnHighlight,
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    ) {
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PickBox(order)
                            Spacer(Modifier.width(12.dp))
                            ChannelLogo(
                                model = state.logos[ch.id],
                                name = ch.name,
                                modifier = Modifier.size(width = 52.dp, height = 30.dp),
                                padding = 3.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                ch.name,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Checkbox showing the tile number (1–4) once ticked. */
@Composable
private fun PickBox(order: Int) {
    val ticked = order >= 0
    Box(
        Modifier
            .size(22.dp)
            .background(if (ticked) Palette.Live else Color.Transparent, RoundedCornerShape(4.dp))
            .border(2.dp, if (ticked) Palette.Live else Palette.TextDim, RoundedCornerShape(4.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (ticked) Text("${order + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
