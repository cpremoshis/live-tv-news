package com.livenews.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.launch

/**
 * Compact channel list that slides in from the left while watching (LEFT key): Favorites first
 * (when there are any), then each region. Holding OK adds or removes a favorite.
 */
@Composable
fun QuickList(
    state: UiState,
    onSelect: (com.livenews.core.data.Channel) -> Unit,
    onToggleFavorite: (com.livenews.core.data.Channel) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // One requester per row key, kept across favorites changes so focus isn't disturbed.
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var focusedId by remember { mutableStateOf<String?>(null) }

    // A header before each block, in guide order (Favorites first, then the regions).
    val items = remember(state.sections) {
        buildList {
            state.sections.forEach { section ->
                add(QuickItem.Header(section.id, section.title))
                section.channels.forEach { ch -> add(QuickItem.Row(ch, section.id)) }
            }
        }
    }

    suspend fun focusItem(index: Int, scrollOffset: Int) {
        if (index !in items.indices) return
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.scrollToItem((index - scrollOffset).coerceAtLeast(0))
        }
        withFrameNanos { }
        runCatching { requesters[items[index].key]?.requestFocus() }
    }

    // On opening: focus the playing channel in its region (not its Favorites copy). After a
    // favorites change the focused row normally keeps focus; when a row leaves Favorites, focus
    // passes to the row that takes its place. If focus was lost anyway, recover to the same
    // channel in its region.
    LaunchedEffect(items) {
        if (items.isEmpty()) return@LaunchedEffect
        val key = focusedKey
        if (key != null && items.any { it.key == key }) return@LaunchedEffect
        val id = focusedId ?: state.current?.id
        val target = items.indexOfFirst {
            it is QuickItem.Row && it.channel.id == id && it.sectionId != TvViewModel.FAVORITES_ID
        }.takeIf { it >= 0 } ?: items.indexOfFirst { it is QuickItem.Row }
        focusItem(target, scrollOffset = 3)
    }

    Box(
        modifier
            .fillMaxHeight()
            .width(380.dp)
            .background(Palette.Background)
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                    onClose(); true
                } else false
            }
    ) {
        Column(Modifier.padding(start = SafeH, top = SafeV, bottom = SafeV, end = 40.dp)) {
            Text("Channels", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            KeyHint(
                setOf(DPad.Center),
                if (focusedId in state.favorites) "Remove favorite" else "Add favorite",
                prefix = "Hold",
                color = Palette.TextDim,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(items, key = { _, item -> item.key }) { position, item ->
                    if (item is QuickItem.Header) {
                        Text(
                            item.title.uppercase(),
                            color = Palette.TextDim,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                            modifier = Modifier.padding(start = 10.dp, top = if (position == 0) 0.dp else 10.dp, bottom = 2.dp),
                        )
                        return@itemsIndexed
                    }
                    val ch = (item as QuickItem.Row).channel
                    val isCurrent = ch.id == state.current?.id
                    val isFavorite = ch.id in state.favorites
                    // Focus only scrolls the row itself into view; when moving up onto the first
                    // row of a block, also reveal its header.
                    val headerAbove = position > 0 && items[position - 1] is QuickItem.Header
                    Surface(
                        onClick = { onSelect(ch) },
                        onLongClick = { onToggleFavorite(ch) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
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
                            Modifier.fillMaxHeight().padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${ch.number}", fontSize = 14.sp, modifier = Modifier.width(40.dp))
                            // Logo tile with the favorite star in its corner, as in the guide.
                            Box(Modifier.size(width = 56.dp, height = 32.dp)) {
                                ChannelLogo(
                                    model = state.logos[ch.id],
                                    name = ch.name,
                                    modifier = Modifier.fillMaxSize(),
                                    padding = 4.dp,
                                )
                                if (isFavorite) {
                                    Text(
                                        "★",
                                        color = Color(0xFFE0A800),
                                        fontSize = 10.sp,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 3.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                ch.name,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isCurrent) LiveBadge()
                        }
                    }
                }
            }
        }
    }
}

private sealed interface QuickItem {
    val key: String

    data class Header(val id: String, val title: String) : QuickItem {
        override val key get() = "h:$id"
    }

    data class Row(val channel: com.livenews.core.data.Channel, val sectionId: String) : QuickItem {
        override val key get() = "r:$sectionId:${channel.id}"
    }
}
