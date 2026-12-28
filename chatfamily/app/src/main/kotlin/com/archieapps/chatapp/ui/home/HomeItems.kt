package com.archieapps.chatapp.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.archieapps.chatapp.data.messages.SearchSnippet
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.bottomHairline
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.inWholePixels
import com.archieapps.chatapp.ui.theme.textStyle

private val nameStyle = textStyle(16, FontWeight.SemiBold)
private val previewStyle = textStyle(14)
private val timeStyle = textStyle(12)
private val countStyle = textStyle(12, FontWeight.Bold)
private val deletedStyle = textStyle(11, FontWeight.SemiBold, letterSpacing = 0.4.sp)
private val resultNameStyle = textStyle(15, FontWeight.SemiBold)
private val badgeShape = RoundedCornerShape(12.dp)
private val railShape = RoundedCornerShape(2.dp)

@Composable
private fun ListRow(
    onClick: () -> Unit,
    description: String,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = Theme.colors
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Box(
        modifier
            .fillMaxWidth()
            .background(if (pressed) colors.muted else Color.Transparent)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .bottomHairline(colors.border),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(padding).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = verticalAlignment,
            content = content,
        )
    }
}

@Composable
fun ChatRow(row: ChatRowState, onClick: () -> Unit) {
    val colors = Theme.colors
    ListRow(
        onClick = onClick,
        description = remember(row) { row.description },
        padding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        modifier = if (row.deleted) Modifier.alpha(0.7f) else Modifier,
    ) {
        Avatar(row.avatarName, row.photoUrl, 48.dp, row.icon)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(row.name, nameStyle, colors.foreground, Modifier.weight(1f), maxLines = 1)
                if (row.deleted) DeletedBadge()
                if (row.time != null) Label(row.time, timeStyle, colors.timestamp)
            }
            if (row.preview != null || row.unreadCount > 0) {
                Row(
                    modifier = Modifier.padding(top = 4.dp).heightIn(min = 22.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (row.preview == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        Label(row.preview, previewStyle, colors.mutedForeground, Modifier.weight(1f), maxLines = 1)
                    }
                    if (row.unreadCount > 0) UnreadBadge(row.unreadCount)
                }
            }
        }
    }
}

@Composable
private fun DeletedBadge() {
    val colors = Theme.colors
    Box(Modifier.background(colors.muted, badgeShape).padding(horizontal = 8.dp, vertical = 2.dp)) {
        CompactFontScale { Label("EXCLUÍDO", deletedStyle, colors.mutedForeground) }
    }
}

@Composable
private fun UnreadBadge(count: Int) {
    val colors = Theme.colors
    Box(
        modifier = Modifier
            .height(22.dp)
            .widthIn(min = 22.dp)
            .background(colors.primary, CircleShape)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompactFontScale { Label(if (count > 99) "99+" else "$count", countStyle, colors.primaryForeground, maxLines = 1) }
    }
}

@Composable
fun SearchRow(row: SearchRowState, onClick: () -> Unit) {
    val colors = Theme.colors
    ListRow(
        onClick = onClick,
        description = "Resultado em ${row.chatName}: ${row.snippet.text}",
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (row.mine) colors.primary else colors.border, railShape))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(row.chatName, resultNameStyle, colors.foreground, Modifier.weight(1f), maxLines = 1)
                Label(row.time, timeStyle, colors.timestamp)
            }
            if (row.sender != null) {
                Label(row.sender, timeStyle, colors.mutedForeground, Modifier.padding(top = 2.dp), maxLines = 1)
            }
            Snippet(row.snippet)
        }
    }
}

@Composable
private fun Snippet(snippet: SearchSnippet) {
    val colors = Theme.colors
    val text = remember(snippet, colors) {
        val match = SpanStyle(background = colors.primaryTintStrong, fontWeight = FontWeight.Bold)
        buildAnnotatedString {
            append(snippet.text)
            for (range in snippet.ranges) addStyle(match, range.first, range.last + 1)
        }
    }
    BasicText(
        text = text,
        modifier = Modifier.padding(top = 4.dp),
        style = previewStyle.inWholePixels(),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        color = { colors.foreground },
    )
}
