package com.archieapps.chatapp.ui.photo

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.core.media.Extent
import com.archieapps.chatapp.core.media.fitInside
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val MAX_SCALE = 5f
private const val SMALLEST_SCALE = 0.8f
private const val DOUBLE_TAP_SCALE = 2.5f
private const val ZOOM_EPSILON = 0.01f
private const val SWIPE_SHARE = 0.2f
private const val EDGE_RESISTANCE = 0.3f
private const val PAGE_MILLIS = 220
private const val SETTLE_MILLIS = 300
private const val TAP_MILLIS = 500L
private const val ZOOM_STIFFNESS = 225f

private val PageGap = 16.dp
private val PanSlop = 8.dp
private val SwipeSpeed = 600.dp

private val QuadInOut = Easing { if (it < 0.5f) 2 * it * it else 1 - (2 - 2 * it) * (2 - 2 * it) / 2 }

private class PagerPhotos(val index: Int, val count: Int, val ratio: Float)

private class PagerState(private val scope: CoroutineScope, private val density: Density) {
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var offset by mutableFloatStateOf(0f)

    private var photos = PagerPhotos(0, 0, 0f)
    private var shownId: String? = null
    var onIndex: (Int) -> Unit = {}
    private var zooming: Job? = null
    private var paging: Job? = null
    private var destination = 0

    val zoomed: Boolean get() = scale > 1f + ZOOM_EPSILON

    fun stride(width: Int): Float = width + with(density) { PageGap.toPx() }

    fun hold(width: Int) {
        zooming?.cancel()
        paging?.cancel()
        arrive(width)
    }

    fun show(photo: ViewerPhoto, among: PagerPhotos) {
        photos = among
        if (shownId == photo.messageId) return
        shownId = photo.messageId
        zooming?.cancel()
        scale = 1f
        pan = Offset.Zero
    }

    fun clearZoom() = zoomTo(1f, Offset.Zero, tween(SETTLE_MILLIS, easing = QuadInOut))

    fun settle(size: IntSize) = zoomTo(scale, limited(pan, scale, size), tween(SETTLE_MILLIS, easing = QuadInOut))

    fun zoomAt(point: Offset, size: IntSize) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val target = limited((center - point) * (DOUBLE_TAP_SCALE - 1), DOUBLE_TAP_SCALE, size)
        zoomTo(DOUBLE_TAP_SCALE, target, spring(stiffness = ZOOM_STIFFNESS))
    }

    fun drag(distance: Float) {
        val blocked = (photos.index == 0 && distance > 0) || (photos.index == photos.count - 1 && distance < 0)
        offset = if (blocked) distance * EDGE_RESISTANCE else distance
    }

    fun drop(distance: Float, speed: Float, width: Int) {
        val far = width * SWIPE_SHARE
        val fast = with(density) { SwipeSpeed.toPx() }
        val step = when {
            (distance < -far || speed < -fast) && photos.index < photos.count - 1 -> 1
            (distance > far || speed > fast) && photos.index > 0 -> -1
            else -> 0
        }
        destination = step
        paging = scope.launch {
            animate(offset, -step * stride(width), animationSpec = tween(PAGE_MILLIS, easing = QuadInOut)) { value, _ -> offset = value }
            arrive(width)
        }
    }

    private fun arrive(width: Int) {
        val step = destination
        if (step == 0) return
        destination = 0
        offset += step * stride(width)
        onIndex(photos.index + step)
    }

    private fun zoomTo(targetScale: Float, targetPan: Offset, spec: AnimationSpec<Float>) {
        zooming?.cancel()
        val fromScale = scale
        val fromPan = pan
        zooming = scope.launch {
            animate(0f, 1f, animationSpec = spec) { progress, _ ->
                scale = fromScale + (targetScale - fromScale) * progress
                pan = fromPan + (targetPan - fromPan) * progress
            }
        }
    }

    private fun limited(value: Offset, scale: Float, size: IntSize): Offset {
        val room = Extent(size.width.toFloat(), size.height.toFloat())
        val shown = if (photos.ratio > 0) fitInside(Extent(photos.ratio, 1f), room) else fitInside(room, room)
        val x = maxOf(0f, (shown.width * scale - room.width) / 2)
        val y = maxOf(0f, (shown.height * scale - room.height) / 2)
        return Offset(value.x.coerceIn(-x, x), value.y.coerceIn(-y, y))
    }
}

@Composable
fun PhotoPager(
    photos: List<ViewerPhoto>,
    index: Int,
    onIndex: (Int) -> Unit,
    onTap: () -> Unit,
    page: @Composable (ViewerPhoto) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val state = remember(density) { PagerState(scope, density) }
    val current = photos[index]
    val tap by rememberUpdatedState(onTap)
    state.show(current, PagerPhotos(index, photos.size, current.ratio))
    state.onIndex = onIndex
    Box(
        Modifier.fillMaxSize().clipToBounds().pointerInput(state) { detectPaging(state) { tap() } },
    ) {
        for (position in maxOf(0, index - 1)..minOf(photos.lastIndex, index + 1)) {
            val photo = photos[position]
            key(photo.messageId) {
                Box(
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        translationX = (position - index) * state.stride(size.width.toInt()) + state.offset
                        if (position == index) {
                            translationX += state.pan.x
                            translationY = state.pan.y
                            scaleX = state.scale
                            scaleY = state.scale
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    page(photo)
                }
            }
        }
    }
}

private suspend fun PointerInputScope.detectPaging(state: PagerState, onTap: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    state.hold(size.width)
    val tracker = VelocityTracker()
    tracker.addPosition(down.uptimeMillis, down.position)
    var travelled = Offset.Zero
    var paged = state.offset
    var panning = false
    var pinching = false
    var fingers = 1
    var event: PointerEvent
    do {
        event = awaitPointerEvent()
        val pressed = event.changes.count { it.pressed }
        if (pressed == 0) break
        val moved = event.calculatePan()
        travelled += moved
        if (pressed > 1) {
            pinching = true
            state.scale = (state.scale * event.calculateZoom()).coerceIn(SMALLEST_SCALE, MAX_SCALE)
        }
        if (!panning && travelled.getDistance() > PanSlop.toPx()) panning = true
        if (panning) {
            if (state.zoomed) {
                state.pan += moved
            } else if (pressed == 1 && !pinching) {
                paged += moved.x
                state.drag(paged)
            }
        }
        if (fingers != pressed) tracker.resetTracking()
        fingers = pressed
        tracker.addPosition(event.changes.first().uptimeMillis, event.calculateCentroid(useCurrent = true))
        event.changes.forEach { if (it.positionChanged()) it.consume() }
    } while (true)
    when {
        pinching || (panning && state.zoomed) -> {
            if (state.zoomed) state.settle(size) else state.clearZoom()
            if (state.offset != 0f) state.drop(0f, 0f, size.width)
        }
        panning || state.offset != 0f -> state.drop(paged, tracker.calculateVelocity().x, size.width)
        event.changes.first().uptimeMillis - down.uptimeMillis < TAP_MILLIS -> {
            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
            if (second == null) {
                if (state.zoomed) state.settle(size)
                onTap()
                return@awaitEachGesture
            }
            second.consume()
            if (state.zoomed) state.clearZoom() else state.zoomAt(second.position, size)
            do {
                val next = awaitPointerEvent()
                next.changes.forEach { it.consume() }
            } while (next.changes.any { it.pressed })
        }
        state.zoomed -> state.settle(size)
    }
}
