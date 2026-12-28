package com.archieapps.chatapp.ui.conversation

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.Reaction
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.vibrateLightly
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.EaseInOut
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val quickEmojis = listOf(
    "👍" to "joinha",
    "❤️" to "coração",
    "😂" to "risada",
    "😮" to "surpresa",
    "😢" to "choro",
    "🙏" to "mãos juntas",
)

private val MenuWidth = 280.dp
private val RowHeight = 56.dp
private val Gap = 8.dp

private val emojiStyle = textStyle(26)
private val actionStyle = textStyle(11, FontWeight.Medium, align = TextAlign.Center)
private val dialogTitleStyle = textStyle(18, FontWeight.Bold, align = TextAlign.Center)
private val barEmojiStyle = textStyle(22)
private val barCountStyle = textStyle(12, FontWeight.SemiBold)
private val entryEmojiStyle = textStyle(20)
private val entryNameStyle = textStyle(15, FontWeight.Medium)
private val removeStyle = textStyle(12, FontWeight.Medium)
private val actionsShape = RoundedCornerShape(16.dp)
private val actionShape = RoundedCornerShape(12.dp)
private val dialogShape = RoundedCornerShape(20.dp)
private val removeShape = RoundedCornerShape(8.dp)

private class MenuAction(val label: String, @param:DrawableRes val icon: Int, val destructive: Boolean = false, val onClick: () -> Unit)

fun menuPosition(bubble: Rect, screenWidth: Float, statusBar: Float, hasActions: Boolean, density: Density): IntOffset = with(density) {
    val width = MenuWidth.toPx()
    val margin = Gap.toPx()
    val height = RowHeight.toPx() + if (hasActions) RowHeight.toPx() + margin else 0f
    val left = (bubble.center.x - width / 2).coerceIn(margin, maxOf(margin, screenWidth - width - margin))
    val above = bubble.top - statusBar - height - margin
    val top = if (above < margin) bubble.bottom + margin else above
    IntOffset(left.roundToInt(), top.roundToInt())
}

@Composable
private fun PressableTint(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier,
    shape: Shape,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = Theme.colors
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Box(
        modifier = modifier
            .background(if (pressed) colors.muted else Color.Transparent, shape)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
fun MessageMenu(row: ConversationRow.Bubble, bounds: Rect, actions: BubbleActions, onEmoji: (String) -> Unit, onClose: () -> Unit) {
    val colors = Theme.colors
    val density = LocalDensity.current
    val context = LocalContext.current
    val scale = remember { Animatable(0.5f) }
    val opacity = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { scale.animateTo(1f, spring(dampingRatio = 0.495f, stiffness = 200f)) }
        launch { opacity.animateTo(1f, tween(150, easing = EaseInOut)) }
    }
    BackHandler(onBack = onClose)
    val items = remember(row, actions) {
        buildList {
            if (row.canReply) add(MenuAction("Responder", R.drawable.ic_arrow_undo_outline) { actions.reply(row) })
            if (row.content is BubbleContent.Text) add(MenuAction("Copiar", R.drawable.ic_copy_outline) { actions.copy(row) })
            if (row.canEdit) add(MenuAction("Editar", R.drawable.ic_pencil_outline) { actions.edit(row) })
            if (row.canDelete) add(MenuAction("Apagar", R.drawable.ic_trash_outline, destructive = true) { actions.delete(row) })
        }
    }
    val screenWidth = LocalWindowInfo.current.containerSize.width.toFloat()
    val statusBar = WindowInsets.statusBars.getTop(density).toFloat()
    val position = remember(bounds, screenWidth, statusBar) { menuPosition(bounds, screenWidth, statusBar, items.isNotEmpty(), density) }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = null, indication = null, onClick = onClose)
                .semantics { contentDescription = "Fechar menu da mensagem" },
        )
        Column(
            modifier = Modifier
                .offset { position }
                .graphicsLayer {
                    alpha = opacity.value
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .width(MenuWidth),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(RowHeight)
                    .shadow(8.dp, CircleShape)
                    .background(colors.card, CircleShape)
                    .border(1.dp, colors.border, CircleShape)
                    .padding(horizontal = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for ((emoji, name) in quickEmojis) {
                    PressableTint(
                        onClick = {
                            vibrateLightly(context)
                            onEmoji(emoji)
                        },
                        label = "Reagir com $name",
                        modifier = Modifier.size(40.dp),
                        shape = CircleShape,
                    ) {
                        CompactFontScale { Label(emoji, emojiStyle, colors.foreground, Modifier.clearAndSetSemantics {}, maxLines = 1) }
                    }
                }
            }
            if (items.isNotEmpty()) MenuActions(items, onClose)
        }
    }
}

