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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import com.livenews.core.data.Channel
import com.livenews.core.player.LivePlayer
import kotlinx.coroutines.launch

// ---- Layout ---------------------------------------------------------------------------------

/**
 * Tile size and top-left positions for a 2-up row or 2x2 grid on a [width] x [height] screen.
 * Tiles touch, with no gaps or safe-area margins: 4-up fills a 16:9 screen exactly; 2-up and
 * 3-up are as large as 16:9 allows, centred.
 */
data class MultiLayout(val tileWidth: Dp, val tileHeight: Dp, val positions: List<DpOffset>)

fun multiLayout(count: Int, width: Dp, height: Dp): MultiLayout {
    val rows = if (count <= 2) 1 else 2
    val tileW = minOf(width / 2, (height / rows) * (16f / 9f))
    val tileH = tileW * (9f / 16f)
    val left = (width - tileW * 2) / 2
    val top = (height - tileH * rows) / 2
    val positions = (0 until count).map { i ->
        // With three feeds, the bottom one is centred under the top two.
        val x = if (count == 3 && i == 2) (width - tileW) / 2 else left + tileW * (i % 2)
        DpOffset(x, top + tileH * (i / 2))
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
    val stillImage by player.stillImage.collectAsStateWithLifecycle()
    VideoPane(player = player.player, status = status, stillImage = stillImage, compact = true, modifier = modifier)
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
    val scope = rememberCoroutineScope()
    val count = state.multiPicks.size
    val canStart = count >= 2
    // One requester per row key, kept as rows come and go so focus isn't disturbed.
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var focusedId by remember { mutableStateOf<String?>(null) }

    // The ticked channels first (in tile order), so they're easy to review and untick; then
    // every channel under its region header, as in the channel list.
    val items = remember(channels, state.sections, state.multiPicks) {
        val byId = channels.associateBy { it.id }
        val picked = state.multiPicks.mapNotNull { byId[it] }
        buildList {
            if (picked.isNotEmpty()) {
                add(PickItem.Header("selected", "Selected"))
                picked.forEach { add(PickItem.Row(it, inSelected = true)) }
            }
            state.sections.filter { it.id != TvViewModel.FAVORITES_ID }.forEach { section ->
                add(PickItem.Header(section.id, section.title))
                section.channels.forEach { add(PickItem.Row(it, inSelected = false)) }
            }
        }
    }

    // On opening: the very top of the list. Afterwards the focused row keeps focus; when a row
    // leaves the Selected group, focus passes to the row that takes its place. If focus was
    // lost anyway, recover to the same channel in the full list.
    LaunchedEffect(items) {
        val key = focusedKey
        if (key != null && items.any { it.key == key }) return@LaunchedEffect
        val target = if (key == null) {
            listState.scrollToItem(0)
            items.indexOfFirst { it is PickItem.Row }
        } else {
            items.indexOfFirst { it is PickItem.Row && !it.inSelected && it.channel.id == focusedId }
        }
        if (target < 0) return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
            listState.scrollToItem((target - 2).coerceAtLeast(0))
        }
        withFrameNanos { }
        runCatching { requesters[items[target].key]?.requestFocus() }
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
                itemsIndexed(items, key = { _, item -> item.key }) { position, item ->
                    if (item is PickItem.Header) {
                        Text(
                            item.title.uppercase(),
                            color = Palette.TextDim,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                            modifier = Modifier.padding(
                                start = 10.dp,
                                top = if (position == 0) 0.dp else 10.dp,
                                bottom = 2.dp,
                            ),
                        )
                        return@itemsIndexed
                    }
                    val ch = (item as PickItem.Row).channel
                    val order = state.multiPicks.indexOf(ch.id)
                    // Moving up onto the first row of a group also reveals the group's header.
                    val headerAbove = position > 0 && items[position - 1] is PickItem.Header
                    Surface(
                        onClick = { onToggle(ch) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .focusRequester(requesters.getOrPut(item.key) { FocusRequester() })
                            .onFocusChanged { f ->
                                if (f.isFocused) {
                                    focusedKey = item.key
                                    focusedId = ch.id
                                }
                                if (f.isFocused && headerAbove &&
                                    listState.layoutInfo.visibleItemsInfo.none { it.index == position - 1 && it.offset >= 0 }
                                ) {
                                    scope.launch { listState.animateScrollToItem(position - 1) }
                                }
                            },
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

private sealed interface PickItem {
    val key: String

    data class Header(val id: String, val title: String) : PickItem {
        override val key get() = "h:$id"
    }

    data class Row(val channel: Channel, val inSelected: Boolean) : PickItem {
        override val key get() = (if (inSelected) "s:" else "a:") + channel.id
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
