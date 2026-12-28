package com.archieapps.chatapp.core.media

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

data class Area(val x: Float, val y: Float, val width: Float, val height: Float) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height

    companion object {
        val Full = Area(0f, 0f, 1f, 1f)
    }
}

data class Extent(val width: Float, val height: Float)

data class PixelCrop(val x: Int, val y: Int, val width: Int, val height: Int)

data class ImageEdits(val rotation: Int = 0, val flipped: Boolean = false, val crop: Area = Area.Full) {
    val isEmpty: Boolean get() = rotation == 0 && !flipped && crop.isFull
}

enum class CropHandle(val horizontal: Int, val vertical: Int) {
    TOP_LEFT(-1, -1),
    TOP_RIGHT(1, -1),
    BOTTOM_RIGHT(1, 1),
    BOTTOM_LEFT(-1, 1),
    TOP(0, -1),
    RIGHT(1, 0),
    BOTTOM(0, 1),
    LEFT(-1, 0);

    val isCorner: Boolean get() = horizontal != 0 && vertical != 0
}

private const val FULL_CROP_TOLERANCE = 0.005f

val Area.isFull: Boolean
    get() = x <= FULL_CROP_TOLERANCE && y <= FULL_CROP_TOLERANCE &&
        right >= 1 - FULL_CROP_TOLERANCE && bottom >= 1 - FULL_CROP_TOLERANCE

fun rotateClockwiseOnScreen(rotation: Int, flipped: Boolean): Int = (rotation + if (flipped) 270 else 90) % 360

fun Extent.rotated(rotation: Int): Extent = if (rotation % 180 == 0) this else Extent(height, width)

fun fitInside(content: Extent, box: Extent): Area {
    if (content.width <= 0 || content.height <= 0) return Area(0f, 0f, box.width, box.height)
    val scale = minOf(box.width / content.width, box.height / content.height)
    val width = content.width * scale
    val height = content.height * scale
    return Area((box.width - width) / 2, (box.height - height) / 2, width, height)
}

fun moveCrop(start: Area, dx: Float, dy: Float, bounds: Extent): Area = start.copy(
    x = clamp(start.x + dx, 0f, bounds.width - start.width),
    y = clamp(start.y + dy, 0f, bounds.height - start.height),
)

fun resizeCrop(start: Area, handle: CropHandle, dx: Float, dy: Float, bounds: Extent, minSize: Float, aspect: Float?): Area {
    if (aspect == null) {
        val left = if (handle.horizontal < 0) clamp(start.x + dx, 0f, start.right - minSize) else start.x
        val right = if (handle.horizontal > 0) clamp(start.right + dx, start.x + minSize, bounds.width) else start.right
        val top = if (handle.vertical < 0) clamp(start.y + dy, 0f, start.bottom - minSize) else start.y
        val bottom = if (handle.vertical > 0) clamp(start.bottom + dy, start.y + minSize, bounds.height) else start.bottom
        return Area(left, top, right - left, bottom - top)
    }
    val movesRight = handle.horizontal > 0
    val movesBottom = handle.vertical > 0
    val widthFromX = start.width + if (movesRight) dx else -dx
    val widthFromY = (start.height + if (movesBottom) dy else -dy) * aspect
    val wanted = if (abs(widthFromX - start.width) >= abs(widthFromY - start.width)) widthFromX else widthFromY
    val roomX = if (movesRight) bounds.width - start.x else start.right
    val roomY = (if (movesBottom) bounds.height - start.y else start.bottom) * aspect
    val width = clamp(wanted, maxOf(minSize, minSize * aspect), minOf(roomX, roomY))
    val height = width / aspect
    return Area(
        x = if (movesRight) start.x else start.right - width,
        y = if (movesBottom) start.y else start.bottom - height,
        width = width,
        height = height,
    )
}

fun centeredCrop(bounds: Extent, aspect: Float?): Area {
    if (aspect == null) return Area(0f, 0f, bounds.width, bounds.height)
    val width = minOf(bounds.width, bounds.height * aspect)
    val height = width / aspect
    return Area((bounds.width - width) / 2, (bounds.height - height) / 2, width, height)
}

fun Area.normalized(bounds: Extent) = Area(x / bounds.width, y / bounds.height, width / bounds.width, height / bounds.height)

fun Area.scaledTo(bounds: Extent) = Area(x * bounds.width, y * bounds.height, width * bounds.width, height * bounds.height)

fun Area.rotatedClockwise() = Area(1 - bottom, x, height, width)

fun Area.flippedHorizontally() = copy(x = 1 - right)

fun Area.toPixels(width: Int, height: Int): PixelCrop {
    val left = (x * width).roundToInt().coerceIn(0, width - 1)
    val top = (y * height).roundToInt().coerceIn(0, height - 1)
    return PixelCrop(
        x = left,
        y = top,
        width = (this.width * width).roundToInt().coerceIn(1, width - left),
        height = (this.height * height).roundToInt().coerceIn(1, height - top),
    )
}

fun decodeSide(source: Extent, edits: ImageEdits, maxSide: Int, limit: Int): Int {
    val turned = source.rotated(edits.rotation)
    val cropped = maxOf(turned.width * edits.crop.width, turned.height * edits.crop.height)
    val longest = maxOf(source.width, source.height)
    val scale = minOf(1f, maxSide / maxOf(1f, cropped))
    return ceil(longest * scale).toInt().coerceIn(1, limit)
}

private fun clamp(value: Float, min: Float, max: Float): Float = minOf(max, maxOf(min, value))
