package com.archieapps.chatapp.ui.theme

import android.graphics.Path
import android.view.animation.PathInterpolator
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

private const val SCREEN_MILLIS = 450
private const val FADE_MILLIS = 83

const val MODAL_FADE_MILLIS = 200

val EaseInOut: Easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
val Accelerate = Easing { it * it }

private val screenCurve = PathInterpolator(
    Path().apply {
        cubicTo(0.05f, 0f, 0.133333f, 0.06f, 0.166666f, 0.4f)
        cubicTo(0.208333f, 0.82f, 0.25f, 1f, 1f, 1f)
    },
)
private val ScreenEasing = Easing(screenCurve::getInterpolation)

fun openScreen(): ContentTransform =
    slideInHorizontally(tween(SCREEN_MILLIS, easing = ScreenEasing)) { it / 10 } +
        fadeIn(tween(FADE_MILLIS, delayMillis = 50, easing = LinearEasing)) togetherWith
        slideOutHorizontally(tween(SCREEN_MILLIS, easing = ScreenEasing)) { -it / 10 }

fun closeScreen(): ContentTransform =
    slideInHorizontally(tween(SCREEN_MILLIS, easing = ScreenEasing)) { -it / 10 } togetherWith
        slideOutHorizontally(tween(SCREEN_MILLIS, easing = ScreenEasing)) { it / 10 } +
        fadeOut(tween(FADE_MILLIS, delayMillis = 35, easing = LinearEasing))
