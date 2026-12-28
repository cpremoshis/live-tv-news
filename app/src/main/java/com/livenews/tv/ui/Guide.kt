package com.livenews.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.livenews.core.data.Channel
import com.livenews.core.data.GuideSection
import kotlinx.coroutines.launch
import java.util.Calendar

private val ChannelColumn = 200.dp
private val RowHeight = 52.dp
private const val WINDOW_MS = 2 * 60 * 60 * 1000L // 2 hours across the grid
private const val SLOT_MS = 30 * 60 * 1000L

private sealed interface GuideItem {
    val key: String

    data class Header(val section: GuideSection) : GuideItem {
        override val key get() = "h:${section.id}"
    }

    data class ChannelRow(val section: GuideSection, val channel: Channel) : GuideItem {
        override val key get() = "r:${section.id}:${channel.id}"
    }
}

/**
 * Pluto-style guide: details of the focused channel top-left, live preview top-right
 * (drawn by the caller into the space reserved by [videoSize]), category tabs, a
 * time header and one row per channel.
 */
@Composable
fun GuideScreen(
    state: UiState,
    videoSize: Pair<Dp, Dp>,
    onFocusChannel: (Channel) -> Unit,
    onSelect: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = remember(state.sections) {
        buildList {
            state.sections.forEach { section ->
                add(GuideItem.Header(section))
                section.channels.forEach { add(GuideItem.ChannelRow(section, it)) }
            }
        }
    }
    val requesters = remember(items) {
        items.filterIsInstance<GuideItem.ChannelRow>().associate { it.key to FocusRequester() }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Focus state is only read by the details panel and the tabs (each its own recompose scope),
    // so moving the highlight doesn't recompose the whole screen.
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val focusedChannel = remember { mutableStateOf(state.current) }
    val focusedSection = remember { mutableStateOf<String?>(null) }

    suspend fun focusItem(index: Int) {
        if (index !in items.indices) return
        listState.scrollToItem((index - 1).coerceAtLeast(0))
        withFrameNanos { }
        runCatching { requesters[items[index].key]?.requestFocus() }
    }

    // Initial focus on the playing channel; after a favorites change, keep focus on the same row
    // (or the same channel in its category if the row was removed).
    LaunchedEffect(items) {
        val byKey = items.indexOfFirst { it.key == focusedKey }
        val target = if (byKey >= 0) byKey else {
            val id = focusedChannel.value?.id ?: state.current?.id
            items.indexOfFirst {
                it is GuideItem.ChannelRow && it.channel.id == id && it.section.id != TvViewModel.FAVORITES_ID
            }.takeIf { it >= 0 } ?: items.indexOfFirst { it is GuideItem.ChannelRow }
        }
        focusItem(target)
    }

    val now = rememberNow()
    val slotStart = remember(now / SLOT_MS) { floorToHalfHour(now) }

    Column(modifier.fillMaxSize().background(Palette.Background)) {
        // ---- Top: details + space for the video preview ----
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = SafeH, end = SafeH, top = SafeV)
                .height(videoSize.second)
        ) {
            FocusedDetails(focusedChannel, state, Modifier.weight(1f).fillMaxHeight())
            Spacer(Modifier.width(videoSize.first + 24.dp))
        }

        // ---- Category tabs ----
        SectionTabs(state.sections, focusedSection) { section ->
            val idx = items.indexOfFirst { it is GuideItem.ChannelRow && it.section.id == section.id }
            scope.launch { focusItem(idx) }
        }

        // ---- Time header ----
        Row(
            Modifier.padding(horizontal = SafeH).height(26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Today  ${formatTime(now)}",
                color = Palette.Text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(ChannelColumn + 4.dp),
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                for (i in 0 until (WINDOW_MS / SLOT_MS).toInt()) {
                    Text(
                        formatTime(slotStart + i * SLOT_MS),
                        color = Palette.TextDim,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = maxWidth * (i * SLOT_MS.toFloat() / WINDOW_MS) + 8.dp),
                    )
                }
                // Red tick at the current time, continuing into the grid's now line.
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = maxWidth * nowFraction(now, slotStart) - 4.dp)
                        .size(width = 8.dp, height = 8.dp)
                        .background(Palette.Live, RoundedCornerShape(50))
                )
            }
        }

        // ---- Grid ----
        Box(Modifier.weight(1f).padding(horizontal = SafeH)) {
            // "Now" marker, drawn behind the rows so it only shows in the gaps between them.
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = ChannelColumn + 4.dp)) {
                Box(
                    Modifier
                        .offset(x = maxWidth * nowFraction(now, slotStart) - 1.dp)
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(Palette.Live)
                )
            }
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = SafeV),
            ) {
                items(items, key = { it.key }) { item ->
                    when (item) {
                        is GuideItem.Header -> Text(
                            item.section.title.uppercase(),
                            color = Palette.TextDim,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                            modifier = Modifier.graphicsLayer().padding(top = 8.dp, bottom = 2.dp),
                        )
                        is GuideItem.ChannelRow -> GuideRow(
                            channel = item.channel,
                            logo = state.logos[item.channel.id],
                            place = state.place(item.channel),
                            isFavorite = item.channel.id in state.favorites,
                            isPlaying = item.channel.id == state.current?.id,
                            focusRequester = requesters.getValue(item.key),
                            onFocused = {
                                focusedKey = item.key
                                focusedSection.value = item.section.id
                                if (focusedChannel.value?.id != item.channel.id) {
                                    focusedChannel.value = item.channel
                                }
                                onFocusChannel(item.channel)
                            },
                            onClick = { onSelect(item.channel) },
                            onLongClick = { onToggleFavorite(item.channel) },
                        )
                    }
                }
            }
        }
    }
}

