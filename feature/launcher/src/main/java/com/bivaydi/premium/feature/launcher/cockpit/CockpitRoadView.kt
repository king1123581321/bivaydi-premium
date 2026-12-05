package com.bivaydi.premium.feature.launcher.cockpit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.appleSpring

/**
 * Sol paneldeki sürüş görselleştirmesi: perspektif şeritler + ortada 2B (üstten) araç silüeti.
 * Yalnız vektör çizim (3B model / Filament YOK). Hafif: tek Canvas, sabit sayıda yol.
 *
 * - [leadGapSeconds]: AR kamerasının görüntü motorunun öndeki araç tahmini (AssistLive); null = çizilmez.
 * - [blindLeft]/[blindRight]: aracın kendi kör nokta radarı; true → o şerit turuncu vurgulanır.
 * - [laneOffset]: şerit ortasına göre yanal konum (şerit genişliği cinsinden); null = ortada çizilir.
 */
@Composable
fun CockpitRoadView(
    p: ApplePalette,
    paint: Color,
    leadGapSeconds: Float?,
    laneOffset: Float?,
    blindLeft: Boolean?,
    blindRight: Boolean?,
    modifier: Modifier = Modifier,
) {
    // Öndeki aracın derinliği (0 = ufuk, 1 = alt kenar): yakın aralık → araca yakın. Yaylı ve kısa (sürüşte sakin).
    val leadTarget = leadGapSeconds?.let { leadDepth(it) } ?: 0.3f
    val leadT by animateFloatAsState(leadTarget, appleSpring(), label = "leadT")
    val offsetTarget = (laneOffset ?: 0f).coerceIn(-0.45f, 0.45f)
    val ego by animateFloatAsState(offsetTarget, appleSpring(), label = "ego")
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(28f, 22f), 0f) }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val road = RoadGeometry(w, h)

        // Kör nokta şeritleri (aracın radarı): yalnız o anda araç bildirilen taraf
        if (blindLeft == true) drawLaneFill(road, -1.5f, -0.5f, p.orange)
        if (blindRight == true) drawLaneFill(road, 0.5f, 1.5f, p.orange)

        // Şerit çizgileri: kendi şeridin kenarları düz, dış kenarlar kesikli; ufka doğru söner
        val edge = p.label
        drawLaneLine(road, -0.5f, edge.copy(alpha = 0.55f), 3f, null)
        drawLaneLine(road, 0.5f, edge.copy(alpha = 0.55f), 3f, null)
        drawLaneLine(road, -1.5f, edge.copy(alpha = 0.28f), 2.5f, dash)
        drawLaneLine(road, 1.5f, edge.copy(alpha = 0.28f), 2.5f, dash)

        // Öndeki araç (görüntü motoru tahmini)
        if (leadGapSeconds != null) {
            val near = leadGapSeconds < 1f
            drawTopDownCar(
                road, depth = leadT, laneU = 0f,
                body = if (near) p.orange else p.secondaryLabel,
                glass = p.background.copy(alpha = 0.55f),
                scale = 0.85f,
            )
        }

        // Kendi aracımız (alt orta)
        drawTopDownCar(road, depth = road.egoDepth, laneU = ego, body = paint, glass = Color(0xFF1C2430), scale = 1f, ego = true, rim = p.border)
    }
}

/** Takip aralığı (sn) → derinlik (0 ufuk … 1 alt). 0,4 sn → 0,66; 4 sn → 0,16. */
internal fun leadDepth(gapSeconds: Float): Float {
    val g = gapSeconds.coerceIn(0.4f, 4f)
    return 0.66f - (g - 0.4f) / 3.6f * 0.5f
}

/** Basit perspektif: x = vx + u · laneW(t), t ∈ [0 (ufuk), 1 (alt)]. */
private class RoadGeometry(val w: Float, val h: Float) {
    val horizonY = h * 0.04f
    val vx = w / 2f
    private val topLane = w * 0.025f
    private val bottomLane = w * 0.30f
    /** Kendi aracın derinliği; araç kanvasa sığacak şekilde. */
    val egoDepth = 0.80f

    fun y(t: Float) = horizonY + (h - horizonY) * t
    fun laneW(t: Float) = topLane + (bottomLane - topLane) * t
    fun x(u: Float, t: Float) = vx + u * laneW(t)
}

