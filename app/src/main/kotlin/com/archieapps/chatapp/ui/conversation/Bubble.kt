package com.archieapps.chatapp.ui.conversation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.ReplySnapshot
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LocalPhoto
import com.archieapps.chatapp.ui.components.Photo
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.inWholePixels
import com.archieapps.chatapp.ui.theme.memberTone
import com.archieapps.chatapp.ui.theme.textStyle
import com.archieapps.chatapp.ui.voice.VoiceMessage
import com.archieapps.chatapp.ui.voice.VoicePlayer
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.launch

private val bodyStyle = textStyle(16, lineHeight = 22)
private val fallbackStyle = bodyStyle.copy(fontStyle = FontStyle.Italic)
private val metaStyle = textStyle(12)
private val senderStyle = textStyle(14, FontWeight.Bold)
private val retryStyle = textStyle(13, FontWeight.SemiBold)
private val quoteSenderStyle = textStyle(13, FontWeight.Bold)
private val quoteStyle = textStyle(14, lineHeight = 19)
private val chipEmojiStyle = textStyle(14)
private val chipCountStyle = textStyle(13, FontWeight.Bold)
private val photoErrorStyle = textStyle(13, FontWeight.Bold)

const val BUBBLE_RADIUS = 20f
const val TAIL_RADIUS = 6f

private val ownShape = RoundedCornerShape(BUBBLE_RADIUS.dp, BUBBLE_RADIUS.dp, TAIL_RADIUS.dp, BUBBLE_RADIUS.dp)
private val otherShape = RoundedCornerShape(BUBBLE_RADIUS.dp, BUBBLE_RADIUS.dp, BUBBLE_RADIUS.dp, TAIL_RADIUS.dp)
private val plainShape = RoundedCornerShape(BUBBLE_RADIUS.dp)
private val mediumShape = RoundedCornerShape(14.dp)
private val chipShape = RoundedCornerShape(14.dp)
private val photoVeil = Color(0f, 0f, 0f, 0.18f)
private val photoErrorVeil = Color(0f, 0f, 0f, 0.55f)

private val textPadding = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
private val photoPadding = Modifier.padding(5.dp)

private val SenderSize = 32.dp
private val SwipeStart = 12.dp
private val SwipeLimit = 56.dp
private val SwipeTrigger = 48.dp
private const val SWIPE_ANGLE = 1.4f
private const val SWIPE_DAMPING = 0.725f
private const val SWIPE_STIFFNESS = 230.2f

private enum class Slot { QUOTE, TEXT, VOICE, META }

@Stable
interface BubbleActions {
    val voices: VoicePlayer

    fun menu(row: ConversationRow.Bubble, bounds: Rect)
    fun reply(row: ConversationRow.Bubble)
    fun copy(row: ConversationRow.Bubble)
    fun edit(row: ConversationRow.Bubble)
    fun delete(row: ConversationRow.Bubble)
    fun retry(row: ConversationRow.Bubble)
    fun quote(messageId: String)
    fun sender(memberId: String)
    fun reactions(row: ConversationRow.Bubble)
    fun photo(row: ConversationRow.Bubble)
    fun download(messageId: String)
}

@Immutable
private class BubbleTone(val foreground: Color, val muted: Color, val danger: Color, val inset: Color, val surface: Color)

@Composable
private fun bubbleTone(mine: Boolean): BubbleTone {
    val colors = Theme.colors
    return remember(colors, mine) {
        if (mine) {
            BubbleTone(colors.bubbleSelfForeground, colors.bubbleSelfMuted, colors.bubbleSelfDanger, colors.bubbleSelfInset, colors.bubbleSelf)
        } else {
            BubbleTone(colors.bubbleOtherForeground, colors.timestamp, colors.destructive, colors.bubbleOtherInset, colors.bubbleOther)
        }
    }
}

private class LastLine {
    var layout: TextLayoutResult? = null

    val end: Int?
        get() = layout?.let { ceil(it.getLineRight(it.lineCount - 1)).toInt() }
}

private class Placement {
    var coordinates: LayoutCoordinates? = null

    fun bounds(): Rect? = coordinates?.takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), it.size.toSize()) }
}

