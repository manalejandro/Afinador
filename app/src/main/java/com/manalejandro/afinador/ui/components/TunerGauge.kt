package com.manalejandro.afinador.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.manalejandro.afinador.ui.theme.TunerGreen
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Semi-circular cents gauge: -50 cents on the left, 0 in the middle, +50 on the
 * right. The needle animates toward the current deviation and turns green when
 * the string is in tune.
 */
@Composable
fun TunerGauge(
    cents: Float?,
    inTune: Boolean,
    modifier: Modifier = Modifier,
) {
    val animatedCents by animateFloatAsState(
        targetValue = (cents ?: 0f).coerceIn(-50f, 50f),
        animationSpec = tween(durationMillis = 160),
        label = "needle",
    )
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    val needleColor = when {
        cents == null -> tickColor
        inTune -> TunerGreen
        else -> accent
    }
    val textMeasurer = rememberTextMeasurer()

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .aspectRatio(1.9f)
    ) {
        val strokeWidth = 14.dp.toPx()
        val center = Offset(size.width / 2f, size.height * 0.92f)
        val radius = min(size.width / 2f, size.height * 0.92f) - strokeWidth

        // Track.
        drawArc(
            color = trackColor,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )

        // In-tune zone (±8 cents, with hysteresis).
        val zoneSweep = 8f / 50f * 90f
        drawArc(
            color = TunerGreen.copy(alpha = 0.35f),
            startAngle = 270f - zoneSweep,
            sweepAngle = zoneSweep * 2,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
        )

        // Ticks every 5 cents, longer every 10.
        for (c in -50..50 step 5) {
            val angle = Math.toRadians((270f + c / 50f * 90f).toDouble())
            val major = c % 10 == 0
            val outer = radius - strokeWidth / 2f - 4.dp.toPx()
            val inner = outer - (if (major) 12.dp.toPx() else 7.dp.toPx())
            drawLine(
                color = if (c == 0) TunerGreen else tickColor,
                start = Offset(
                    center.x + inner * cos(angle).toFloat(),
                    center.y + inner * sin(angle).toFloat(),
                ),
                end = Offset(
                    center.x + outer * cos(angle).toFloat(),
                    center.y + outer * sin(angle).toFloat(),
                ),
                strokeWidth = if (major) 2.5.dp.toPx() else 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // Labels at -50 / 0 / +50.
        drawGaugeLabel(textMeasurer, "-50", center, radius, 180f, labelColor, alignRight = false)
        drawGaugeLabel(textMeasurer, "0", center, radius, 270f, labelColor, centered = true)
        drawGaugeLabel(textMeasurer, "+50", center, radius, 360f, labelColor, alignRight = true)

        // Needle.
        val needleAngle = Math.toRadians((270f + animatedCents / 50f * 90f).toDouble())
        val needleLength = radius - strokeWidth - 16.dp.toPx()
        drawLine(
            color = needleColor,
            start = center,
            end = Offset(
                center.x + needleLength * cos(needleAngle).toFloat(),
                center.y + needleLength * sin(needleAngle).toFloat(),
            ),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawCircle(color = needleColor, radius = 8.dp.toPx(), center = center)
        drawCircle(color = trackColor, radius = 3.5.dp.toPx(), center = center)
    }
}

private fun DrawScope.drawGaugeLabel(
    textMeasurer: TextMeasurer,
    text: String,
    center: Offset,
    radius: Float,
    angleDegrees: Float,
    color: Color,
    centered: Boolean = false,
    alignRight: Boolean = false,
) {
    val angle = Math.toRadians(angleDegrees.toDouble())
    val labelRadius = radius - 34.dp.toPx()
    val pos = Offset(
        center.x + labelRadius * cos(angle).toFloat(),
        center.y + labelRadius * sin(angle).toFloat(),
    )
    val layout = textMeasurer.measure(
        text = text,
        style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = color),
    )
    val topLeft = when {
        centered -> Offset(pos.x - layout.size.width / 2f, pos.y - layout.size.height / 2f)
        alignRight -> Offset(pos.x - layout.size.width, pos.y - layout.size.height / 2f)
        else -> Offset(pos.x, pos.y - layout.size.height / 2f)
    }
    drawText(layout, topLeft = topLeft)
}
