package com.archieapps.chatapp.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.ui.theme.CardShape
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.ControlShape
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val sectionStyle = textStyle(15, FontWeight.Bold)
private val titleStyle = textStyle(16, FontWeight.SemiBold, lineHeight = 22)
private val subtitleStyle = textStyle(14, lineHeight = 19)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Label(text, sectionStyle, Theme.colors.mutedForeground, modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() })

@Composable
fun CardGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(CardShape).background(Theme.colors.card).padding(vertical = 6.dp), content = content)

@Composable
fun GroupRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    destructive: Boolean = false,
    enabled: Boolean = true,
    label: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    leading: @Composable () -> Unit,
) {
    val colors = Theme.colors
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val content: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            leading()
            Column(Modifier.weight(1f)) {
                Label(title, titleStyle, if (destructive) colors.destructive else colors.foreground)
                if (subtitle != null) Label(subtitle, subtitleStyle, colors.mutedForeground, Modifier.padding(top = 1.dp))
            }
            trailing()
        }
    }
    if (onClick == null) {
        Box(modifier.semantics(mergeDescendants = true) {}) { content() }
    } else {
        Pressable(
            onClick = onClick,
            modifier = modifier,
            decoration = Modifier.background(if (pressed) colors.muted else Color.Transparent),
            enabled = enabled,
            label = label,
            pressedAlpha = 1f,
            disabledAlpha = 1f,
            interactions = interactions,
        ) { content() }
    }
}

@Composable
fun RowIcon(@DrawableRes icon: Int, destructive: Boolean = false) {
    val colors = Theme.colors
    Box(Modifier.size(44.dp).background(colors.muted, CircleShape), Alignment.Center) {
        Icon(icon, 22.dp, if (destructive) colors.destructive else colors.primary)
    }
}

@Composable
fun <T> Segments(options: List<T>, chosen: T, text: (T) -> String, role: Role, modifier: Modifier = Modifier, enabled: Boolean = true, onSelect: (T) -> Unit) {
    val colors = Theme.colors
    Row(modifier.fillMaxWidth().background(colors.muted, ControlShape).padding(4.dp).selectableGroup()) {
        for (option in options) {
            val current = option == chosen
            Pressable(
                onClick = { onSelect(option) },
                modifier = Modifier.weight(1f),
                decoration = Modifier
                    .background(if (current) colors.action else Color.Transparent, segmentShape)
                    .heightIn(min = 44.dp)
                    .semantics { selected = current },
                enabled = enabled,
                role = role,
                pressedAlpha = 0.85f,
                disabledAlpha = 1f,
            ) {
                CompactFontScale {
                    Label(text(option), sectionStyle, if (current) colors.actionForeground else colors.mutedForeground, maxLines = 1)
                }
            }
        }
    }
}

private val segmentShape = RoundedCornerShape(12.dp)