@Composable
fun Bubble(
    row: ConversationRow.Bubble,
    first: Boolean,
    last: Boolean,
    highlighted: Boolean,
    maxWidth: Dp,
    shadows: BubbleShadows,
    actions: BubbleActions,
) {
    val placement = remember { Placement() }
    val openMenu = { if (row.canReact) placement.bounds()?.let { actions.menu(row, it) } }
    val description = Modifier.clearAndSetSemantics {
        contentDescription = row.description
        customActions = row.accessibilityActions(actions, openMenu = { openMenu() })
    }
    val interactive = row.content is BubbleContent.Photo || row.content is BubbleContent.Voice
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = if (first) 10.dp else 2.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, if (row.mine) Alignment.End else Alignment.Start),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (row.sender != null) {
            if (last) {
                Pressable({ actions.sender(row.sender.id) }, label = "Perfil de ${row.sender.name}") {
                    Avatar(row.sender.name, row.sender.photoUrl, SenderSize)
                }
            } else {
                Spacer(Modifier.width(SenderSize))
            }
        }
        BubbleStack(row.mine, overlap = row.canReact, maxWidth, Modifier.swipeToReply(!row.deleted) { if (row.canReply) actions.reply(row) }) {
            BubbleSurface(
                row = row,
                highlighted = highlighted,
                tail = last,
                shadow = shadows.of(row.mine, last),
                onLongPress = { openMenu() },
                modifier = Modifier.onPlaced { placement.coordinates = it }.then(if (interactive) Modifier else description),
            ) {
                BubbleBody(row, first, actions, onLongPress = { openMenu() }, metaModifier = if (interactive) description else Modifier)
            }
            if (row.chips.isNotEmpty()) ReactionChips(row, actions)
        }
    }
}

private fun ConversationRow.Bubble.accessibilityActions(actions: BubbleActions, openMenu: () -> Unit): List<CustomAccessibilityAction> {
    val row = this
    fun action(label: String, block: () -> Unit) = CustomAccessibilityAction(label) {
        block()
        true
    }
    return buildList {
        if (canReply) add(action("Responder") { actions.reply(row) })
        if (canReact) add(action("Reagir", openMenu))
        if (content is BubbleContent.Text) add(action("Copiar") { actions.copy(row) })
        if (canEdit) add(action("Editar") { actions.edit(row) })
        if (canDelete) add(action("Apagar") { actions.delete(row) })
        if (quote != null) add(action("Ver mensagem respondida") { actions.quote(quote.messageId) })
        if (canRetry) add(action("Tentar de novo") { actions.retry(row) })
    }
}

@Composable
private fun Modifier.swipeToReply(enabled: Boolean, onReply: () -> Unit): Modifier {
    if (!enabled) return this
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(onReply)
    return this
        .graphicsLayer { translationX = offset.value }
        .pointerInput(Unit) {
            detectSwipe(
                onMove = { scope.launch { offset.snapTo(it.coerceIn(0f, SwipeLimit.toPx())) } },
                onEnd = { distance ->
                    if (distance > SwipeTrigger.toPx()) current()
                    scope.launch { offset.animateTo(0f, spring(SWIPE_DAMPING, SWIPE_STIFFNESS)) }
                },
            )
        }
}

private suspend fun PointerInputScope.detectSwipe(onMove: (Float) -> Unit, onEnd: (Float) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    var origin = down.position
    var swiping = false
    var distance = 0f
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        if (!swiping && change.isConsumed) break
        if (!change.pressed) {
            if (swiping) onEnd(distance)
            return@awaitEachGesture
        }
        val moved = change.position - origin
        if (swiping) {
            distance = moved.x
            onMove(distance)
            change.consume()
        } else if (moved.x > SwipeStart.toPx() && moved.x > abs(moved.y) * SWIPE_ANGLE) {
            swiping = true
            origin = change.position
            change.consume()
        }
    }
    if (swiping) onEnd(0f)
}

@Composable
private fun BubbleStack(mine: Boolean, overlap: Boolean, maxWidth: Dp, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val limits = Constraints(maxWidth = minOf(maxWidth.roundToPx(), constraints.maxWidth))
        val bubble = measurables[0].measure(limits)
        val chips = measurables.getOrNull(1)?.measure(limits)
        val width = maxOf(bubble.width, chips?.width ?: 0)
        val chipsTop = bubble.height - if (overlap && chips != null) 8.dp.roundToPx() else 0
        layout(width, chipsTop + (chips?.height ?: 0)) {
            bubble.place(if (mine) width - bubble.width else 0, 0)
            chips?.place(if (mine) width - chips.width else 0, chipsTop)
        }
    }
}