@Composable
private fun MenuActions(items: List<MenuAction>, onClose: () -> Unit) {
    val colors = Theme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(6.dp, actionsShape)
            .background(colors.card, actionsShape)
            .border(1.dp, colors.border, actionsShape)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (item in items) {
            PressableTint(
                onClick = {
                    onClose()
                    item.onClick()
                },
                label = item.label,
                modifier = Modifier.weight(1f),
                shape = actionShape,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val color = if (item.destructive) colors.destructive else colors.foreground
                    Icon(item.icon, 20.dp, color)
                    CompactFontScale { Label(item.label, actionStyle, color, Modifier.clearAndSetSemantics {}) }
                }
            }
        }
    }
}

@Composable
fun ReactionsDialog(
    row: ConversationRow.Bubble?,
    memberId: String,
    nameOf: (String) -> String,
    onRemove: (messageId: String) -> Unit,
    onClose: () -> Unit,
) {
    val latest = remember { arrayOfNulls<ConversationRow.Bubble>(1) }
    if (row != null) latest[0] = row
    Overlay(visible = row != null, onBack = onClose, backdropLabel = "Fechar reações") {
        val shown = latest[0] ?: return@Overlay
        val colors = Theme.colors
        val own = shown.reactions.firstOrNull { it.userId == memberId }
        val entries = listOfNotNull(own) + shown.reactions.filter { it !== own }
        Column(
            modifier = Modifier
                .padding(32.dp)
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .shadow(10.dp, dialogShape)
                .background(colors.card, dialogShape)
                .pointerInput(Unit) {}
                .padding(20.dp),
        ) {
            val total = entries.size
            Label(
                "$total reaç${if (total == 1) "ão" else "ões"}",
                dialogTitleStyle,
                colors.foreground,
                Modifier.fillMaxWidth().padding(bottom = 16.dp).semantics { heading() },
            )
            ReactionTotals(shown.chips.sortedByDescending { it.count })
            Box(Modifier.fillMaxWidth().padding(bottom = 20.dp).height(1.dp).background(colors.border))
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                entries.forEachIndexed { index, entry ->
                    if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
                    ReactionEntry(entry, if (entry === own) "Você" else nameOf(entry.userId), entry === own) {
                        onRemove(shown.messageId)
                        onClose()
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionTotals(chips: List<ReactionChip>) {
    val colors = Theme.colors
    val highest = chips.maxOfOrNull { it.count } ?: return
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (chip in chips) {
            Column(
                modifier = Modifier.width(IntrinsicSize.Max).clearAndSetSemantics { contentDescription = "${chip.emoji} ${chip.count}" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Label(chip.emoji, barEmojiStyle, colors.foreground)
                val share = maxOf(0.2f, chip.count.toFloat() / highest)
                Box(Modifier.widthIn(min = 8.dp).fillMaxWidth(share).height(4.dp).background(colors.primary, CircleShape))
                Label(chip.count.toString(), barCountStyle, colors.mutedForeground)
            }
        }
    }
}

@Composable
private fun ReactionEntry(entry: Reaction, name: String, own: Boolean, onRemove: () -> Unit) {
    val colors = Theme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(entry.emoji, entryEmojiStyle, colors.foreground)
        Label(name, entryNameStyle, colors.foreground, Modifier.weight(1f))
        if (own) {
            PressableTint(onRemove, "Remover sua reação ${entry.emoji}", Modifier, removeShape) {
                Label("Toque para remover", removeStyle, colors.destructive, Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
    }
}
