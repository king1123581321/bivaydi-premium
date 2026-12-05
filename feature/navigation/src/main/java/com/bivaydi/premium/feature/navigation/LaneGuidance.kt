package com.bivaydi.premium.feature.navigation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * "Hangi şeritte olmalıyım": soldan sağa küçük şerit okları (OSRM şerit verisi, ML yok).
 * Geçerli şeritler [color] ile, geçersizler soluk (alfa 0.3) çizilir. Şerit yoksa hiçbir şey çizmez.
 */
@Composable
fun LaneRow(lanes: List<Lane>, modifier: Modifier = Modifier, color: Color = Color.White, laneSize: Dp = 28.dp) {
    if (lanes.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        lanes.forEach { lane ->
            val c = if (lane.valid) color else color.copy(alpha = 0.3f)
            Canvas(Modifier.size(laneSize)) {
                // Birden çok yön (ör. "straight" + "right") aynı şeritte üst üste çizilir.
                lane.indications.ifEmpty { listOf("none") }.distinct().forEach { drawLaneArrow(it, c) }
            }
        }
    }
}

/** OSRM şerit yönü → derece (0 = düz, negatif = sol). "uturn" ayrı çizilir. */
internal fun laneIndicationDegrees(indication: String): Float = when (indication) {
    "slight left" -> -45f
    "left" -> -90f
    "sharp left" -> -135f
    "slight right" -> 45f
    "right" -> 90f
    "sharp right" -> 135f
    else -> 0f // "straight", "none", bilinmeyen
}

private fun DrawScope.drawLaneArrow(indication: String, color: Color) {
    val sw = size.minDimension * 0.11f
    val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val cx = size.width / 2f
    val bottom = size.height * 0.94f
    if (indication == "uturn") {
        // Sağdan trafik (TR): U dönüşü sola kıvrılır.
        val right = cx + size.width * 0.14f
        val left = cx - size.width * 0.20f
        val p = Path().apply {
            moveTo(right, bottom)
            lineTo(right, size.height * 0.38f)
            cubicTo(right, size.height * 0.08f, left, size.height * 0.08f, left, size.height * 0.38f)
            lineTo(left, size.height * 0.58f)
        }
        drawPath(p, color, style = stroke)
        laneHead(Offset(left, size.height * 0.66f), Math.PI.toFloat(), sw, color)
        return
    }
    val deg = laneIndicationDegrees(indication)
    val bendY = size.height * 0.50f
    val rad = Math.toRadians(deg.toDouble())
    val len = size.minDimension * 0.30f
    val end = Offset(cx + (sin(rad) * len).toFloat(), bendY - (cos(rad) * len).toFloat())
    val p = Path().apply {
        moveTo(cx, bottom)
        lineTo(cx, bendY)
        lineTo(end.x, end.y)
    }
    drawPath(p, color, style = stroke)
    laneHead(end, rad.toFloat(), sw, color)
}

private fun DrawScope.laneHead(tip: Offset, angle: Float, sw: Float, color: Color) {
    rotate(Math.toDegrees(angle.toDouble()).toFloat(), pivot = tip) {
        val head = Path().apply {
            moveTo(tip.x, tip.y - sw * 1.5f)
            lineTo(tip.x + sw * 1.6f, tip.y + sw * 0.6f)
            lineTo(tip.x - sw * 1.6f, tip.y + sw * 0.6f)
            close()
        }
        drawPath(head, color)
    }
}
