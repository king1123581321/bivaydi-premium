package com.bivaydi.premium.feature.launcher

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.LocalMapFrameReporter
import com.bivaydi.premium.core.ui.LocalOnCluster
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * Aracın kendi göstergesindeki BYD harita penceresi için görünüm (DiLink 5 "shared_…_0" / "_1" ekranı).
 * BYD hız, kW, batarya, menzil ve vitesi zaten kendi alanlarında gösterir; burada TEKRAR EDİLMEZ.
 * Pencereyi harita doldurur; bilgi, BYD okumalarından uzak güvenli bölgeye ([ClusterGeometry.safeArea]) sığdırılır.
 *
 * Pencere hiçbir zaman boş kalmaz: harita (Leaflet / DiPlay) [ClusterFallbackPolicy.TIMEOUT_MS] içinde kare
 * üretmezse WebView'siz, Compose ile çizilmiş vektör yedek (yol + rota oku + hız/varış kartı) görünür; harita
 * altta yüklenmeye devam eder ve ilk karesi gelince yedek kalkar. Renkler [p] paletinden (duvar kâğıdını izleyebilir).
 */
@Composable
fun BydClusterWindow(
    p: ApplePalette,
    nav: NavSummary,
    mapSlot: MapSlot,
    modifier: Modifier = Modifier,
    /** Yalnız yedek çizimde gösterilir (GPS hızı; BYD'nin kendi hız alanı ayrıca görünür). null = gösterme. */
    speedKmh: Float? = null,
) {
    val onCluster = LocalOnCluster.current
    // Kaynak başına "kare üretiyor mu" (Leaflet karo + çizim, DiPlay akışı).
    val readySources = remember { mutableStateMapOf<String, Boolean>() }
    val reporter: (String, Boolean) -> Unit = remember { { src, ready -> readySources[src] = ready } }
    val mapReady = readySources.values.any { it }
    val startedAt = remember { SystemClock.elapsedRealtime() }
    var now by remember { mutableLongStateOf(startedAt) }
    LaunchedEffect(mapReady) {
        if (!mapReady) {
            val wait = ClusterFallbackPolicy.remainingMs(false, startedAt, SystemClock.elapsedRealtime())
            if (wait > 0L) delay(wait)
        }
        now = SystemClock.elapsedRealtime()
    }
    val fallback = ClusterFallbackPolicy.showFallback(mapReady, startedAt, now)
    if (onCluster) {
        LaunchedEffect(fallback, mapReady) {
            ClusterDiagnostics.content(if (fallback) ClusterContentMode.FALLBACK else ClusterContentMode.MAP, mapReady)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(if (p.dark) Color.Black else Color(0xFFE9EDF2))) {
        val w = maxWidth
        val h = maxHeight
        CompositionLocalProvider(LocalMapFrameReporter provides reporter) {
            mapSlot(Modifier.fillMaxSize(), !p.dark)
        }
        if (fallback) ClusterVectorMap(p, nav.instruction?.maneuver, nav.instruction?.distanceMeters, Modifier.fillMaxSize())
        // Okunurluk için kenarlara doğru kararan örtü (BYD okumaları kenarlarda)
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.55f), 0.3f to Color.Transparent,
                    0.7f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f),
                ),
            ),
        )
        val safe = ClusterGeometry.safeArea(w.value, h.value)
        val safeW = w * safe.width
        val left = w * safe.left
        val ins = nav.instruction
        Column(
            Modifier.offset(x = left, y = h * safe.top).width(safeW),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (ins != null) {
                // Manevra kapsülü: kart + 1dp kenar, vurgu renginde manevra kutusu, tabular rakam
                Row(
                    Modifier.clusterPill(p, 18.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.blue),
                        contentAlignment = Alignment.Center,
                    ) { TurnGlyph(ins.maneuver, Color.White, Modifier.size(28.dp)) }
                    Column {
                        if (nav.fromCarPlay) SourceTag(p)
                        Text(distanceText(ins.distanceMeters), style = textStyle(22.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                        if (ins.street.isNotBlank()) {
                            Text(
                                ins.street, style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else if (nav.fromCarPlay && !nav.sourceText.isNullOrBlank()) {
                // CarPlay talimatı manevra/mesafe olarak ayrıştırılamadı: metni olduğu gibi göster (ok uydurulmaz).
                Column(
                    Modifier.clusterPill(p, 18.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SourceTag(p)
                    Text(
                        nav.sourceText, style = textStyle(MinLabelSize, FontWeight.SemiBold, p.label),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            nav.cameraAheadM?.let {
                // Dikkat: hız kamerası (turuncu)
                Text(
                    "HIZ KAMERASI · $it m",
                    style = textStyle(MinLabelSize, FontWeight.Bold, Color.Black), maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(p.orange)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            if (fallback) FallbackCard(p, nav, speedKmh)
        }
        // Alt: varış · kalan km · süre (yalnız rota varken; yedek çizimde kartın içinde)
        val etaLine = etaParts(nav)
        if (!fallback && etaLine.isNotEmpty()) {
            Row(
                Modifier.offset(x = left, y = h * 0.66f).width(safeW).height(28.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    etaLine,
                    style = textStyle(MinLabelSize, FontWeight.SemiBold, p.label),
                    modifier = Modifier.clusterPill(p, 14.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun etaParts(nav: NavSummary): String = listOfNotNull(
    nav.eta,
    nav.remainingKm?.let { "%.1f km".format(it).replace('.', ',') },
    nav.remainingMin?.let { "$it dk" },
).joinToString("  ·  ")

/** Yedek çizimde hız + varış kartı (harita yokken de bir bakışta bilgi). */
@Composable
private fun FallbackCard(p: ApplePalette, nav: NavSummary, speedKmh: Float?) {
    Column(
        Modifier.clusterPill(p, 18.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (speedKmh != null) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${speedKmh.toInt().coerceAtLeast(0)}", style = displayNumber(40.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                Text("km/s", style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), maxLines = 1,
                    modifier = Modifier.padding(bottom = 6.dp))
            }
        }
        val eta = etaParts(nav)
        Text(
            eta.ifEmpty { "Rota yok" },
            style = textStyle(MinLabelSize, FontWeight.SemiBold, if (eta.isEmpty()) p.secondaryLabel else p.label),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text("Harita yükleniyor · yedek görünüm", style = textStyle(11.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
    }
}

/**
 * WebView'siz vektör mini harita: perspektif yol, şerit çizgileri, rota şeridi (vurgu rengi) manevra yönüne kıvrılır,
 * altta araç işareti. Mesafe azaldıkça kıvrım aşağı yaklaşır. Hiçbir ağ/harita kaynağı gerektirmez.
 */
@Composable
fun ClusterVectorMap(p: ApplePalette, maneuver: Maneuver?, distanceMeters: Int?, modifier: Modifier = Modifier) {
    val sky = if (p.dark) listOf(Color(0xFF0B1020), Color(0xFF161C2A)) else listOf(Color(0xFFCFD8E3), Color(0xFFF2F4F7))
    val road = if (p.dark) Color(0xFF2A3140) else Color(0xFFB7C0CC)
    val edge = if (p.dark) Color(0xFF59627A) else Color(0xFF8792A2)
    val accent = p.blue
    Canvas(modifier.background(Brush.verticalGradient(sky))) {
        val cw = size.width
        val ch = size.height
        val horizonY = ch * 0.22f
        val cx = cw / 2f
        // Yol yamuğu
        val roadPath = Path().apply {
            moveTo(cx - cw * 0.30f, ch); lineTo(cx - cw * 0.03f, horizonY)
            lineTo(cx + cw * 0.03f, horizonY); lineTo(cx + cw * 0.30f, ch); close()
        }
        drawPath(roadPath, road)
        val edgeW = maxOf(2f, cw * 0.004f)
        drawLine(edge, Offset(cx - cw * 0.30f, ch), Offset(cx - cw * 0.03f, horizonY), edgeW)
        drawLine(edge, Offset(cx + cw * 0.30f, ch), Offset(cx + cw * 0.03f, horizonY), edgeW)
        drawLine(
            edge.copy(alpha = 0.8f), Offset(cx, ch), Offset(cx, horizonY), edgeW,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(ch * 0.06f, ch * 0.05f)),
        )
        // Rota şeridi
        val routeW = maxOf(6f, cw * 0.022f)
        val stroke = Stroke(routeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val near = 1f - ((distanceMeters ?: 1000).coerceIn(0, 1000) / 1000f)
        val bendY = ch * (0.40f + 0.30f * near)
        val start = Offset(cx, ch * 0.98f)
        val route = Path().apply { moveTo(start.x, start.y) }
        when (maneuver) {
            null, Maneuver.STRAIGHT -> route.lineTo(cx, horizonY + ch * 0.04f)
            Maneuver.ARRIVE -> route.lineTo(cx, bendY)
            Maneuver.UTURN -> {
                route.lineTo(cx, bendY)
                route.cubicTo(cx, bendY - ch * 0.16f, cx - cw * 0.10f, bendY - ch * 0.16f, cx - cw * 0.10f, bendY)
                route.lineTo(cx - cw * 0.10f, bendY + ch * 0.12f)
            }
            else -> {
                val deg = when (maneuver) {
                    Maneuver.LEFT -> -90f; Maneuver.RIGHT -> 90f
                    Maneuver.SLIGHT_LEFT -> -45f; Maneuver.SLIGHT_RIGHT -> 45f
                    Maneuver.SHARP_LEFT -> -135f; Maneuver.SHARP_RIGHT -> 135f
                    Maneuver.ROUNDABOUT -> 90f
                    else -> 0f
                }
                val rad = Math.toRadians(deg.toDouble())
                val len = cw * 0.22f
                route.lineTo(cx, bendY)
                val end = Offset(cx + (sin(rad) * len).toFloat(), bendY - (cos(rad) * len).toFloat() * 0.45f)
                route.quadraticBezierTo(cx, bendY - ch * 0.08f, end.x, end.y)
                if (maneuver == Maneuver.ROUNDABOUT) drawCircle(accent, ch * 0.07f, Offset(cx, bendY - ch * 0.05f), style = Stroke(routeW * 0.6f))
            }
        }
        drawPath(route, accent.copy(alpha = 0.35f), style = Stroke(routeW * 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(route, accent, style = stroke)
        if (maneuver == Maneuver.ARRIVE) drawCircle(Color(0xFFFF453A), routeW * 1.4f, Offset(cx, bendY))
        // Araç işareti
        val carS = ch * 0.07f
        val car = Path().apply {
            moveTo(cx, ch * 0.86f - carS); lineTo(cx + carS * 0.7f, ch * 0.86f + carS * 0.6f)
            lineTo(cx, ch * 0.86f + carS * 0.25f); lineTo(cx - carS * 0.7f, ch * 0.86f + carS * 0.6f); close()
        }
        drawPath(car, Color.White)
        drawPath(car, accent, style = Stroke(maxOf(2f, carS * 0.12f), join = StrokeJoin.Round))
    }
}

/** "CARPLAY" kaynak etiketi (yönlendirme CarPlay bildiriminden geliyorsa). */
@Composable
private fun SourceTag(p: ApplePalette) {
    Text("CARPLAY", style = textStyle(11.sp, FontWeight.Bold, p.secondaryLabel), maxLines = 1)
}

/** Gösterge kapsülü: harita üstünde okunur kart (%92) + 1dp kenar; renkler paletten (gece/gündüz ya da duvar kâğıdı). */
private fun Modifier.clusterPill(p: ApplePalette, corner: Dp): Modifier {
    val shape = RoundedCornerShape(corner)
    return this.clip(shape).background(p.surface.copy(alpha = 0.92f)).border(1.dp, p.border, shape)
}
