package com.controlithos.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun Sparkline(
    values: List<Float?>,
    color: Color,
    modifier: Modifier = Modifier,
    progress: Float = 1f,
) {
    Canvas(modifier = modifier) {
        val reveal = progress.coerceIn(0f, 1f)
        val clean = values.filterNotNull()
        if (clean.size < 2 || reveal <= 0f) return@Canvas
        val mn = clean.minOrNull() ?: 0f
        val mx = clean.maxOrNull() ?: 1f
        val span = (mx - mn).let { if (it < 0.0001f) 1f else it }
        val w = size.width
        val h = size.height
        val path = Path()
        var drawing = false
        var lastValid: Offset? = null
        values.forEachIndexed { i, v ->
            if (v == null) {
                drawing = false
                return@forEachIndexed
            }
            val x = w * i / (values.size - 1).toFloat()
            val y = h - ((v - mn) / span) * h
            if (!drawing) {
                path.moveTo(x, y)
                drawing = true
            } else {
                path.lineTo(x, y)
            }
            lastValid = Offset(x, y)
        }
        clipRect(right = w * reveal) {
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            lastValid?.let { drawCircle(color = color, radius = 2.6.dp.toPx(), center = it) }
        }
    }
}

@Composable
fun RingGauge(
    progress: Float,
    color: Color,
    size: Dp,
    trackColor: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val track = trackColor ?: MythLine
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val stroke = 7.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = track.copy(alpha = 0.55f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        content()
    }
}
