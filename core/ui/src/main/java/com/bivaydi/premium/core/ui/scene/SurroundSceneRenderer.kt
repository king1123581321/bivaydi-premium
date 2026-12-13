package com.bivaydi.premium.core.ui.scene

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.InterText
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/** Sahne paleti: gece (katmanlı koyu sistem) / gündüz. Anlam renkleri sabit: mavi = biz, turuncu = dikkat, kırmızı = uyarı. */
@Immutable
data class SceneColors(
    val skyTop: Color,
    val skyHorizon: Color,
    val roadNear: Color,
    val roadFar: Color,
    val ownLaneTint: Color,
    val line: Color,
    val objectBody: Color,
    val objectTop: Color,
    val ego: Color,
    val egoEdge: Color,
    val caution: Color,
    val warning: Color,
    val text: Color,
    val secondaryText: Color,
    val chip: Color,
    val precip: Color,
) {
    companion object {
        val Night = SceneColors(
            skyTop = Color(0xFF0F1115), skyHorizon = Color(0xFF181B22),
            roadNear = Color(0xFF222630), roadFar = Color(0xFF15181E),
            ownLaneTint = Color(0x140A84FF),
            line = Color(0xFFE5E7EB),
            objectBody = Color(0xFF6B7280), objectTop = Color(0xFFB8BEC8),
            ego = Color(0xFF0A84FF), egoEdge = Color(0xFFF5F7FA),
            caution = Color(0xFFFF9F0A), warning = Color(0xFFFF453A),
            text = Color(0xFFF5F7FA), secondaryText = Color(0xFF9CA3AF),
            chip = Color(0xFF222630), precip = Color(0xFFBFD7FF),
        )
        val Day = SceneColors(
            skyTop = Color(0xFFE6EBF2), skyHorizon = Color(0xFFF7F8FA),
            roadNear = Color(0xFFB9BFC9), roadFar = Color(0xFFD9DDE3),
            ownLaneTint = Color(0x1A007AFF),
            line = Color(0xFFFFFFFF),
            objectBody = Color(0xFF48484A), objectTop = Color(0xFF8E8E93),
            ego = Color(0xFF007AFF), egoEdge = Color(0xFFFFFFFF),
            caution = Color(0xFFFF9500), warning = Color(0xFFFF3B30),
            text = Color(0xFF1C1C1E), secondaryText = Color(0xFF6B7280),
            chip = Color(0xFFFFFFFF), precip = Color(0xFF5B6B85),
        )

        fun of(night: Boolean): SceneColors = if (night) Night else Day
    }
}

/**
 * Sürüş sahnesi çizici (Compose Canvas). Orta ekranda tam alan, göstergede ([compact] = true) kadran katman yuvasında
 * kullanılır. Çizim hızı en çok [maxFps] (≤ 30); sahne durağansa (dururken, yağış yok) döngü durur ve yalnız veri
 * değişince çizilir. [maxFps] = 0 → tamamen durağan (ör. ısı kritik).
 *
 * Kendi aracımız 3B model değil, sade 2B mavi kama. Nesneler özgün, sade sembollerdir; mesafeler "≈" ile yazılır.
 */