private fun DrawScope.drawLaneLine(road: RoadGeometry, u: Float, color: Color, widthDp: Float, effect: PathEffect?) {
    val path = Path().apply {
        moveTo(road.x(u, 0f), road.y(0f))
        lineTo(road.x(u, 1f), road.y(1f))
    }
    drawPath(
        path,
        Brush.verticalGradient(listOf(color.copy(alpha = 0f), color), startY = road.y(0f), endY = road.y(0.6f)),
        style = Stroke(widthDp * density, cap = StrokeCap.Round, pathEffect = effect),
    )
}

private fun DrawScope.drawLaneFill(road: RoadGeometry, u0: Float, u1: Float, color: Color) {
    val t0 = 0.45f
    val path = Path().apply {
        moveTo(road.x(u0, t0), road.y(t0))
        lineTo(road.x(u1, t0), road.y(t0))
        lineTo(road.x(u1, 1f), road.y(1f))
        lineTo(road.x(u0, 1f), road.y(1f))
        close()
    }
    drawPath(path, Brush.verticalGradient(listOf(color.copy(alpha = 0f), color.copy(alpha = 0.42f)), startY = road.y(t0), endY = road.y(1f)))
}

/**
 * Üstten 2B araç silüeti (SUV oranı): gövde, ön/arka cam, tavan, aynalar. Boyut şerit genişliğiyle ölçeklenir
 * ve kanvas yüksekliğini aşmaz.
 */
private fun DrawScope.drawTopDownCar(
    road: RoadGeometry,
    depth: Float,
    laneU: Float,
    body: Color,
    glass: Color,
    scale: Float,
    ego: Boolean = false,
    rim: Color? = null,
) {
    val laneW = road.laneW(depth)
    var carW = laneW * 0.56f * scale
    var carL = carW * 2.15f
    // Kendi aracımız kanvas yüksekliğinin ~%42'sini aşmasın (kompakt ekranda da sığsın)
    val maxL = road.h * (if (ego) 0.42f else 0.30f)
    if (carL > maxL) { carL = maxL; carW = carL / 2.15f }
    val cx = road.x(laneU, depth)
    val cy = road.y(depth)
    val left = cx - carW / 2f
    val top = cy - carL / 2f
    val r = carW * 0.32f

    // Zemin gölgesi yerine hafif ışık halesi (gölge yok, katman farkı)
    if (ego) {
        drawOval(
            Brush.radialGradient(listOf(body.copy(alpha = 0.22f), Color.Transparent), Offset(cx, cy), carL * 0.75f),
            Offset(cx - carL * 0.75f, cy - carL * 0.75f), Size(carL * 1.5f, carL * 1.5f),
        )
    }
    // Aynalar
    val mirrorY = top + carL * 0.30f
    drawRoundRect(body, Offset(left - carW * 0.10f, mirrorY), Size(carW * 0.14f, carL * 0.05f), CornerRadius(carW * 0.05f))
    drawRoundRect(body, Offset(left + carW * 0.96f, mirrorY), Size(carW * 0.14f, carL * 0.05f), CornerRadius(carW * 0.05f))
    // Gövde
    drawRoundRect(body, Offset(left, top), Size(carW, carL), CornerRadius(r, r))
    if (rim != null) {
        drawRoundRect(rim, Offset(left, top), Size(carW, carL), CornerRadius(r, r), style = Stroke(1f * density))
    }
    // Ön cam (yamuk)
    val ws = Path().apply {
        moveTo(left + carW * 0.14f, top + carL * 0.24f)
        lineTo(left + carW * 0.86f, top + carL * 0.24f)
        lineTo(left + carW * 0.78f, top + carL * 0.38f)
        lineTo(left + carW * 0.22f, top + carL * 0.38f)
        close()
    }
    drawPath(ws, glass)
    // Panoramik tavan
    drawRoundRect(
        glass.copy(alpha = glass.alpha * 0.7f),
        Offset(left + carW * 0.24f, top + carL * 0.42f), Size(carW * 0.52f, carL * 0.28f), CornerRadius(carW * 0.10f),
    )
    // Arka cam
    val rw = Path().apply {
        moveTo(left + carW * 0.22f, top + carL * 0.76f)
        lineTo(left + carW * 0.78f, top + carL * 0.76f)
        lineTo(left + carW * 0.84f, top + carL * 0.86f)
        lineTo(left + carW * 0.16f, top + carL * 0.86f)
        close()
    }
    drawPath(rw, glass)
}
