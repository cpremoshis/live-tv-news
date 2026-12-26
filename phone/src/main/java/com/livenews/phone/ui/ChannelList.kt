package com.livenews.phone.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livenews.core.data.Channel
import com.livenews.core.data.GuideSection
import com.livenews.phone.SessionState
import kotlinx.coroutines.launch

private sealed interface GuideItem {
    val key: String

    data class Header(val section: GuideSection) : GuideItem {
        override val key get() = "h:${section.id}"
    }

    data class Row(val section: GuideSection, val channel: Channel) : GuideItem {
        override val key get() = "c:${section.id}:${channel.id}"
    }
}

/**
 * The channel guide: section tabs (Favorites, regions, Business) above a scrolling list with a
 * header per section. Tapping a tab scrolls to its section; the highlighted tab follows the list.
 *
 * Tap a row for [onSelect]. Long-press toggles a favorite, unless [picks] is given (the
 * multi-view picker), where rows show their tile number instead.
 */
@Composable
fun ChannelGuide(
    state: SessionState,
    onSelect: (Channel) -> Unit,
    onLongPress: ((Channel) -> Unit)?,
    modifier: Modifier = Modifier,
    picks: List<String>? = null,
    contentPadding: PaddingValues = PaddingValues(),
    scrollToCurrent: Boolean = true,
) {
    val items = remember(state.sections) {
        state.sections.flatMap { s -> listOf(GuideItem.Header(s)) + s.channels.map { GuideItem.Row(s, it) } }
    }
    val headerIndex = remember(items) {
        items.withIndex().filter { it.value is GuideItem.Header }
            .associate { (it.value as GuideItem.Header).section.id to it.index }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Open on the playing channel (in its region, not in Favorites).
    LaunchedEffect(items.isNotEmpty()) {
        if (!scrollToCurrent) return@LaunchedEffect
        val id = state.current?.id ?: return@LaunchedEffect
        val i = items.indexOfFirst { it is GuideItem.Row && it.channel.id == id && it.section.id != com.livenews.core.data.FAVORITES_SECTION_ID }
        if (i > 0) listState.scrollToItem((i - 2).coerceAtLeast(0))
    }

    val activeSection by remember(items) {
        derivedStateOf {
            when (val item = items.getOrNull(listState.firstVisibleItemIndex)) {
                is GuideItem.Header -> item.section.id
                is GuideItem.Row -> item.section.id
                null -> null
            }
        }
    }

    Column(modifier) {
        SectionTabs(
            sections = state.sections,
            active = activeSection,
            onPick = { id -> headerIndex[id]?.let { scope.launch { listState.animateScrollToItem(it) } } },
        )
        GuideList(items, listState, state, picks, onSelect, onLongPress, contentPadding)
    }
}

@Composable
private fun SectionTabs(sections: List<GuideSection>, active: String?, onPick: (String) -> Unit) {
    val rowState = rememberLazyListState()
    val activeIndex = sections.indexOfFirst { it.id == active }
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) rowState.animateScrollToItem(activeIndex)
    }
    LazyRow(
        state = rowState,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().background(Palette.Background),
    ) {
        itemsIndexed(sections, key = { _, s -> s.id }) { i, s ->
            val selected = i == activeIndex
            Box(
                Modifier
                    .background(if (selected) Palette.Highlight else Palette.Block, RoundedCornerShape(50))
                    .clickable { onPick(s.id) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    s.title,
                    color = if (selected) Palette.OnHighlight else Palette.Text,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuideList(
    items: List<GuideItem>,
    listState: LazyListState,
    state: SessionState,
    picks: List<String>?,
    onSelect: (Channel) -> Unit,
    onLongPress: ((Channel) -> Unit)?,
    contentPadding: PaddingValues,
) {
    val haptics = LocalHapticFeedback.current
    LazyColumn(state = listState, contentPadding = contentPadding) {
        items.forEach { item ->
            when (item) {
                is GuideItem.Header -> stickyHeader(key = item.key) {
                    Text(
                        item.section.title.uppercase(),
                        color = Palette.TextDim,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Palette.Background)
                            .padding(start = 16.dp, top = 12.dp, bottom = 6.dp),
                    )
                }
                is GuideItem.Row -> item(key = item.key) {
                    val ch = item.channel
                    ChannelRow(
                        channel = ch,
                        location = state.location(ch),
                        playing = picks == null && ch.id == state.current?.id,
                        favorite = ch.id in state.favorites,
                        pick = picks?.let { p -> p.indexOf(ch.id).takeIf { it >= 0 }?.plus(1) ?: 0 },
                        modifier = Modifier.combinedClickable(
                            onClick = { onSelect(ch) },
                            onLongClick = onLongPress?.let { action ->
                                {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    action(ch)
                                }
                            },
                        ),
                    )
                }
            }
        }
    }
}

/** [pick]: null = normal row; 0 = picker row, not ticked; n = ticked as tile n. */
@Composable
private fun ChannelRow(
    channel: Channel,
    location: String,
    playing: Boolean,
    favorite: Boolean,
    pick: Int?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(if (playing) Palette.Block else Palette.Background)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${channel.number}",
            color = if (playing) Palette.Live else Palette.TextDim,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(40.dp),
        )
        ChannelLogo(channel.logo, channel.name, Modifier.size(width = 72.dp, height = 42.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    channel.name,
                    color = Palette.Text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (favorite) Icon(AppIcons.Star, null, tint = Palette.Star, modifier = Modifier.size(14.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BroadcastIcon(Palette.TextDim, size = 12.dp)
                Spacer(Modifier.width(5.dp))
                Text(location, color = Palette.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        when {
            pick != null -> PickBadge(pick.takeIf { it > 0 }, Modifier.padding(start = 8.dp))
            playing -> LiveBadge(Modifier.padding(start = 8.dp))
        }
    }
}
