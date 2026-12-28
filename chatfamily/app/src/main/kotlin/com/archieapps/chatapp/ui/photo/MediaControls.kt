package com.archieapps.chatapp.ui.photo

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.core.media.Area
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.textStyle

val OverMediaBar = Color(0f, 0f, 0f, 0.55f)
val OverMediaMuted = Color(1f, 1f, 1f, 0.72f)
val OverMediaPressed = Color(1f, 1f, 1f, 0.14f)
val OverMediaSurface = Color(40, 40, 40, 235)

private val textButtonStyle = textStyle(16)
private val strongTextButtonStyle = textStyle(16, FontWeight.SemiBold)

@Composable
fun MediaIconButton(@DrawableRes icon: Int, label: String, size: Dp = 44.dp, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .size(size)
            .background(if (pressed) OverMediaPressed else Color.Transparent, CircleShape)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, 24.dp, Color.White)
    }
}

@Composable
fun MediaTextButton(text: String, label: String, strong: Boolean = false, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .background(if (pressed) OverMediaPressed else Color.Transparent, CircleShape)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .heightIn(min = 44.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompactFontScale { Label(text, if (strong) strongTextButtonStyle else textButtonStyle, Color.White, maxLines = 1) }
    }
}

fun DrawScope.drawTurned(image: ImageBitmap, edits: ImageEdits, area: Area) {
    val upright = edits.rotation % 180 == 0
    val width = if (upright) area.width else area.height
    val height = if (upright) area.height else area.width
    withTransform({
        translate(area.x + area.width / 2, area.y + area.height / 2)
        if (edits.flipped) scale(-1f, 1f, Offset.Zero)
        rotate(edits.rotation.toFloat(), Offset.Zero)
        scale(width / image.width, height / image.height, Offset.Zero)
        translate(-image.width / 2f, -image.height / 2f)
    }) {
        drawImage(image, filterQuality = FilterQuality.Medium)
    }
}
