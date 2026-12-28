package com.archieapps.chatapp.ui.components

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val labelStyle = textStyle(16)
private val menuShape = RoundedCornerShape(20.dp)

class MenuItem(val label: String, @param:DrawableRes val icon: Int, val destructive: Boolean = false, val onClick: () -> Unit)

@Composable
fun OverflowMenu(visible: Boolean, top: Dp, items: List<MenuItem>, onClose: () -> Unit) {
    if (!visible) return
    val colors = Theme.colors
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 0.668f, stiffness = 457f)) }
    BackHandler(onBack = onClose)
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = null, indication = null, onClick = onClose)
            .semantics { contentDescription = "Fechar menu" },
    ) {
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = top, end = 8.dp)
                .graphicsLayer {
                    alpha = progress.value.coerceIn(0f, 1f)
                    scaleX = 0.9f + 0.1f * progress.value
                    scaleY = scaleX
                }
                .shadow(10.dp, menuShape)
                .background(colors.muted, menuShape)
                .width(IntrinsicSize.Max)
                .widthIn(min = 230.dp)
                .padding(vertical = 8.dp),
        ) {
            items.forEach { item ->
                MenuRow(item) {
                    onClose()
                    item.onClick()
                }
            }
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, onClick: () -> Unit) {
    val colors = Theme.colors
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) colors.border else Color.Transparent)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(item.icon, 22.dp, if (item.destructive) colors.destructive else colors.mutedForeground)
        CompactFontScale { Label(item.label, labelStyle, if (item.destructive) colors.destructive else colors.foreground) }
    }
}
