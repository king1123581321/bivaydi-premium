package com.bivaydi.premium.feature.navigation

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.CarTokens
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.feature.navigation.vision.Detection
import com.bivaydi.premium.feature.navigation.vision.NPoint
import com.bivaydi.premium.feature.navigation.vision.VisionResult
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val Accent = CarTokens.AccentPrimary
private val AccentLight = Color(0xFF64D2FF)

/** AR katmanının her karede okunan girdileri (çizim aşamasında değerlendirilir → yeniden oluşturma yok). */
class ArRenderFrame(
    val scene: ArScene?,
    val camera: ArCamera,
    /** Aracın yalpası (+ sağ aşağı, derece): katman ters yönde döndürülür. */
    val rollDeg: Float = 0f,
    /** Öğrenilen kamera sapması (ekran genişliğinin oranı). */
    val yawFraction: Float = 0f,
)

/**
 * MINI/MBUX tarzı AR katmanı (Compose Canvas; yeni GL yok). Kamera önizlemesinin ÜSTÜNE çizilir:
 *  - yere yapışık, ileri akan chevron'lar (nabız dalgası ileri doğru ilerler),
 *  - manevra noktasında sola/sağa bükülen 3B dönüş oku (yaklaştıkça perspektifle büyür),
 *  - dönel kavşakta yay + çıkış kolu + çıkış numarası, şerit değiştirme oku (OSRM şeritleri), varış halkası,
 *  - görüntü YZ'sinden ince şerit çizgileri ve yakın araçlar için ince köşe parantezleri.
 * Büyük kutu/yazı yok; metin yalnız üstteki küçük hapta (çağıran çizer).
 */
@Composable
fun ArRenderer(
    /** Çizim aşamasında (genişlik, yükseklik px) ile çağrılır. */
    frame: (Float, Float) -> ArRenderFrame,
    modifier: Modifier = Modifier,
    vision: VisionResult? = null,
    compact: Boolean = false,
) {
    val flow = rememberInfiniteTransition(label = "arFlow")
    val phase by flow.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "arPhase")
    val pulse by flow.animateFloat(0f, 1f, infiniteRepeatable(tween(1_600, easing = LinearEasing)), label = "arPulse")
    val numberPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    Canvas(modifier) {
        // Görüntü YZ ipuçları görüntü uzayındadır (yalpa/sapma zaten içinde): döndürmeden çiz.
        if (vision != null && vision.running) drawVisionHints(vision)
        val f = frame(size.width, size.height)
        val scene = f.scene ?: return@Canvas
        rotate(-f.rollDeg, pivot = center) {
            translate(left = f.yawFraction * size.width) {
                drawScene(scene, f.camera, phase.toDouble(), pulse.toDouble(), numberPaint, compact)
            }
        }
    }
}

private fun DrawScope.proj(p: LocalPoint, cam: ArCamera): Offset? =
    ArSceneGeometry.project(p, size.width, size.height, cam)?.let { Offset(it.x, it.y) }

private fun DrawScope.polygonPath(poly: List<LocalPoint>, cam: ArCamera): Pair<Path, ClosedFloatingPointRange<Float>>? {
    if (poly.size < 3) return null
    val path = Path()
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    poly.forEachIndexed { i, lp ->
        val o = proj(lp, cam) ?: return null
        if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        minY = min(minY, o.y); maxY = max(maxY, o.y)
    }
    path.close()
    return path to (minY..maxY)
}