/** Details of the highlighted channel; the only part of the top area that follows focus. */
@Composable
private fun FocusedDetails(focused: State<Channel?>, state: UiState, modifier: Modifier) {
    val ch = focused.value
    if (ch == null) {
        Spacer(modifier)
        return
    }
    DetailsPanel(
        channel = ch,
        logo = state.logos[ch.id],
        location = state.location(ch),
        isFavorite = ch.id in state.favorites,
        modifier = modifier,
    )
}

/**
 * Category tabs. Entering the row (UP from the grid) lands on the tab of the section being
 * browsed, not whichever tab happens to be geometrically closest.
 */
@Composable
private fun SectionTabs(
    sections: List<GuideSection>,
    focusedSection: State<String?>,
    onPick: (GuideSection) -> Unit,
) {
    val tabRequesters = remember(sections) { sections.map { FocusRequester() } }
    val selectedTab = sections.indexOfFirst { it.id == focusedSection.value }.coerceAtLeast(0)
    Row(
        Modifier
            .padding(start = SafeH, end = SafeH, top = 14.dp, bottom = 6.dp)
            .focusProperties { onEnter = { tabRequesters.getOrNull(selectedTab)?.requestFocus() } }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        sections.forEachIndexed { index, section ->
            val selected = section.id == focusedSection.value
            Surface(
                modifier = Modifier.focusRequester(tabRequesters[index]),
                onClick = { onPick(section) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (selected) Palette.Block else Color.Transparent,
                    contentColor = if (selected) Palette.Text else Palette.TextDim,
                    focusedContainerColor = Palette.Highlight,
                    focusedContentColor = Palette.OnHighlight,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            ) {
                Text(
                    section.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                )
            }
        }
    }
}

private fun nowFraction(now: Long, slotStart: Long): Float =
    ((now - slotStart).toFloat() / WINDOW_MS).coerceIn(0f, 1f)

@Composable
private fun DetailsPanel(
    channel: Channel,
    logo: String?,
    location: String,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChannelLogo(
            model = logo,
            name = channel.name,
            modifier = Modifier.size(width = 120.dp, height = 56.dp),
            padding = 8.dp,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${channel.number}", color = Palette.TextDim, fontSize = 20.sp)
            Text(
                channel.name,
                color = Palette.Text,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isFavorite) Text("★", color = Color(0xFFFFC94D), fontSize = 18.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiveBadge()
            Text(location, color = Palette.TextDim, fontSize = 13.sp)
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            KeyHint(setOf(DPad.Center), "Watch", fontSize = 11.sp, iconSize = 19.dp)
            KeyHint(
                setOf(DPad.Center),
                if (isFavorite) "Remove favorite" else "Add favorite",
                prefix = "Hold",
                fontSize = 11.sp,
                iconSize = 19.dp,
            )
            Text("BACK  Exit", color = Palette.Hint, fontSize = 11.sp)
        }
    }
}

@Composable
private fun GuideRow(
    channel: Channel,
    logo: String?,
    place: String,
    isFavorite: Boolean,
    isPlaying: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    var rowFocused by remember { mutableStateOf(false) }
    // Own layer, so scrolling the list moves recorded rows instead of redrawing them every frame.
    Row(Modifier.fillMaxWidth().height(RowHeight).graphicsLayer()) {
        // Channel cell (not focusable; highlights with its row)
        Row(
            Modifier
                .width(ChannelColumn)
                .fillMaxHeight()
                .background(if (rowFocused) Palette.Block else Palette.Panel, RoundedCornerShape(6.dp))
                .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${channel.number}",
                color = if (isPlaying) Palette.Live else Palette.TextDim,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.width(38.dp),
            )
            // Logo tile fills the rest of the cell; favorite star sits in its corner.
            Box(Modifier.weight(1f).fillMaxHeight()) {
                ChannelLogo(
                    model = logo,
                    name = channel.name,
                    modifier = Modifier.fillMaxSize(),
                    padding = 5.dp,
                )
                if (isFavorite) {
                    Text(
                        "★",
                        color = Color(0xFFE0A800),
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 4.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        // Program block: one live block spanning the whole window
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .focusRequester(focusRequester)
                .onFocusChanged {
                    rowFocused = it.isFocused
                    if (it.isFocused) onFocused()
                },
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Palette.Block,
                contentColor = Palette.Text,
                focusedContainerColor = Palette.Highlight,
                focusedContentColor = Palette.OnHighlight,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        channel.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subColor = if (rowFocused) Palette.SubOnHighlight else Palette.TextDim
                    Row(
                        Modifier.padding(top = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Live coverage  ·  ", fontSize = 12.sp, maxLines = 1, color = subColor)
                        BroadcastIcon(color = subColor, size = 12.dp)
                        Spacer(Modifier.width(5.dp))
                        Text(place, fontSize = 12.sp, maxLines = 1, color = subColor)
                        channel.language?.let { language ->
                            Text("  ·  ", fontSize = 12.sp, maxLines = 1, color = subColor)
                            LanguageIcon(color = subColor, size = 12.dp)
                            Spacer(Modifier.width(5.dp))
                            Text(language, fontSize = 12.sp, maxLines = 1, color = subColor)
                        }
                    }
                }
                if (isPlaying) LiveBadge()
            }
        }
    }
}

private fun floorToHalfHour(millis: Long): Long = Calendar.getInstance().run {
    timeInMillis = millis
    set(Calendar.MINUTE, if (get(Calendar.MINUTE) < 30) 0 else 30)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis
}
