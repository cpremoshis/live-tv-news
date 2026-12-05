package com.livenews.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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

/** Compact channel list that slides in from the left while watching (LEFT key). */
@Composable
fun QuickList(
    state: UiState,
    onSelect: (com.livenews.tv.data.Channel) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val channels = state.channels
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val requesters = remember(channels) { channels.map { FocusRequester() } }
    val currentIndex = channels.indexOfFirst { it.id == state.current?.id }.coerceAtLeast(0)

    // Region headers before each block, in lineup order (Favorites is a guide-only section).
    val items = remember(state.sections, channels) {
        val indexOf = channels.withIndex().associate { (i, ch) -> ch.id to i }
        buildList {
            state.sections.filter { it.id != TvViewModel.FAVORITES_ID }.forEach { section ->
                add(QuickItem.Header(section.id, section.title))
                section.channels.forEach { ch -> indexOf[ch.id]?.let { add(QuickItem.Row(ch, it)) } }
            }
        }
    }

    LaunchedEffect(channels) {
        if (channels.isEmpty()) return@LaunchedEffect
        val row = items.indexOfFirst { it is QuickItem.Row && it.index == currentIndex }.coerceAtLeast(0)
        listState.scrollToItem((row - 3).coerceAtLeast(0))
        withFrameNanos { }
        runCatching { requesters[currentIndex].requestFocus() }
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
            Spacer(Modifier.height(12.dp))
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
                    // Focus only scrolls the row itself into view; when moving up onto the first
                    // row of a block, also reveal its header.
                    val headerAbove = position > 0 && items[position - 1] is QuickItem.Header
                    Surface(
                        onClick = { onSelect(ch) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .focusRequester(requesters[item.index])
                            .onFocusChanged { f ->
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
                            ChannelLogo(
                                model = state.logos[ch.id],
                                name = ch.name,
                                modifier = Modifier.size(width = 56.dp, height = 32.dp),
                                padding = 4.dp,
                            )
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

    data class Row(val channel: com.livenews.tv.data.Channel, val index: Int) : QuickItem {
        override val key get() = "r:${channel.id}"
    }
}
