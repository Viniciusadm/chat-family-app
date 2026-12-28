package com.archieapps.chatapp.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.ui.theme.Theme

private class BubbleFace(val x: Float, val y: Float, val radius: Float, val tone: Int, val tailAtEnd: Boolean)

private val family = listOf(
    BubbleFace(x = 0.33f, y = 0.40f, radius = 0.225f, tone = 7, tailAtEnd = false),
    BubbleFace(x = 0.67f, y = 0.33f, radius = 0.185f, tone = 1, tailAtEnd = true),
    BubbleFace(x = 0.85f, y = 0.60f, radius = 0.115f, tone = 2, tailAtEnd = true),
    BubbleFace(x = 0.555f, y = 0.64f, radius = 0.14f, tone = 0, tailAtEnd = false),
)

@Composable
fun FamilyBubbles(modifier: Modifier = Modifier, outline: Color = Theme.colors.background) {
    val tones = Theme.colors.members
    Canvas(modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(1.28f)) {
        for (face in family) drawFace(face, tones[face.tone].fill, outline)
    }
}

private fun DrawScope.drawFace(face: BubbleFace, color: Color, outline: Color) {
    val center = Offset(face.x * size.width, face.y * size.width)
    val radius = face.radius * size.width
    val side = if (face.tailAtEnd) 1f else -1f
    val tail = Path().apply {
        moveTo(center.x + side * radius * 0.98f, center.y + radius * 0.2f)
        quadraticTo(center.x + side * radius * 0.96f, center.y + radius * 0.8f, center.x + side * radius * 1.08f, center.y + radius * 1.04f)
        quadraticTo(center.x + side * radius * 0.6f, center.y + radius * 1.08f, center.x + side * radius * 0.2f, center.y + radius * 0.9f)
        close()
    }
    val gap = Stroke(width = size.width * 0.036f, join = StrokeJoin.Round)
    drawCircle(outline, radius, center, style = gap)
    drawPath(tail, outline, style = gap)
    drawCircle(color, radius, center)
    drawPath(tail, color)
    for (eye in listOf(-1f, 1f)) {
        drawOval(
            color = Color.White,
            topLeft = Offset(center.x + eye * radius * 0.3f - radius * 0.075f, center.y - radius * 0.3f),
            size = Size(radius * 0.15f, radius * 0.24f),
        )
    }
    drawArc(
        color = Color.White,
        startAngle = 20f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(center.x - radius * 0.36f, center.y - radius * 0.24f),
        size = Size(radius * 0.72f, radius * 0.64f),
        style = Stroke(width = radius * 0.11f, cap = StrokeCap.Round),
    )
}
