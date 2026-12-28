package com.livenews.phone.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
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
 * multi-view picker), where rows show their tile number instead. With [onSwipeActions], swiping
 * a row left reveals Favorite and Pin (to the home screen) buttons.
 */
@Composable
fun ChannelGuide(
    state: SessionState,
    onSelect: (Channel) -> Unit,
    onLongPress: ((Channel) -> Unit)?,
    modifier: Modifier = Modifier,
    picks: List<String>? = null,
    onSwipeActions: SwipeActions? = null,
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
        GuideList(items, listState, state, picks, onSelect, onLongPress, onSwipeActions, contentPadding)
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
    swipeActions: SwipeActions?,
    contentPadding: PaddingValues,
) {
    val haptics = LocalHapticFeedback.current
    // At most one row is swiped open; scrolling or tapping any row closes it.
    var openKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) openKey = null
    }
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
                    val row = @Composable { modifier: Modifier ->
                        ChannelRow(
                            channel = ch,
                            place = state.place(ch),
                            playing = picks == null && ch.id == state.current?.id,
                            favorite = ch.id in state.favorites,
                            pick = picks?.let { p -> p.indexOf(ch.id).takeIf { it >= 0 }?.plus(1) ?: 0 },
                            modifier = modifier.combinedClickable(
                                onClick = { if (openKey != null) openKey = null else onSelect(ch) },
                                onLongClick = onLongPress?.let { action ->
                                    {
                                        openKey = null
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        action(ch)
                                    }
                                },
                            ),
                        )
                    }
                    if (swipeActions == null || picks != null) {
                        row(Modifier)
                    } else {
                        SwipeRow(
                            open = openKey == item.key,
                            onOpenChange = { open ->
                                if (open) openKey = item.key else if (openKey == item.key) openKey = null
                            },
                            favorite = ch.id in state.favorites,
                            onFavorite = {
                                openKey = null
                                swipeActions.onFavorite(ch)
                            },
                            onPin = {
                                openKey = null
                                swipeActions.onPin(ch)
                            },
                            content = row,
                        )
                    }
                }
            }
        }
    }
}

/** What the buttons behind a swiped guide row do. */
class SwipeActions(val onFavorite: (Channel) -> Unit, val onPin: (Channel) -> Unit)

private enum class RowSwipe { Closed, Open }

private val ROW_HEIGHT = 64.dp
private val ACTION_WIDTH = 80.dp

/**
 * A guide row that slides left to reveal Favorite and Pin buttons behind it. The drag is read on
 * the outer box, which stays put, and the row only moves by its layer, so dragging doesn't
 * relayout.
 */
@Composable
private fun SwipeRow(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onPin: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val swipe = remember(density) {
        AnchoredDraggableState(
            initialValue = RowSwipe.Closed,
            anchors = DraggableAnchors {
                RowSwipe.Closed at 0f
                RowSwipe.Open at -with(density) { (ACTION_WIDTH * 2).toPx() }
            },
        )
    }
    LaunchedEffect(swipe.settledValue) { onOpenChange(swipe.settledValue == RowSwipe.Open) }
    // Closed from outside: another row opened, the list scrolled or a row was tapped.
    LaunchedEffect(open) {
        if (!open && swipe.settledValue == RowSwipe.Open) swipe.animateTo(RowSwipe.Closed)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .clipToBounds()
            .anchoredDraggable(swipe, Orientation.Horizontal)
    ) {
        Row(Modifier.align(Alignment.CenterEnd)) {
            SwipeButton(
                icon = if (favorite) AppIcons.Star else AppIcons.StarOutline,
                label = if (favorite) "Unfavorite" else "Favorite",
                color = Palette.ActionDeep,
                onClick = onFavorite,
            )
            SwipeButton(AppIcons.PushPin, "Pin", Palette.Action, onPin)
        }
        val favoriteLabel = if (favorite) "Remove from Favorites" else "Add to Favorites"
        content(
            Modifier
                .graphicsLayer { translationX = swipe.offset.takeUnless { it.isNaN() } ?: 0f }
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(favoriteLabel) { onFavorite(); true },
                        CustomAccessibilityAction("Pin to home screen") { onPin(); true },
                    )
                }
        )
    }
}

@Composable
private fun SwipeButton(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(
        Modifier
            .width(ACTION_WIDTH)
            .height(ROW_HEIGHT)
            .background(color)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(
            label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            // Without font padding the label's box is just the letters, so the pair centers truly.
            style = TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            ),
        )
    }
}

/** [pick]: null = normal row; 0 = picker row, not ticked; n = ticked as tile n. */
@Composable
private fun ChannelRow(
    channel: Channel,
    place: String,
    playing: Boolean,
    favorite: Boolean,
    pick: Int?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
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
                Text(
                    place,
                    color = Palette.TextDim,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                channel.language?.let { language ->
                    Text("  ·  ", color = Palette.TextDim, fontSize = 13.sp, maxLines = 1)
                    Icon(AppIcons.Translate, null, tint = Palette.TextDim, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(language, color = Palette.TextDim, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        when {
            pick != null -> PickBadge(pick.takeIf { it > 0 }, Modifier.padding(start = 8.dp))
            playing -> LiveBadge(Modifier.padding(start = 8.dp))
        }
    }
}
