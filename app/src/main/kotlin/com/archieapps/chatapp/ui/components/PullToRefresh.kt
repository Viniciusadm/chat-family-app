package com.archieapps.chatapp.ui.components

import android.widget.ImageView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.swiperefreshlayout.widget.CircularProgressDrawable
import com.archieapps.chatapp.ui.theme.Theme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

private const val DRAG_RATE = 0.5f
private const val MAX_PROGRESS = 0.8f
private const val IDLE_ALPHA = 76
private const val FULL_ALPHA = 255
private const val MOVE_MILLIS = 200
private const val HIDE_MILLIS = 150

private val circleSize = 40.dp
private val pullDistance = 64.dp
private val Decelerate = Easing { 1 - (1 - it) * (1 - it) }

private class PullState(private val distance: Float, private val scope: CoroutineScope) : NestedScrollConnection {
    var enabled = true
    var onRefresh: () -> Unit = {}
    val offset = Animatable(0f)
    val scale = Animatable(1f)
    var pulled by mutableFloatStateOf(0f)
        private set
    var released by mutableStateOf(false)
        private set

    private var dragged = 0f

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || dragged <= 0 || available.y >= 0) return Offset.Zero
        val consumed = maxOf(available.y, -dragged)
        drag(consumed)
        return Offset(0f, consumed)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || !enabled || released || available.y <= 0) return Offset.Zero
        drag(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (dragged <= 0) return Velocity.Zero
        dragged = 0f
        if (pulled > 1) {
            released = true
            onRefresh()
        } else {
            scope.launch {
                offset.animateTo(0f, tween(MOVE_MILLIS, easing = Decelerate))
                pulled = 0f
            }
        }
        return Velocity(0f, available.y)
    }

    suspend fun settle(refreshing: Boolean) {
        if (refreshing) {
            released = true
            offset.animateTo(distance, tween(MOVE_MILLIS, easing = Decelerate))
        } else if (released) {
            scale.animateTo(0f, tween(HIDE_MILLIS))
            offset.snapTo(0f)
            scale.snapTo(1f)
            pulled = 0f
            released = false
        }
    }

    private fun drag(delta: Float) {
        dragged += delta
        pulled = dragged * DRAG_RATE / distance
        val tension = tension(pulled)
        scope.launch { offset.snapTo(distance * (min(1f, pulled) + tension)) }
    }
}

private fun tension(pulled: Float): Float {
    val extra = (pulled - 1).coerceIn(0f, 2f) / 4
    return (extra - extra.pow(2)) * 2
}

private fun CircularProgressDrawable.show(pulled: Float) {
    val progress = maxOf(min(1f, pulled) - 0.4f, 0f) * 5 / 3
    arrowEnabled = true
    alpha = if (pulled > 1) FULL_ALPHA else IDLE_ALPHA
    setStartEndTrim(0f, min(MAX_PROGRESS, progress * MAX_PROGRESS))
    setArrowScale(min(1f, progress))
    progressRotation = (-0.25f + 0.4f * progress + tension(pulled) * 2) * 0.5f
}

@Composable
fun PullToRefresh(refreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val refresh by rememberUpdatedState(onRefresh)
    val state = remember(density) { PullState(with(density) { pullDistance.toPx() }, scope) }
    state.enabled = !refreshing
    state.onRefresh = refresh
    LaunchedEffect(state, refreshing, state.released) { state.settle(refreshing) }
    Box(modifier.fillMaxSize().clipToBounds().nestedScroll(state)) {
        content()
        if (state.pulled > 0 || state.released) RefreshCircle(state, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun RefreshCircle(state: PullState, modifier: Modifier) {
    val colors = Theme.colors
    val context = LocalContext.current
    val drawable = remember(context) {
        CircularProgressDrawable(context).apply { setStyle(CircularProgressDrawable.DEFAULT) }
    }
    val spinning = state.released
    LaunchedEffect(drawable, spinning) {
        if (spinning) {
            drawable.alpha = FULL_ALPHA
            drawable.start()
        } else {
            drawable.stop()
        }
    }
    val pulled = state.pulled
    val tint = colors.primary.toArgb()
    AndroidView(
        factory = { ImageView(it).apply { setImageDrawable(drawable) } },
        update = {
            drawable.setColorSchemeColors(tint)
            if (!spinning) drawable.show(pulled)
        },
        onRelease = { drawable.stop() },
        modifier = modifier
            .graphicsLayer {
                translationY = state.offset.value - circleSize.toPx()
                scaleX = abs(state.scale.value)
                scaleY = scaleX
            }
            .shadow(4.dp, CircleShape)
            .background(colors.card, CircleShape)
            .size(circleSize),
    )
}
