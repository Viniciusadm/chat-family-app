package com.archieapps.chatapp.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

private const val MAX_COMPACT_SCALE = 1.3f

private val LocalMaxFontScale = staticCompositionLocalOf { Float.MAX_VALUE }

private val lineBreak = LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Normal, LineBreak.WordBreak.Default)
private val centeredLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

fun textStyle(
    size: Int,
    weight: FontWeight = FontWeight.Normal,
    lineHeight: Int? = null,
    align: TextAlign = TextAlign.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
) = TextStyle(
    fontSize = size.sp,
    fontWeight = weight,
    textAlign = align,
    letterSpacing = letterSpacing,
    lineHeight = lineHeight?.sp ?: TextUnit.Unspecified,
    lineHeightStyle = if (lineHeight == null) null else centeredLines,
    lineBreak = lineBreak,
    platformStyle = PlatformTextStyle(includeFontPadding = lineHeight == null),
)

@Composable
fun TextStyle.inWholePixels(): TextStyle {
    val density = LocalDensity.current
    val maxScale = LocalMaxFontScale.current
    return remember(this, density, maxScale) {
        with(density) {
            val size = ceil(minOf(fontSize.toPx(), fontSize.value * maxScale * this.density))
            copy(
                fontSize = size.toSp(),
                lineHeight = if (lineHeight.isSp) (ceil(lineHeight.toPx()) / size).em else lineHeight,
            )
        }
    }
}

@Composable
fun CompactFontScale(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalMaxFontScale provides MAX_COMPACT_SCALE, content = content)
