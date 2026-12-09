package com.keiranhaas.threedradarcamera.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keiranhaas.threedradarcamera.ar.UserPose
import kotlin.math.floor
import kotlin.math.roundToInt

data class CompassMarker(
    val bearingDegrees: Float,
    val symbol: String,
    val color: Color
)

private const val VISIBLE_SPAN_DEGREES = 120f

private fun cardinal(angle: Int): String? = when (angle) {
    0 -> "N"
    45 -> "NE"
    90 -> "E"
    135 -> "SE"
    180 -> "S"
    225 -> "SW"
    270 -> "W"
    315 -> "NW"
    else -> null
}

@Composable
fun CompassBar(
    poseState: State<UserPose?>,
    markers: List<CompassMarker>,
    modifier: Modifier = Modifier
) {
    val measurer = rememberTextMeasurer()
    val heading = poseState.value?.headingDegrees
    val labelStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold)
    val shadow = Shadow(Color.Black, Offset(1f, 1f), 3f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
    ) {
        drawRect(Color.Black.copy(alpha = 0.35f))

        if (heading == null) {
            val layout = measurer.measure("Compass: waiting for Earth tracking", labelStyle)
            drawText(
                layout,
                Color.White,
                Offset(
                    (size.width - layout.size.width) / 2f,
                    (size.height - layout.size.height) / 2f
                ),
                shadow = shadow
            )
            return@Canvas
        }

        val perDegree = size.width / VISIBLE_SPAN_DEGREES
        val centerX = size.width / 2f
        val half = VISIBLE_SPAN_DEGREES / 2f

        var tick = floor((heading - half) / 5f).toInt() * 5
        while (tick <= heading + half + 5f) {
            val x = centerX + (tick - heading) * perDegree
            val normalized = ((tick % 360) + 360) % 360
            val major = normalized % 15 == 0
            val length = if (major) 12.dp.toPx() else 6.dp.toPx()

            drawLine(
                Color.White.copy(alpha = 0.85f),
                Offset(x, 0f),
                Offset(x, length),
                strokeWidth = 1.5.dp.toPx()
            )

            if (major && x > -20f && x < size.width + 20f) {
                val layout = measurer.measure(
                    cardinal(normalized) ?: normalized.toString(),
                    labelStyle
                )
                drawText(
                    layout,
                    Color.White,
                    Offset(x - layout.size.width / 2f, 14.dp.toPx()),
                    shadow = shadow
                )
            }
            tick += 5
        }

        val pointer = Path().apply {
            moveTo(centerX - 6.dp.toPx(), 0f)
            lineTo(centerX + 6.dp.toPx(), 0f)
            lineTo(centerX, 8.dp.toPx())
            close()
        }
        drawPath(pointer, Color(0xFFFFE066))

        val readout = measurer.measure("%03d°".format(heading.roundToInt() % 360), labelStyle)
        drawText(
            readout,
            Color(0xFFFFE066),
            Offset(centerX - readout.size.width / 2f, size.height - readout.size.height - 2.dp.toPx()),
            shadow = shadow
        )

        markers.forEach { marker ->
            val delta = ((marker.bearingDegrees - heading + 540f) % 360f) - 180f
            val offScreen = kotlin.math.abs(delta) > half - 4f
            val clamped = delta.coerceIn(-half + 4f, half - 4f)
            val x = centerX + clamped * perDegree
            val y = 44.dp.toPx()

            drawCircle(
                marker.color,
                radius = 9.dp.toPx(),
                center = Offset(x, y),
                alpha = if (offScreen) 0.5f else 1f
            )
            val symbol = measurer.measure(
                marker.symbol,
                TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold)
            )
            drawText(
                symbol,
                Color.Black,
                Offset(x - symbol.size.width / 2f, y - symbol.size.height / 2f),
                alpha = if (offScreen) 0.6f else 1f
            )
        }
    }
}