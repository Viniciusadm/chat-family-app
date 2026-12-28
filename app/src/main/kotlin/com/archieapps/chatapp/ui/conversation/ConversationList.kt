package com.archieapps.chatapp.ui.conversation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.FamilyBubbles
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Photo
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val LONG_PRESS_MILLIS = 400L
private const val HIGHLIGHT_MILLIS = 1_600L
private const val BADGE_MILLIS = 2_000L
private const val LOAD_AHEAD = 15
private const val JUMP_ITEMS = 15
private const val VISIBLE_SHARE = 0.35f

private val ShowJumpOffset = 120.dp
private val HideJumpOffset = 48.dp

private val separatorStyle = textStyle(13, FontWeight.Bold)
private val badgeStyle = textStyle(13, FontWeight.Bold)
private val emptyTitleStyle = textStyle(22, FontWeight.Bold, align = TextAlign.Center)
private val emptyStyle = textStyle(16, lineHeight = 22, align = TextAlign.Center)
private val listPadding = PaddingValues(top = 16.dp, bottom = 12.dp)

private class NewestSeen(var key: String?)

private class QuickLongPress(base: ViewConfiguration) : ViewConfiguration by base {
    override val longPressTimeoutMillis: Long get() = LONG_PRESS_MILLIS
}

@Composable
fun BoxScope.ConversationList(
    timeline: Timeline,
    state: LazyListState,
    jump: String?,
    actions: BubbleActions,
    onJumped: (String) -> Unit,
    onLoadOlder: () -> Unit,
) {
    val rows = timeline.rows
    val scope = rememberCoroutineScope()
    var highlighted by remember { mutableStateOf<String?>(null) }
    var highlighting by remember { mutableStateOf<Job?>(null) }
    val seen = remember { NewestSeen(rows.firstOrNull()?.key) }
    val newest = rows.firstOrNull()
    SideEffect {
        if (newest?.key == seen.key) return@SideEffect
        val hadRows = seen.key != null
        seen.key = newest?.key
        when {
            !hadRows -> Unit
            state.firstVisibleItemIndex == 0 -> state.requestScrollToItem(0)
            newest is ConversationRow.Bubble && newest.mine -> scope.launch { state.animateScrollToItem(0) }
        }
    }
    val present = jump != null && remember(rows, jump) { rows.any { it.key == jump } }
    LaunchedEffect(jump, present) {
        if (jump == null || !present) return@LaunchedEffect
        withFrameNanos {}
        highlighting?.cancel()
        highlighted = jump
        highlighting = scope.launch {
            launch { state.centerOn(rows.indexOfFirst { it.key == jump }) }.join()
            delay(HIGHLIGHT_MILLIS)
            highlighted = null
        }
        onJumped(jump)
    }
    LoadOlder(state, rows.size, timeline.hasOlder, onLoadOlder)
    val base = LocalViewConfiguration.current
    val window = LocalWindowInfo.current.containerSize
    val bubbleWidth = with(LocalDensity.current) { (window.width.toDp() - 24.dp) * 0.8f }
    val density = LocalDensity.current.density
    val shadows = remember(density) { BubbleShadows(density) }
    CompositionLocalProvider(LocalViewConfiguration provides remember(base) { QuickLongPress(base) }) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().scrollIndicator(state, Theme.colors.controlBorder),
            state = state,
            contentPadding = listPadding,
            reverseLayout = true,
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (rows.isEmpty()) item(key = "empty") { NoMessages(Modifier.fillParentMaxSize()) }
            itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, row -> contentType(row) }) { index, row ->
                when (row) {
                    is ConversationRow.Separator -> DaySeparator(row.day, timeline.today)
                    is ConversationRow.Bubble -> Bubble(
                        row = row,
                        first = !row.follows(rows.getOrNull(index + 1)),
                        last = !row.follows(rows.getOrNull(index - 1)),
                        highlighted = highlighted == row.key,
                        maxWidth = bubbleWidth,
                        shadows = shadows,
                        actions = actions,
                    )
                }
            }
        }
    }
    DayBadge(state, rows, timeline.today)
    JumpToLatest(state) { scope.launch { state.animateScrollToItem(0) } }
}

private fun ConversationRow.Bubble.follows(neighbor: ConversationRow?): Boolean =
    neighbor is ConversationRow.Bubble && neighbor.senderId == senderId

private fun contentType(row: ConversationRow): Any = when (row) {
    is ConversationRow.Separator -> 0
    is ConversationRow.Bubble -> if (row.content is BubbleContent.Photo) 1 else if (row.sender != null) 2 else 3
}

@Composable
private fun LoadOlder(state: LazyListState, size: Int, hasOlder: Boolean, onLoadOlder: () -> Unit) {
    val load by rememberUpdatedState(onLoadOlder)
    LaunchedEffect(state, size, hasOlder) {
        if (!hasOlder) return@LaunchedEffect
        snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= size - LOAD_AHEAD }
            .distinctUntilChanged()
            .collect { if (it) load() }
    }
}

private suspend fun LazyListState.centerOn(index: Int) {
    if (index < 0) return
    if (distanceToCenter(index) == null) {
        val nearby = index.coerceIn(firstVisibleItemIndex - JUMP_ITEMS, firstVisibleItemIndex + JUMP_ITEMS)
        if (nearby != index) scrollToItem(maxOf(0, if (index > nearby) index - JUMP_ITEMS else index + JUMP_ITEMS))
        animateScrollToItem(index, -layoutInfo.viewportSize.height / 2)
    }
    distanceToCenter(index)?.let { animateScrollBy(it) }
}