@Composable
private fun BubbleSurface(
    row: ConversationRow.Bubble,
    highlighted: Boolean,
    tail: Boolean,
    shadow: BubbleShadow,
    onLongPress: () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val colors = Theme.colors
    val shape = if (!tail) plainShape else if (row.mine) ownShape else otherShape
    var pressed by remember { mutableStateOf(false) }
    val longPress by rememberUpdatedState(onLongPress)
    Box(
        modifier = modifier
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = if (pressed) 0.85f else 1f
            }
            .drawBehind { shadow.draw(this) }
            .background(if (row.mine) colors.bubbleSelf else colors.bubbleOther, shape)
            .then(if (highlighted) Modifier.border(2.dp, colors.primary, shape) else Modifier)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onLongPress = { longPress() },
                )
            }
            .then(if (row.content is BubbleContent.Photo) photoPadding else textPadding),
    ) {
        content()
    }
}

@Composable
private fun BubbleBody(row: ConversationRow.Bubble, first: Boolean, actions: BubbleActions, onLongPress: () -> Unit, metaModifier: Modifier) {
    val tone = bubbleTone(row.mine)
    val lastLine = remember { LastLine() }
    Layout(
        content = {
            if (row.sender != null && first) {
                Label(
                    row.sender.name,
                    senderStyle,
                    memberTone(row.sender.name).text,
                    Modifier
                        .pointerInput(row.sender.id) { detectTapGestures { actions.sender(row.sender.id) } }
                        .padding(start = if (row.content is BubbleContent.Photo) 8.dp else 0.dp, bottom = 2.dp),
                    maxLines = 1,
                )
            }
            if (row.quote != null) {
                Quote(row.quote, row.mine, Modifier.layoutId(Slot.QUOTE)) { actions.quote(row.quote.messageId) }
            }
            when (val content = row.content) {
                is BubbleContent.Text -> BasicText(
                    text = content.text,
                    modifier = Modifier.layoutId(Slot.TEXT),
                    style = bodyStyle.inWholePixels(),
                    onTextLayout = { lastLine.layout = it },
                    color = { tone.foreground },
                )
                is BubbleContent.Photo -> PhotoContent(row, content, actions, onLongPress)
                is BubbleContent.Voice -> VoiceMessage(row.messageId, content.seconds, row.mine, actions.voices, Modifier.layoutId(Slot.VOICE))
                BubbleContent.VoiceOffline -> Label("Áudio indisponível offline", bodyStyle, tone.foreground)
                BubbleContent.Undecipherable -> Label(
                    "Não foi possível decifrar esta mensagem.",
                    fallbackStyle,
                    tone.muted,
                )
                BubbleContent.Deleted -> Label("Mensagem apagada", fallbackStyle, tone.muted)
            }
            if (row.canRetry && row.content !is BubbleContent.Photo) {
                Pressable({ actions.retry(row) }, Modifier.padding(top = 4.dp), pressedAlpha = 1f) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(R.drawable.ic_material_error_outline, 16.dp, tone.danger)
                        val sent = if (row.content is BubbleContent.Text) "enviada" else "enviado"
                        Label("Não $sent. Tentar de novo", retryStyle, tone.danger)
                    }
                }
            }
            Meta(row, tone, metaModifier.layoutId(Slot.META).padding(end = if (row.content is BubbleContent.Photo) 8.dp else 0.dp))
        },
    ) { measurables, constraints ->
        val placeables = arrayOfNulls<Placeable>(measurables.size)
        var width = 0
        var quote = -1
        measurables.forEachIndexed { index, measurable ->
            if (measurable.layoutId == Slot.QUOTE) {
                quote = index
            } else {
                placeables[index] = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0)).also { width = maxOf(width, it.width) }
            }
        }
        if (quote >= 0) {
            val quoteWidth = width.coerceIn(180.dp.roundToPx(), 280.dp.roundToPx()).coerceAtMost(constraints.maxWidth)
            width = maxOf(width, quoteWidth)
            placeables[quote] = measurables[quote].measure(Constraints.fixedWidth(quoteWidth))
        }
        val meta = placeables.last()!!
        val beside = when (measurables.getOrNull(measurables.size - 2)?.layoutId) {
            Slot.TEXT -> lastLine.end?.let { it + 10.dp.roundToPx() + meta.width }?.takeIf { it <= constraints.maxWidth }
            Slot.VOICE -> 0
            else -> null
        }
        width = maxOf(width, beside ?: 0)
        val height = placeables.sumOf { it!!.height } - if (beside == null) 0 else meta.height
        layout(width, height) {
            var top = 0
            for (index in 0 until placeables.lastIndex) {
                val placeable = placeables[index]!!
                placeable.place(0, top)
                top += placeable.height
            }
            meta.place(width - meta.width, height - meta.height)
        }
    }
}

