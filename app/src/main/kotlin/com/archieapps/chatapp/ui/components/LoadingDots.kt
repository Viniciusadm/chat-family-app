package com.archieapps.chatapp.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.ui.theme.EaseInOut
import com.archieapps.chatapp.ui.theme.Theme

private const val DIM = 0.35f
private const val PULSE_MILLIS = 350

@Composable
fun LoadingDots(modifier: Modifier = Modifier) {
    val tones = Theme.colors.members
    val transition = rememberInfiniteTransition()
    val dots = List(3) { index ->
        val start = index * 150
        transition.animateFloat(
            initialValue = DIM,
            targetValue = DIM,
            animationSpec = infiniteRepeatable(
                keyframes {
                    durationMillis = start + 2 * PULSE_MILLIS
                    DIM at start using EaseInOut
                    1f at start + PULSE_MILLIS using EaseInOut
                },
            ),
        )
    }
    Canvas(modifier.size(32.dp, 8.dp)) {
        dots.forEachIndexed { index, alpha ->
            drawCircle(tones[index].text, 4.dp.toPx(), Offset((4 + 12 * index).dp.toPx(), center.y), alpha.value)
        }
    }
}
