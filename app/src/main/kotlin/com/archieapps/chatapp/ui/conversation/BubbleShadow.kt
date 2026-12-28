package com.archieapps.chatapp.ui.conversation

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val OPACITY = 0.1f
private const val OUTER_REACH = 3.2f
private const val INNER_REACH = 0.7f
private const val DROP = 1f

@Immutable
class BubbleShadow(density: Float, radius: Float, tailRadius: Float, tailAtEnd: Boolean) {
    private val margin = ceil((OUTER_REACH + DROP) * density).toInt()
    private val corner = ceil(radius * density).toInt()
    private val slice = margin + corner
    private val image = render(density, radius * density, tailRadius * density, tailAtEnd)

    fun draw(scope: DrawScope) {
        val width = scope.size.width.roundToInt()
        val height = scope.size.height.roundToInt()
        val columns = intArrayOf(-margin, corner, width - corner, width + margin)
        val rows = intArrayOf(-margin, corner, height - corner, height + margin)
        for (row in 0..2) {
            for (column in 0..2) {
                if (row == 1 && column == 1) continue
                scope.drawImage(
                    image = image,
                    srcOffset = IntOffset(sourceStart(column), sourceStart(row)),
                    srcSize = IntSize(sourceLength(column), sourceLength(row)),
                    dstOffset = IntOffset(columns[column], rows[row]),
                    dstSize = IntSize(columns[column + 1] - columns[column], rows[row + 1] - rows[row]),
                    filterQuality = FilterQuality.None,
                )
            }
        }
    }

    private fun sourceStart(index: Int) = if (index == 0) 0 else slice + index - 1

    private fun sourceLength(index: Int) = if (index == 1) 1 else slice

    private fun render(density: Float, radius: Float, tailRadius: Float, tailAtEnd: Boolean): ImageBitmap {
        val side = slice * 2 + 1
        val half = corner + 0.5f
        val pixels = IntArray(side * side) { index ->
            val x = index % side - slice.toFloat()
            val y = index / side - slice - DROP * density
            val tail = y > 0 && (x > 0) == tailAtEnd
            val distance = distanceToEdge(x, y, half, if (tail) tailRadius else radius) / density
            val strength = ((OUTER_REACH - distance) / (OUTER_REACH + INNER_REACH)).coerceIn(0f, 1f)
            (strength * strength * OPACITY * 255).roundToInt() shl 24
        }
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private fun distanceToEdge(x: Float, y: Float, half: Float, radius: Float): Float {
        val dx = abs(x) - half + radius
        val dy = abs(y) - half + radius
        return hypot(max(dx, 0f), max(dy, 0f)) + min(max(dx, dy), 0f) - radius
    }
}

@Immutable
class BubbleShadows(density: Float) {
    private val mine = BubbleShadow(density, BUBBLE_RADIUS, TAIL_RADIUS, tailAtEnd = true)
    private val other = BubbleShadow(density, BUBBLE_RADIUS, TAIL_RADIUS, tailAtEnd = false)
    private val plain = BubbleShadow(density, BUBBLE_RADIUS, BUBBLE_RADIUS, tailAtEnd = false)

    fun of(mine: Boolean, tail: Boolean): BubbleShadow = if (!tail) plain else if (mine) this.mine else other
}