@Composable
private fun Meta(row: ConversationRow.Bubble, tone: BubbleTone, modifier: Modifier) {
    Row(
        modifier = modifier.padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.edited) Label("editada", metaStyle, tone.muted)
        Label(row.time, metaStyle, tone.muted)
        if (row.receipt != null) {
            val icon = when (row.receipt) {
                Receipt.SENDING -> R.drawable.ic_material_schedule
                Receipt.SENT -> R.drawable.ic_material_done
                Receipt.READ -> R.drawable.ic_material_done_all
            }
            Icon(icon, 16.dp, if (row.receipt == Receipt.READ) tone.foreground else tone.muted)
        }
    }
}

@Composable
private fun Quote(reply: ReplySnapshot, mine: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tone = bubbleTone(mine)
    val accent = if (mine) tone.foreground else memberTone(reply.senderName).text
    Pressable(
        onClick = onClick,
        modifier = modifier.padding(top = 3.dp, bottom = 6.dp),
        decoration = Modifier
            .fillMaxWidth()
            .clip(mediumShape)
            .background(tone.inset)
            .drawBehind { drawRect(accent, size = Size(4.dp.toPx(), size.height)) },
        pressedAlpha = 0.75f,
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(Modifier.padding(start = 14.dp, top = 7.dp, end = 12.dp, bottom = 7.dp)) {
            Label(reply.senderName, quoteSenderStyle, accent, maxLines = 1)
            Label(reply.preview, quoteStyle, tone.muted, Modifier, maxLines = 2)
        }
    }
}

@Composable
private fun PhotoContent(row: ConversationRow.Bubble, content: BubbleContent.Photo, actions: BubbleActions, onLongPress: () -> Unit) {
    val colors = Theme.colors
    if (content.path == null) LaunchedEffect(row.messageId) { actions.download(row.messageId) }
    Layout(
        content = {
            Box(
                modifier = Modifier
                    .clip(mediumShape)
                    .background(colors.muted)
                    .combinedClickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Image,
                        onLongClick = onLongPress,
                        onClick = { actions.photo(row) },
                    )
                    .semantics { contentDescription = "Imagem" },
            ) {
                if (content.path != null) LocalPhoto(content.path, Modifier.fillMaxSize(), crossfadeMillis = 120)
                if (row.receipt == Receipt.SENDING) {
                    Box(Modifier.fillMaxSize().background(photoVeil), contentAlignment = Alignment.Center) { Spinner(Color.White) }
                }
                if (row.canRetry) {
                    Pressable(
                        onClick = { actions.retry(row) },
                        modifier = Modifier.fillMaxSize(),
                        decoration = Modifier.background(photoErrorVeil),
                        label = "Imagem não enviada. Tentar de novo",
                        pressedAlpha = 1f,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(R.drawable.ic_alert_circle, 32.dp, Color.White)
                            Label("Toque para tentar de novo", photoErrorStyle, Color.White)
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val width = minOf(240.dp.roundToPx(), constraints.maxWidth)
        val placeable = measurables.single().measure(Constraints.fixed(width, (width / content.ratio).toInt()))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

@Composable
private fun ReactionChips(row: ConversationRow.Bubble, actions: BubbleActions) {
    val colors = Theme.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (chip in row.chips) {
            Pressable(
                onClick = { actions.reactions(row) },
                decoration = Modifier
                    .background(if (chip.mine) colors.primaryTintStrong else colors.card, chipShape)
                    .border(if (chip.mine) 1.5.dp else 1.dp, if (chip.mine) colors.primary else colors.border, chipShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                label = "${chip.emoji} ${chip.count}${if (chip.mine) ", inclui sua reação" else ""}",
                pressedAlpha = 0.7f,
            ) {
                CompactFontScale {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label(chip.emoji, chipEmojiStyle, colors.foreground)
                        Label(chip.count.toString(), chipCountStyle, if (chip.mine) colors.primary else colors.mutedForeground)
                    }
                }
            }
        }
    }
}