private fun LazyListState.distanceToCenter(index: Int): Float? {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
    val center = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    return item.offset + item.size / 2f - center
}

@Composable
private fun DaySeparator(day: LocalDate, today: LocalDate) {
    val colors = Theme.colors
    Box(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), Alignment.Center) {
        Label(
            remember(day, today) { dayLabel(day, today) },
            separatorStyle,
            colors.mutedForeground,
            Modifier.background(colors.muted, CircleShape).padding(horizontal = 14.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun NoMessages(modifier: Modifier) {
    val colors = Theme.colors
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        FamilyBubbles(outline = colors.chatBg)
        Label("Nenhuma mensagem ainda", emptyTitleStyle, colors.foreground)
        Label("Envie a primeira mensagem para começar a conversa.", emptyStyle, colors.mutedForeground)
    }
}

private fun LazyListState.bottomDay(rows: List<ConversationRow>): LocalDate? {
    val visible = layoutInfo.visibleItemsInfo
    val first = visible.firstOrNull { item ->
        val end = minOf(item.offset + item.size, layoutInfo.viewportEndOffset)
        val start = maxOf(item.offset, layoutInfo.viewportStartOffset)
        end - start >= item.size * VISIBLE_SHARE
    }
    return rows.getOrNull((first ?: visible.firstOrNull() ?: return null).index)?.day
}

@Composable
private fun BoxScope.DayBadge(state: LazyListState, rows: List<ConversationRow>, today: LocalDate) {
    val current by rememberUpdatedState(rows)
    var shown by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    val opacity = remember { Animatable(0f) }
    LaunchedEffect(state) {
        state.interactionSource.interactions.filterIsInstance<DragInteraction.Start>().first()
        launch { snapshotFlow { state.bottomDay(current) }.collect { if (it != null) day = it } }
        snapshotFlow {
            if (state.isScrollInProgress) state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset else null
        }.filterNotNull().collectLatest {
            shown = true
            delay(BADGE_MILLIS)
            shown = false
        }
    }
    LaunchedEffect(shown) { opacity.animateTo(if (shown) 1f else 0f, tween(if (shown) 160 else 180)) }
    LaunchedEffect(day) {
        if (opacity.value == 0f) return@LaunchedEffect
        opacity.animateTo(0f, tween(140))
        opacity.animateTo(1f, tween(180))
    }
    val label = day ?: return
    val colors = Theme.colors
    CompactFontScale {
        Label(
            text = remember(label, today) { dayLabel(label, today) },
            style = badgeStyle,
            color = colors.actionForeground,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .graphicsLayer { alpha = opacity.value }
                .background(colors.action, CircleShape)
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .clearAndSetSemantics {},
        )
    }
}

private class JumpVisibility(private val state: LazyListState, private val show: Float, private val hide: Float) {
    private var visible = false
    private var firstSize = 0

    fun update(): Boolean {
        val index = state.firstVisibleItemIndex
        val offset = state.firstVisibleItemScrollOffset
        if (index == 0) state.layoutInfo.visibleItemsInfo.firstOrNull()?.let { firstSize = it.size }
        val scrolled = when (index) {
            0 -> offset.toFloat()
            1 -> (firstSize + offset).toFloat()
            else -> Float.MAX_VALUE
        }
        visible = if (visible) scrolled >= hide else scrolled > show
        return visible
    }
}

@Composable
private fun BoxScope.JumpToLatest(state: LazyListState, onClick: () -> Unit) {
    val density = LocalDensity.current
    val visibility = remember(state, density) {
        with(density) { JumpVisibility(state, ShowJumpOffset.toPx(), HideJumpOffset.toPx()) }
    }
    val visible by remember(visibility) { derivedStateOf(visibility::update) }
    if (!visible) return
    val colors = Theme.colors
    Pressable(
        onClick = onClick,
        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        decoration = Modifier.size(44.dp).shadow(4.dp, CircleShape).background(colors.action, CircleShape),
        label = "Voltar para mensagens atuais",
        pressedAlpha = 0.85f,
    ) {
        Icon(R.drawable.ic_chevron_down, 24.dp, colors.actionForeground)
    }
}

@Composable
private fun Modifier.scrollIndicator(state: LazyListState, color: Color): Modifier {
    val opacity = remember { Animatable(0f) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collectLatest { scrolling ->
            if (scrolling) {
                opacity.snapTo(1f)
            } else if (opacity.value > 0f) {
                delay(300)
                opacity.animateTo(0f, tween(250))
            }
        }
    }
    return drawWithContent {
        drawContent()
        if (opacity.value == 0f) return@drawWithContent
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo
        if (visible.isEmpty() || info.totalItemsCount <= visible.size) return@drawWithContent
        val share = visible.size.toFloat() / info.totalItemsCount
        val thumb = maxOf(size.height * share, 24.dp.toPx())
        val first = visible.first()
        val progress = (first.index + state.firstVisibleItemScrollOffset.toFloat() / maxOf(1, first.size)) /
            (info.totalItemsCount - visible.size)
        val width = 4.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width - width, (size.height - thumb) * (1 - progress.coerceIn(0f, 1f))),
            size = Size(width, thumb),
            cornerRadius = CornerRadius(width / 2),
            alpha = opacity.value * 0.6f,
        )
    }
}