@Composable
fun SurroundSceneView(
    scene: SurroundScene,
    night: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    maxFps: Int = FrameLimiter.MAX_FPS,
    showSpeed: Boolean = true,
) {
    val colors = SceneColors.of(night)
    var phase by remember { mutableFloatStateOf(0f) }
    var tMs by remember { mutableLongStateOf(0L) }
    val speed by rememberUpdatedState(scene.speedKmh)
    val animate = scene.animated && maxFps > 0

    LaunchedEffect(animate, maxFps) {
        if (!animate) return@LaunchedEffect
        val limiter = FrameLimiter(maxFps)
        var last = -1L
        while (isActive) {
            val now = withFrameMillis { it }
            if (limiter.tryFrame(now)) {
                phase = StripeFlow.advance(phase, speed, if (last < 0) 0L else now - last)
                last = now
                tMs = now
                // Bir sonraki kareye kadar uyu: vsync'te boşa uyanma yok (≤ maxFps).
                delay((limiter.periodMs - 4).coerceAtLeast(1L))
            }
        }
    }

    val measurer = rememberTextMeasurer(cacheSize = 16)
    val labelStyle = TextStyle(fontFamily = InterText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.text)

    Box(modifier.background(colors.skyTop)) {
        Canvas(Modifier.fillMaxSize()) {
            val pr = ScenePerspective(
                size.width, size.height,
                horizonFraction = if (compact) 0.24f else 0.30f,
                egoYFraction = if (compact) 0.84f else 0.80f,
            )
            drawBackdrop(colors, pr)
            drawRoad(scene, colors, pr, phase)
            drawBlindSpots(scene, colors, pr)
            drawLeadBand(scene, colors, pr)
            val ordered = scene.objects.sortedByDescending { it.distanceM }
            ordered.forEach { drawObject(it, scene, colors, pr) }
            if (!compact) drawDistanceLabels(scene, pr, measurer, labelStyle, colors)
            drawEgo(colors, pr)
            drawPrecip(scene.weather, tMs, colors)
        }

        val pad = if (compact) 12.dp else 20.dp
        Row(
            Modifier.fillMaxSize().padding(pad),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            if (showSpeed) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        scene.speedKmh.coerceAtLeast(0f).roundToInt().toString(),
                        style = TextStyle(
                            fontFamily = InterText, fontWeight = FontWeight.SemiBold, color = colors.text,
                            fontSize = if (compact) 34.sp else 56.sp, fontFeatureSettings = "tnum",
                        ),
                    )
                    Text(
                        " " + SceneTexts.SPEED_UNIT,
                        style = textStyle(if (compact) 14.sp else 16.sp, FontWeight.Medium, colors.secondaryText),
                        modifier = Modifier.padding(bottom = if (compact) 6.dp else 10.dp),
                    )
                }
            } else Box(Modifier)
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (scene.isDemo) SceneChip(SceneTexts.DEMO, colors.caution, colors, strong = true)
                if (scene.slippery) {
                    SceneChip(
                        listOfNotNull(SceneTexts.weather(scene.weather), SceneTexts.SLIPPERY).joinToString(" · "),
                        colors.caution, colors,
                    )
                }
                if (!scene.visionActive && !scene.isDemo && !compact) SceneChip(SceneTexts.NO_CAMERA, colors.secondaryText, colors)
            }
        }

        SceneTexts.alertCaption(scene)?.let { caption ->
            val tone = if (SceneTexts.alertIsSevere(scene)) colors.warning else colors.caution
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = pad)) {
                Text(
                    caption,
                    style = textStyle(if (compact) 14.sp else 18.sp, FontWeight.SemiBold, Color.White),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(tone.copy(alpha = 0.92f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SceneChip(text: String, tone: Color, colors: SceneColors, strong: Boolean = false) {
    Text(
        text,
        style = textStyle(14.sp, FontWeight.SemiBold, if (strong) Color.White else tone),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .background(if (strong) tone else colors.chip.copy(alpha = 0.88f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

// ---------------------------------------------------------------- çizim yardımcıları

private const val NEAR_M = -4f
private const val FAR_M = 140f

private fun DrawScope.quad(pr: ScenePerspective, l0: Float, l1: Float, dNear: Float, dFar: Float, color: Color) {
    val p = Path().apply {
        moveTo(pr.x(l0, dNear), pr.y(dNear))
        lineTo(pr.x(l1, dNear), pr.y(dNear))
        lineTo(pr.x(l1, dFar), pr.y(dFar))
        lineTo(pr.x(l0, dFar), pr.y(dFar))
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.quadBrush(pr: ScenePerspective, l0: Float, l1: Float, dNear: Float, dFar: Float, brush: Brush) {
    val p = Path().apply {
        moveTo(pr.x(l0, dNear), pr.y(dNear))
        lineTo(pr.x(l1, dNear), pr.y(dNear))
        lineTo(pr.x(l1, dFar), pr.y(dFar))
        lineTo(pr.x(l0, dFar), pr.y(dFar))
        close()
    }
    drawPath(p, brush)
}

private fun DrawScope.drawBackdrop(c: SceneColors, pr: ScenePerspective) {
    drawRect(Brush.verticalGradient(listOf(c.skyTop, c.skyHorizon), startY = 0f, endY = pr.horizonY))
    drawRect(c.skyHorizon, topLeft = Offset(0f, pr.horizonY), size = androidx.compose.ui.geometry.Size(size.width, size.height - pr.horizonY))
}

/** Şerit merkezimizin yanal kayması (m): araç sağa kaydıkça şeritler sola akar. */
private fun laneShiftM(s: SurroundScene): Float = -(s.laneOffsetFraction ?: 0f) * s.laneWidthM

private fun DrawScope.drawRoad(s: SurroundScene, c: SceneColors, pr: ScenePerspective, phase: Float) {
    val w = s.laneWidthM
    val shift = laneShiftM(s)
    // Yol yüzeyi: 3 şerit (bizimki + iki yan), uzakta solar.
    quadBrush(
        pr, shift - 1.5f * w - 0.6f, shift + 1.5f * w + 0.6f, NEAR_M, FAR_M,
        Brush.verticalGradient(listOf(c.roadFar, c.roadNear), startY = pr.horizonY, endY = size.height),
    )
    quad(pr, shift - 0.5f * w, shift + 0.5f * w, NEAR_M, 70f, c.ownLaneTint)

    // Şerit algılanmadıysa çizgiler silik (stilize yol); algılandıysa net ve gerçek konumda.
    val alpha = if (s.laneDetected) 0.9f else 0.38f
    val lineColor = c.line.copy(alpha = alpha)
    val lineM = 0.16f
    // Dış kenarlar düz.
    for (edge in floatArrayOf(-1.5f, 1.5f)) {
        val l = shift + edge * w
        quad(pr, l - lineM / 2, l + lineM / 2, NEAR_M, FAR_M, lineColor.copy(alpha = alpha * 0.7f))
    }
    // İç çizgiler kesikli ve hızla akar. Şerit uyarısı tarafı turuncu, düz ve kalın.
    for (side in floatArrayOf(-0.5f, 0.5f)) {
        val l = shift + side * w
        val alertHere = (side < 0 && s.laneAlert == SceneSide.LEFT) || (side > 0 && s.laneAlert == SceneSide.RIGHT)
        if (alertHere) {
            quad(pr, l - 0.17f, l + 0.17f, NEAR_M, 60f, c.caution)
        } else {
            StripeFlow.dashes(phase, NEAR_M, FAR_M).forEach { (a, b) ->
                quad(pr, l - lineM / 2, l + lineM / 2, a, b, lineColor)
            }
        }
    }
}

private fun DrawScope.drawBlindSpots(s: SurroundScene, c: SceneColors, pr: ScenePerspective) {
    val w = s.laneWidthM
    val shift = laneShiftM(s)
    fun band(centerL: Float) {
        quadBrush(
            pr, centerL - 0.5f * w + 0.2f, centerL + 0.5f * w - 0.2f, NEAR_M, 7f,
            Brush.verticalGradient(
                listOf(c.warning.copy(alpha = 0.05f), c.warning.copy(alpha = 0.55f)),
                startY = pr.y(7f), endY = pr.y(NEAR_M),
            ),
        )
    }
    // Veri yoksa (null) hiçbir şey çizilmez.
    if (s.blindSpotLeft == true) band(shift - w)
    if (s.blindSpotRight == true) band(shift + w)
}

private fun DrawScope.drawLeadBand(s: SurroundScene, c: SceneColors, pr: ScenePerspective) {
    val d = s.leadDistanceM ?: return
    if (s.leadAlert == SceneAlertLevel.NONE) return
    val tone = if (s.leadAlert == SceneAlertLevel.WARNING) c.warning else c.caution
    val w = s.laneWidthM
    val shift = laneShiftM(s)
    // Bizden öndeki araca kadar şerit renklenir; aracın hemen arkasında belirgin bir çizgi.
    quadBrush(
        pr, shift - 0.5f * w + 0.15f, shift + 0.5f * w - 0.15f, 0.5f, d,
        Brush.verticalGradient(listOf(tone.copy(alpha = 0.32f), tone.copy(alpha = 0.06f)), startY = pr.y(d), endY = pr.y(0.5f)),
    )
    quad(pr, shift - 0.5f * w + 0.15f, shift + 0.5f * w - 0.15f, (d - 1.2f).coerceAtLeast(0.5f), (d - 0.4f).coerceAtLeast(0.6f), tone)
}

private data class Footprint(val widthM: Float, val lengthM: Float, val heightM: Float)

private fun footprint(k: SceneObjectKind) = when (k) {
    SceneObjectKind.CAR -> Footprint(1.8f, 4.4f, 1.5f)
    SceneObjectKind.HEAVY -> Footprint(2.5f, 10f, 3.2f)
    SceneObjectKind.MOTORCYCLE -> Footprint(0.8f, 2.1f, 1.4f)
    SceneObjectKind.BICYCLE -> Footprint(0.6f, 1.8f, 1.6f)
    SceneObjectKind.PEDESTRIAN -> Footprint(0.6f, 0.6f, 1.7f)
}

private fun DrawScope.drawObject(o: SceneObject, s: SurroundScene, c: SceneColors, pr: ScenePerspective) {
    val fp = footprint(o.kind)
    val d = o.distanceM
    val l = o.lateralM
    val highlightTone = when {
        !o.highlighted -> null
        s.leadAlert == SceneAlertLevel.WARNING -> c.warning
        else -> c.caution
    }
    val body = highlightTone ?: c.objectBody
    val top = highlightTone?.copy(alpha = 0.75f) ?: c.objectTop
    // 2.5B: üst yüzey yükseklikle orantılı yukarı kaydırılır (sade, eğimli bakış).
    val lift = pr.metersToPx(fp.heightM * 0.35f, d)
    val hw = fp.widthM / 2f

    when (o.kind) {
        SceneObjectKind.CAR, SceneObjectKind.HEAVY -> {
            quad(pr, l - hw, l + hw, d, d + fp.lengthM, body)
            translateUp(lift) {
                if (o.kind == SceneObjectKind.CAR) {
                    quad(pr, l - hw * 0.78f, l + hw * 0.78f, d + 0.9f, d + 3.1f, top)
                } else {
                    quad(pr, l - hw * 0.92f, l + hw * 0.92f, d + 0.2f, d + 7.4f, top) // yük kasası
                    quad(pr, l - hw * 0.85f, l + hw * 0.85f, d + 7.9f, d + 9.7f, top.copy(alpha = top.alpha * 0.7f)) // kabin
                }
            }
        }
        SceneObjectKind.MOTORCYCLE -> {
            quad(pr, l - hw, l + hw, d, d + fp.lengthM, body)
            val cx = pr.x(l, d + fp.lengthM * 0.55f)
            val cy = pr.y(d + fp.lengthM * 0.55f) - lift
            drawCircle(top, radius = pr.metersToPx(0.36f, d), center = Offset(cx, cy))
        }
        SceneObjectKind.BICYCLE -> {
            val r = pr.metersToPx(0.33f, d)
            val a = Offset(pr.x(l, d + 0.3f), pr.y(d + 0.3f))
            val b = Offset(pr.x(l, d + 1.5f), pr.y(d + 1.5f))
            drawCircle(body, radius = r, center = a, style = Stroke(width = (r * 0.35f).coerceAtLeast(1.5f)))
            drawCircle(body, radius = r * 0.9f, center = b, style = Stroke(width = (r * 0.35f).coerceAtLeast(1.5f)))
            drawLine(top, a, Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f - lift), strokeWidth = (r * 0.4f).coerceAtLeast(2f), cap = StrokeCap.Round)
            drawCircle(top, radius = r * 0.55f, center = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f - lift * 1.6f))
        }
        SceneObjectKind.PEDESTRIAN -> {
            val base = Offset(pr.x(l, d), pr.y(d))
            val h = pr.metersToPx(fp.heightM, d)
            val bw = pr.metersToPx(0.42f, d).coerceAtLeast(3f)
            drawLine(body, base, Offset(base.x, base.y - h * 0.62f), strokeWidth = bw, cap = StrokeCap.Round)
            drawCircle(top, radius = bw * 0.62f, center = Offset(base.x, base.y - h * 0.62f - bw * 0.9f))
        }
    }
}

private inline fun DrawScope.translateUp(dy: Float, block: DrawScope.() -> Unit) {
    drawContext.transform.translate(0f, -dy)
    block()
    drawContext.transform.translate(0f, dy)
}

private fun DrawScope.drawDistanceLabels(s: SurroundScene, pr: ScenePerspective, m: TextMeasurer, style: TextStyle, c: SceneColors) {
    // Yalnız en yakın birkaç nesne; kalabalık etiket dikkat dağıtır.
    s.objects.filter { it.distanceM in 2f..80f }.sortedBy { it.distanceM }.take(3).forEach { o ->
        val tone = if (o.highlighted) (if (s.leadAlert == SceneAlertLevel.WARNING) c.warning else c.caution) else c.secondaryText
        val layout = m.measure(SceneTexts.distance(o.distanceM), style.copy(color = tone))
        val fp = footprint(o.kind)
        val x = pr.x(o.lateralM + fp.widthM / 2f, o.distanceM) + 8f
        val y = pr.y(o.distanceM) - layout.size.height
        if (x + layout.size.width < size.width && y > pr.horizonY) drawText(layout, topLeft = Offset(x, y))
    }
}

private fun DrawScope.drawEgo(c: SceneColors, pr: ScenePerspective) {
    // Sade 2B kama (ok başı): 3B araç modeli YOK.
    val cx = pr.centerX
    val y = pr.egoY
    val w = pr.metersToPx(1.9f, 0f)
    val h = w * 1.05f
    val p = Path().apply {
        moveTo(cx, y - h * 0.55f)
        lineTo(cx + w / 2f, y + h * 0.45f)
        lineTo(cx, y + h * 0.18f)
        lineTo(cx - w / 2f, y + h * 0.45f)
        close()
    }
    drawPath(p, c.ego)
    drawPath(p, c.egoEdge.copy(alpha = 0.85f), style = Stroke(width = 2.5f))
}

private fun DrawScope.drawPrecip(w: SceneWeather, tMs: Long, c: SceneColors) {
    val n = PrecipField.count(w)
    if (n == 0) return
    val color = c.precip.copy(alpha = if (w == SceneWeather.SNOW) 0.55f else 0.32f)
    for (i in 0 until n) {
        val (nx, ny) = PrecipField.position(i, tMs, w)
        val x = nx * size.width
        val y = ny * size.height
        if (w == SceneWeather.SNOW) {
            drawCircle(color, radius = 2f + 2.5f * PrecipField.hash01(i, 4), center = Offset(x, y))
        } else {
            val len = size.height * 0.035f
            drawLine(color, Offset(x, y), Offset(x - len * 0.25f, y + len), strokeWidth = 1.6f, cap = StrokeCap.Round)
        }
    }
}
