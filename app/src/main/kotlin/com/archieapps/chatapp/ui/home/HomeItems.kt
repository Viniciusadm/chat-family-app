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
import androidx.compose.ui.unit.em
import com.archieapps.chatapp.data.messages.SearchSnippet
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.inWholePixels
import com.archieapps.chatapp.ui.theme.memberTone
import com.archieapps.chatapp.ui.theme.textStyle

private val nameStyle = textStyle(17, FontWeight.SemiBold)
private val unreadNameStyle = textStyle(17, FontWeight.Bold)
private val previewStyle = textStyle(15)
private val unreadPreviewStyle = textStyle(15, FontWeight.SemiBold)
private val timeStyle = textStyle(13)
private val unreadTimeStyle = textStyle(13, FontWeight.Bold)
private val countStyle = textStyle(13, FontWeight.Bold)
private val deletedStyle = textStyle(12, FontWeight.SemiBold)
private val badgeShape = RoundedCornerShape(12.dp)
private val rowShape = RoundedCornerShape(20.dp)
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
            .padding(horizontal = 8.dp)
            .background(if (pressed) colors.muted else Color.Transparent, rowShape)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(padding).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = verticalAlignment,
            content = content,
        )
    }
}

@Composable
fun ChatRow(row: ChatRowState, onClick: () -> Unit) {
    val colors = Theme.colors
    val unread = row.unreadCount > 0
    ListRow(
        onClick = onClick,
        description = remember(row) { row.description },
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Avatar(row.avatarName, row.photoUrl, 56.dp, row.icon)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(row.name, if (unread) unreadNameStyle else nameStyle, colors.foreground, Modifier.weight(1f), maxLines = 1)
                if (row.deleted) DeletedBadge()
                if (row.time != null) Label(row.time, if (unread) unreadTimeStyle else timeStyle, if (unread) colors.primary else colors.timestamp)
            }
            if (row.preview != null || unread) {
                Row(
                    modifier = Modifier.padding(top = 2.dp).heightIn(min = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (row.preview == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        Label(
                            row.preview,
                            if (unread) unreadPreviewStyle else previewStyle,
                            if (unread) colors.foreground else colors.mutedForeground,
                            Modifier.weight(1f),
                            maxLines = 1,
                        )
                    }
                    if (unread) UnreadBadge(row.unreadCount)
                }
            }
        }
    }
}

@Composable
private fun DeletedBadge() {
    val colors = Theme.colors
    Box(Modifier.background(colors.muted, badgeShape).padding(horizontal = 8.dp, vertical = 2.dp)) {
        CompactFontScale { Label("Excluído", deletedStyle, colors.mutedForeground) }
    }
}

@Composable
private fun UnreadBadge(count: Int) {
    val colors = Theme.colors
    Box(
        modifier = Modifier
            .height(24.dp)
            .widthIn(min = 24.dp)
            .background(colors.action, CircleShape)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompactFontScale { Label(if (count > 99) "99+" else "$count", countStyle, colors.actionForeground, maxLines = 1) }
    }
}

@Composable
fun SearchRow(row: SearchRowState, onClick: () -> Unit) {
    val colors = Theme.colors
    ListRow(
        onClick = onClick,
        description = "Resultado em ${row.chatName}: ${row.snippet.text}",
        padding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(if (row.mine) colors.primary else memberTone(row.sender ?: row.chatName).text, railShape))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(row.chatName, nameStyle, colors.foreground, Modifier.weight(1f), maxLines = 1)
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