private fun DrawScope.drawScene(s: ArScene, cam: ArCamera, phase: Double, pulse: Double, numberPaint: Paint, compact: Boolean) {
    val g = ArSceneGeometry
    val glowScale = if (compact) 0.6f else 1f
    val showLaneShift = s.laneShift != 0 && s.distanceM in 60.0..450.0
    val showManeuver = s.distanceM <= ArSceneGeometry.TURN_ARROW_MAX_M

    // 1) Chevron'lar: yaklaşma yolu boyunca, dönüş okunun başladığı yere kadar
    val arrowStartM = when {
        !showManeuver -> Double.MAX_VALUE
        s.maneuver == Maneuver.STRAIGHT -> Double.MAX_VALUE
        s.maneuver == Maneuver.ARRIVE -> s.distanceM - 5.0
        s.maneuver == Maneuver.ROUNDABOUT -> s.distanceM - 12.0
        else -> s.distanceM - 18.0
    }
    val length = g.pathLength(s.approach)
    val chevronEnd = min(length, arrowStartM)
    val startM = if (showLaneShift) 34.0 else 5.0
    for (st in g.chevronStations(chevronEnd, if (compact) 9.0 else 7.5, phase, startM = startM, maxM = 120.0)) {
        val (p, th) = g.pointAtStation(s.approach, st) ?: continue
        if (p.forward < ArSceneGeometry.NEAR_M) continue
        val poly = g.chevronPolygon(p, th, scale = 1.0 + 0.5 * (st / 120.0).coerceIn(0.0, 1.0))
        val (path, _) = polygonPath(poly, cam) ?: continue
        val fadeFar = (1.0 - st / 130.0).coerceIn(0.2, 1.0)
        val fadeNear = ((st - startM) / 6.0).coerceIn(0.0, 1.0)
        val wave = 0.5 + 0.5 * cos(2 * PI * (st / 36.0 - pulse))
        val a = (fadeFar * fadeNear * (0.45 + 0.55 * wave)).toFloat()
        drawPath(path, Accent.copy(alpha = 0.35f * a), style = Stroke(7.dp.toPx() * glowScale, join = StrokeJoin.Round))
        drawPath(path, Accent.copy(alpha = 0.9f * a))
        drawPath(path, Color.White.copy(alpha = 0.55f * a), style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
    }

    // 2) Şerit değiştirme oku (S eğrisi, ~1 şerit)
    if (showLaneShift) {
        val poly = g.arrowPolygon(g.clipNear(g.laneShiftPath(s.laneShift)), 1.3)
        polygonPath(poly, cam)?.let { (path, ys) -> drawGlowArrow(path, ys, glowScale, alpha = 0.75f) }
    }

    if (!showManeuver) return

    // 3) Manevra
    when (s.maneuver) {
        Maneuver.ARRIVE -> drawDestination(s, cam, pulse, glowScale)
        Maneuver.ROUNDABOUT -> {
            val thetaX = g.roundaboutExitThetaDeg(s.roundaboutExit, if (s.realGeometry) s.turnDeltaDeg else null)
            val c = g.roundaboutCenter(s.maneuverPoint, s.approachRad)
            // Kavşak adası: ince, soluk halka
            drawGroundPolyline(g.ring(c, 9.0), cam, Color.White.copy(alpha = 0.28f), 2.dp.toPx())
            val center = g.clipNear(g.roundaboutPath(s.maneuverPoint, s.approachRad, thetaX))
            polygonPath(g.arrowPolygon(center, g.arrowWidthM(s.distanceM) * 0.85), cam)?.let { (path, ys) ->
                drawGlowArrow(path, ys, glowScale)
            }
            s.roundaboutExit?.let { exit -> proj(c, cam)?.let { drawExitBadge(it, exit, numberPaint, compact) } }
        }
        Maneuver.STRAIGHT -> Unit // chevron'lar yeter
        else -> {
            val center = g.clipNear(g.turnArrowCenterline(s.maneuverPoint, s.approachRad, s.turnDeltaDeg))
            polygonPath(g.arrowPolygon(center, g.arrowWidthM(s.distanceM)), cam)?.let { (path, ys) ->
                drawGlowArrow(path, ys, glowScale, pulse = pulse)
            }
        }
    }
}

/** Ok gövdesi: geniş yumuşak parlama + AccentPrimary dolgu (uzakta açık mavi) + ince beyaz kenar. */
private fun DrawScope.drawGlowArrow(
    path: Path, ys: ClosedFloatingPointRange<Float>, glowScale: Float, alpha: Float = 1f, pulse: Double = 0.0,
) {
    val glow = (0.20f + 0.08f * sin(2 * PI * pulse).toFloat()) * alpha
    drawPath(path, Accent.copy(alpha = glow), style = Stroke(22.dp.toPx() * glowScale, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, Accent.copy(alpha = 0.38f * alpha), style = Stroke(9.dp.toPx() * glowScale, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val span = (ys.endInclusive - ys.start).coerceAtLeast(1f)
    drawPath(
        path,
        Brush.verticalGradient(
            listOf(AccentLight.copy(alpha = 0.85f * alpha), Accent.copy(alpha = 0.95f * alpha)),
            startY = ys.start, endY = ys.start + span,
        ),
    )
    drawPath(path, Color.White.copy(alpha = 0.75f * alpha), style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
}

private fun DrawScope.drawGroundPolyline(points: List<LocalPoint>, cam: ArCamera, color: Color, width: Float) {
    var prev: Offset? = null
    for (p in points) {
        val o = if (p.forward >= ArSceneGeometry.NEAR_M) proj(p, cam) else null
        if (o != null && prev != null) drawLine(color, prev, o, width, cap = StrokeCap.Round)
        prev = o
    }
}

/** Varış: yerde nabız atan halka + ince direk ve tepe noktası. */
private fun DrawScope.drawDestination(s: ArScene, cam: ArCamera, pulse: Double, glowScale: Float) {
    val g = ArSceneGeometry
    val m = s.maneuverPoint
    if (m.forward < ArSceneGeometry.NEAR_M) return
    val r = 2.4 * (1.0 + 0.12 * sin(2 * PI * pulse))
    polygonPath(g.ring(m, r), cam)?.let { (path, _) ->
        drawPath(path, Accent.copy(alpha = 0.22f))
        drawPath(path, Accent.copy(alpha = 0.30f), style = Stroke(16.dp.toPx() * glowScale))
        drawPath(path, Accent, style = Stroke(4.dp.toPx()))
    }
    polygonPath(g.ring(m, 0.7), cam)?.let { (path, _) -> drawPath(path, Color.White.copy(alpha = 0.9f)) }
    val base = proj(m, cam) ?: return
    // 2,5 m'lik direk: perspektif ölçeği = (taban y − ufuk y) / kamera yüksekliği
    val pxPerM = (base.y - size.height * cam.horizonFraction.toFloat()) / cam.heightM.toFloat()
    val top = Offset(base.x, base.y - pxPerM * 2.5f)
    drawLine(Color.White.copy(alpha = 0.85f), base, top, 2.dp.toPx(), cap = StrokeCap.Round)
    drawCircle(Accent.copy(alpha = 0.35f), radius = 14.dp.toPx() * glowScale, center = top)
    drawCircle(Accent, radius = 7.dp.toPx(), center = top)
    drawCircle(Color.White, radius = 7.dp.toPx(), center = top, style = Stroke(2.dp.toPx()))
}

/** Dönel kavşak çıkış numarası: kavşak merkezinde küçük mavi rozet (≥ 14sp eşdeğeri). */
private fun DrawScope.drawExitBadge(at: Offset, exit: Int, paint: Paint, compact: Boolean) {
    val r = (if (compact) 14.dp else 18.dp).toPx()
    drawCircle(Accent.copy(alpha = 0.35f), radius = r * 1.6f, center = at)
    drawCircle(Accent, radius = r, center = at)
    drawCircle(Color.White, radius = r, center = at, style = Stroke(2.dp.toPx()))
    paint.textSize = r * 1.15f
    paint.color = Color.White.toArgb()
    drawIntoCanvas { c ->
        val fm = paint.fontMetrics
        c.nativeCanvas.drawText("$exit", at.x, at.y - (fm.ascent + fm.descent) / 2f, paint)
    }
}

/** İnce şerit çizgileri + yakın araçlar için köşe parantezleri (görüntü YZ sonuçları; tahmini, uyarı değil). */
private fun DrawScope.drawVisionHints(v: VisionResult) {
    if (v.laneConfidence >= 0.35f) {
        val a = (0.15f + 0.3f * v.laneConfidence).coerceAtMost(0.45f)
        for (line in listOf(v.laneLeft, v.laneRight)) drawNormPolyline(line, Color.White.copy(alpha = a), 1.5.dp.toPx())
    }
    for (d in v.detections) {
        val dist = d.distanceM ?: continue
        if (dist > CLOSE_M) continue
        drawBrackets(d, if (d.aheadInLane && dist < NEAR_ALERT_M) DiLinkColors.Orange else Color.White.copy(alpha = 0.7f))
    }
}

private const val CLOSE_M = 40f
private const val NEAR_ALERT_M = 15f

private fun DrawScope.drawNormPolyline(line: List<NPoint>, color: Color, width: Float) {
    if (line.size < 2) return
    val p = Path().apply {
        moveTo(line[0].x * size.width, line[0].y * size.height)
        for (i in 1 until line.size) lineTo(line[i].x * size.width, line[i].y * size.height)
    }
    drawPath(p, color, style = Stroke(width, cap = StrokeCap.Round))
}

private fun DrawScope.drawBrackets(d: Detection, color: Color) {
    val l = d.box.left * size.width
    val t = d.box.top * size.height
    val r = d.box.right * size.width
    val b = d.box.bottom * size.height
    val len = min(r - l, b - t) * 0.22f
    if (len <= 1f) return
    val w = 1.5.dp.toPx()
    fun corner(x: Float, y: Float, dx: Float, dy: Float) {
        drawLine(color, Offset(x, y), Offset(x + dx * len, y), w, cap = StrokeCap.Round)
        drawLine(color, Offset(x, y), Offset(x, y + dy * len), w, cap = StrokeCap.Round)
    }
    corner(l, t, 1f, 1f); corner(r, t, -1f, 1f); corner(l, b, 1f, -1f); corner(r, b, -1f, -1f)
}
