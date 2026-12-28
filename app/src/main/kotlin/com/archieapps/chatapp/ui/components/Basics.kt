package com.archieapps.chatapp.ui.components

import android.view.ContextThemeWrapper
import android.widget.ProgressBar
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.viewinterop.AndroidView
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.inWholePixels
import android.content.res.ColorStateList

private const val ICON_HEIGHT_RATIO = 525f / 512f

@Composable
fun Label(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.inWholePixels(),
        maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        color = { color },
    )
}

@Composable
fun Icon(@DrawableRes id: Int, size: Dp, color: Color, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id),
        contentDescription = null,
        modifier = modifier.size(size, size * ICON_HEIGHT_RATIO),
        colorFilter = remember(color) { ColorFilter.tint(color) },
    )
}

@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    decoration: Modifier = Modifier,
    enabled: Boolean = true,
    label: String? = null,
    role: Role = Role.Button,
    pressedAlpha: Float = 0.72f,
    disabledAlpha: Float = pressedAlpha,
    pressedScale: Float = 1f,
    contentAlignment: Alignment = Alignment.Center,
    interactions: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable BoxScope.() -> Unit,
) {
    val pressed by interactions.collectIsPressedAsState()
    Box(
        modifier = modifier
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = if (!enabled) disabledAlpha else if (pressed) pressedAlpha else 1f
                val scale = if (pressed) pressedScale else 1f
                scaleX = scale
                scaleY = scale
            }
            .then(decoration)
            .clickable(interactions, indication = null, enabled = enabled, role = role, onClick = onClick)
            .semantics { if (label != null) contentDescription = label },
        contentAlignment = contentAlignment,
        content = content,
    )
}

@Composable
fun Spinner(color: Color, modifier: Modifier = Modifier, large: Boolean = false) {
    val tint = color.toArgb()
    AndroidView(
        factory = {
            val style = if (large) android.R.attr.progressBarStyleLarge else android.R.attr.progressBarStyleSmall
            ProgressBar(ContextThemeWrapper(it, android.R.style.Theme_Material_Light), null, style).apply { isIndeterminate = true }
        },
        update = { it.indeterminateTintList = ColorStateList.valueOf(tint) },
        modifier = modifier.size(if (large) 36.dp else 20.dp),
    )
}

@Composable
fun Screen(
    background: Color = Theme.colors.background,
    padTop: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .then(if (padTop) Modifier.statusBarsPadding() else Modifier)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
        content = content,
    )
}

fun Modifier.bottomHairline(color: Color): Modifier = drawBehind {
    drawRect(color, Offset(0f, size.height - 1f), Size(size.width, 1f))
}.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.offset(vertical = -1))
    layout(placeable.width, constraints.constrainHeight(placeable.height + 1)) { placeable.place(0, 0) }
}
