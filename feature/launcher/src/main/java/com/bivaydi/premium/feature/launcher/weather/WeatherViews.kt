package com.bivaydi.premium.feature.launcher.weather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.perf.RuntimePace
import com.bivaydi.premium.core.vehicle.settings.ClockFormat
import com.bivaydi.premium.core.vehicle.settings.UnitPrefs
import com.bivaydi.premium.core.vehicle.settings.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// =====================================================================================================================
// Hava görünümlerinin ortak parçaları (widget'lar + tam ekran "Hava" sayfası). Arka planlar Canvas ile çizilir;
// animasyon yalnız park/şarjda, ön planda, ekran açık ve cihaz ısınmamışken (RuntimePace) ~20 kare/sn; sürüşte sabit kare.
// =====================================================================================================================

/** Renkli hava yüzeyleri üstündeki yazı renkleri (gökyüzü her temada koyu-renkli: beyaz yazı). */
internal object WxInk {
    val Primary = Color.White
    val Secondary = Color.White.copy(alpha = 0.82f)
    val Tertiary = Color.White.copy(alpha = 0.62f)
}

private const val FRAME_MS = 50L

/** Önbellekteki raporu (açılışta diskten, IO'da) ve dakikada bir ilerleyen "şimdi"yi verir. */
@Composable
internal fun rememberWeatherReport(): WeatherReport? {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { WeatherRepository.init(ctx) } }
    val r by WeatherRepository.report.collectAsState()
    return r
}

/** Dakikada bir yenilenen UNIX saniyesi (yeniden çizim yalnız dakika değişince). */
@Composable
internal fun rememberNowSec(): Long {
    val minute = rememberClockText("yyyyMMddHHmm")
    return remember(minute) { System.currentTimeMillis() / 1000 }
}

/** Canlı arka plan animasyonu açık mı: sürüşte, arka planda, ekran kapalıyken ve ısınmada kapalı. */
@Composable
internal fun rememberWxAnimate(driving: Boolean): Boolean {
    val fg by RuntimePace.foreground.collectAsState()
    val on by RuntimePace.screenOn.collectAsState()
    val hot by RuntimePace.thermal.collectAsState()
    return !driving && fg && on && hot < RuntimePace.THERMAL_MODERATE
}

/**
 * Ortam zamanı (sn). Animasyon kapalıyken sabit kalır (tek kare). Yalnız çizim evresinde okunur: bileşim yeniden
 * kurulmaz, yalnız Canvas yeniden çizilir.
 */
@Composable
internal fun rememberAmbientTime(animate: Boolean): State<Float> = produceState(0f, animate) {
    if (!animate) return@produceState
    val start = System.nanoTime()
    val base = value
    while (true) {
        delay(RuntimePace.scaled(FRAME_MS, maxFactor = 4))
        value = base + (System.nanoTime() - start) / 1_000_000_000f
    }
}

// ------------------------------------------------------------------ simgeler ve renkler

internal fun wxIcon(code: Int, isDay: Boolean = true): ImageVector = when (WeatherInsights.kind(code)) {
    WxKind.CLEAR -> if (isDay) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay
    WxKind.PARTLY -> if (isDay) Icons.Rounded.WbCloudy else Icons.Rounded.NightsStay
    WxKind.CLOUDY -> Icons.Rounded.Cloud
    WxKind.FOG -> Icons.Rounded.Visibility
    WxKind.DRIZZLE -> Icons.Rounded.Grain
    WxKind.RAIN -> Icons.Rounded.Umbrella
    WxKind.SNOW -> Icons.Rounded.AcUnit
    WxKind.STORM -> Icons.Rounded.Thunderstorm
}

internal fun hazardIcon(h: RoadHazard): ImageVector = when (h) {
    RoadHazard.ICE -> Icons.Rounded.AcUnit
    RoadHazard.FOG -> Icons.Rounded.Visibility
    RoadHazard.WIND -> Icons.Rounded.Air
    RoadHazard.UV -> Icons.Rounded.WbSunny
    RoadHazard.AIR -> Icons.Rounded.Masks
}

/** Risk rengi: yeşil iyi, sarı-turuncu düşük, turuncu orta, kırmızı yüksek (anlam renkleri paletten). */
internal fun riskColor(level: RiskLevel, p: ApplePalette): Color = when (level) {
    RiskLevel.UNKNOWN -> p.gray
    RiskLevel.NONE -> p.green
    RiskLevel.LOW -> lerp(p.green, p.orange, 0.55f)
    RiskLevel.MEDIUM -> p.orange
    RiskLevel.HIGH -> p.red
}

/** Sıcaklık → renk (Apple Hava aralık çubuğu gibi soğuk mavi → sıcak kırmızı). */
internal fun tempColor(c: Double, p: ApplePalette): Color {
    val stops = listOf(-10.0 to p.indigo, 0.0 to p.teal, 10.0 to p.green, 20.0 to lerp(p.green, p.orange, 0.6f), 28.0 to p.orange, 36.0 to p.red)
    if (c <= stops.first().first) return stops.first().second
    for (i in 1 until stops.size) {
        val (t1, c1) = stops[i]
        if (c <= t1) {
            val (t0, c0) = stops[i - 1]
            return lerp(c0, c1, ((c - t0) / (t1 - t0)).toFloat())
        }
    }
    return stops.last().second
}

// ------------------------------------------------------------------ gökyüzü arka planı

/** Gökyüzü degradesi (üst → alt) evre ve hava türüne göre. */
internal fun skyColors(phase: SkyPhase.Kind, kind: WxKind): Pair<Color, Color> {
    val grey = kind == WxKind.CLOUDY || kind == WxKind.FOG || kind == WxKind.RAIN || kind == WxKind.DRIZZLE ||
        kind == WxKind.STORM || kind == WxKind.SNOW
    return when (phase) {
        SkyPhase.Kind.DAY -> if (grey) Color(0xFF3F5468) to Color(0xFF6F8296) else Color(0xFF1D5FCC) to Color(0xFF4F95E0)
        SkyPhase.Kind.DAWN -> if (grey) Color(0xFF3A3F5C) to Color(0xFF8A6F78) else Color(0xFF34397A) to Color(0xFFD9835E)
        SkyPhase.Kind.DUSK -> if (grey) Color(0xFF2C2F4A) to Color(0xFF6E5468) else Color(0xFF26295E) to Color(0xFFB8576A)
        SkyPhase.Kind.NIGHT -> if (grey) Color(0xFF0E1320) to Color(0xFF283040) else Color(0xFF060A1C) to Color(0xFF18204A)
    }
}

/** Sabit tohumlu sözde rastgele (her karede aynı konumlar; tahsis yok). */
private fun hash(i: Int, salt: Int): Float {
    var x = i * 374_761_393 + salt * 668_265_263
    x = (x xor (x ushr 13)) * 1_274_126_177
    return ((x xor (x ushr 16)) and 0xFFFF) / 65_535f
}

/**
 * Canlı gökyüzü: degrade + yıldızlar (gece) + güneş/ay yayı + bulutlar + yağmur/kar/sis + alt okunurluk perdesi.
 * [dim]: veri widget'larında yazı okunurluğu için ek karartma (0–0.6). [arc] güneş/ay yayını çizer.
 */
@Composable
internal fun SkyBackground(
    phase: SkyPhase,
    kind: WxKind,
    time: State<Float>,
    modifier: Modifier = Modifier,
    dim: Float = 0f,
    arc: Boolean = true,
) {
    val (top, bottom) = remember(phase.kind, kind) { skyColors(phase.kind, kind) }
    val night = phase.kind == SkyPhase.Kind.NIGHT
    Box(
        modifier.drawWithCache {
            val sky = Brush.verticalGradient(listOf(top, bottom))
            val scrim = Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.32f + dim * 0.3f))
            val dimColor = Color.Black.copy(alpha = dim)
            onDrawBehind {
                val t = time.value
                drawRect(sky)
                if (night && (kind == WxKind.CLEAR || kind == WxKind.PARTLY)) stars(t)
                if (arc) sunMoonArc(phase)
                when (kind) {
                    WxKind.PARTLY -> clouds(t, 2, 0.20f)
                    WxKind.CLOUDY -> clouds(t, 4, 0.26f)
                    WxKind.FOG -> fogBands(t)
                    WxKind.DRIZZLE -> { clouds(t, 3, 0.22f); rain(t, 22, 0.7f) }
                    WxKind.RAIN -> { clouds(t, 4, 0.24f); rain(t, 44, 1f) }
                    WxKind.STORM -> { clouds(t, 4, 0.30f); rain(t, 56, 1.2f); lightning(t) }
                    WxKind.SNOW -> { clouds(t, 3, 0.22f); snow(t) }
                    WxKind.CLEAR -> Unit
                }
                drawRect(scrim)
                if (dim > 0f) drawRect(dimColor)
            }
        },
    )
}

private fun DrawScope.stars(t: Float) {
    val n = 36
    for (i in 0 until n) {
        val x = hash(i, 1) * size.width
        val y = hash(i, 2) * size.height * 0.62f
        val tw = 0.45f + 0.4f * sin(t * (0.8f + hash(i, 3)) + i).toFloat().coerceIn(-1f, 1f)
        drawCircle(Color.White.copy(alpha = tw.coerceIn(0.1f, 0.9f)), radius = 0.8.dp.toPx() + hash(i, 4) * 1.1.dp.toPx(), center = Offset(x, y))
    }
}

/** Güneş/ay yayı: üst yarıda kesik çizgili elips; gövde konumu [SkyPhase.sunFraction]/[SkyPhase.moonFraction]. */
private fun DrawScope.sunMoonArc(phase: SkyPhase) {
    val inset = size.width * 0.08f
    val rect = Rect(inset, size.height * 0.10f, size.width - inset, size.height * 0.10f + (size.height * 0.62f) * 2f)
    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx()))
    drawArc(Color.White.copy(alpha = 0.28f), 180f, 180f, false, rect.topLeft, rect.size, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))
    val f = phase.sunFraction ?: phase.moonFraction ?: return
    val a = PI * (1.0 - f)  // 180° → 0°
    val cx = rect.center.x + (rect.width / 2f) * cos(a).toFloat()
    val cy = rect.center.y - (rect.height / 2f) * sin(a).toFloat()
    val sun = phase.sunFraction != null
    val r = min(size.width, size.height) * 0.055f
    val glow = if (sun) Color(0xFFFFE08A) else Color(0xFFE6ECFF)
    drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent), Offset(cx, cy), r * 3.2f), r * 3.2f, Offset(cx, cy))
    drawCircle(if (sun) Color(0xFFFFD866) else Color(0xFFF2F4FF), r, Offset(cx, cy))
    if (!sun) drawCircle(Color.Black.copy(alpha = 0.18f), r * 0.85f, Offset(cx + r * 0.35f, cy - r * 0.15f))  // hilal gölgesi
}

private fun DrawScope.clouds(t: Float, count: Int, alpha: Float) {
    for (i in 0 until count) {
        val speed = 6f + hash(i, 7) * 8f
        val span = size.width * 1.6f
        val x = ((hash(i, 5) * span + t * speed.dp.toPx()) % span) - size.width * 0.3f
        val y = size.height * (0.12f + hash(i, 6) * 0.38f)
        val s = min(size.width, size.height) * (0.16f + hash(i, 8) * 0.12f)
        val c = Color.White.copy(alpha = alpha)
        drawCircle(c, s, Offset(x, y))
        drawCircle(c, s * 0.8f, Offset(x - s * 0.9f, y + s * 0.25f))
        drawCircle(c, s * 0.9f, Offset(x + s * 0.95f, y + s * 0.2f))
        drawRoundRect(c, Offset(x - s * 1.6f, y + s * 0.1f), Size(s * 3.4f, s * 0.9f), CornerRadius(s * 0.45f))
    }
}

private fun DrawScope.rain(t: Float, count: Int, intensity: Float) {
    val len = 14.dp.toPx() * intensity
    val stroke = 1.2.dp.toPx()
    val c = Color(0xFFBFD9FF).copy(alpha = 0.42f)
    for (i in 0 until count) {
        val speed = (420f + hash(i, 9) * 260f) * intensity
        val x0 = hash(i, 10) * (size.width + len)
        val y = ((hash(i, 11) * size.height + t * speed) % (size.height + len)) - len
        drawLine(c, Offset(x0, y), Offset(x0 - len * 0.25f, y + len), stroke, StrokeCap.Round)
    }
}

private fun DrawScope.snow(t: Float) {
    for (i in 0 until 40) {
        val speed = 18f + hash(i, 12) * 26f
        val y = ((hash(i, 13) * size.height + t * speed.dp.toPx()) % size.height)
        val x = hash(i, 14) * size.width + sin(t * 0.9f + i).toFloat() * 6.dp.toPx()
        drawCircle(Color.White.copy(alpha = 0.75f), 1.4.dp.toPx() + hash(i, 15) * 1.6.dp.toPx(), Offset(x, y))
    }
}

private fun DrawScope.fogBands(t: Float) {
    for (i in 0 until 4) {
        val y = size.height * (0.30f + i * 0.16f)
        val off = sin(t * 0.15f + i).toFloat() * size.width * 0.08f
        drawRoundRect(
            Color.White.copy(alpha = 0.10f + 0.04f * i), Offset(-size.width * 0.1f + off, y),
            Size(size.width * 1.2f, size.height * 0.09f), CornerRadius(size.height * 0.05f),
        )
    }
}

private fun DrawScope.lightning(t: Float) {
    // Her ~7 sn'de bir kısa, yumuşak parlama (göz yormaz).
    val phase = (t % 7f)
    if (phase < 0.18f) drawRect(Color.White.copy(alpha = (0.18f - phase) * 0.9f))
}

/**
 * Yol arka planı: koyu asfalt degradesi + perspektifte şerit çizgileri; park hâlinde kesik çizgiler yavaşça akar.
 * Üstte genel risk renginde hafif hale.
 */
@Composable
internal fun RoadBackground(level: RiskLevel, palette: ApplePalette, time: State<Float>, modifier: Modifier = Modifier) {
    val glow = riskColor(level, palette)
    Box(
        modifier.drawWithCache {
            val asphalt = Brush.verticalGradient(listOf(Color(0xFF1A1F27), Color(0xFF0C0F14)))
            val halo = Brush.radialGradient(listOf(glow.copy(alpha = 0.30f), Color.Transparent), Offset(size.width * 0.85f, 0f), size.width * 0.8f)
            val horizonY = size.height * 0.30f
            val vx = size.width * 0.62f
            val edgeL = Path().apply { moveTo(vx - 6f, horizonY); lineTo(size.width * 0.10f, size.height); lineTo(size.width * 0.02f, size.height); lineTo(vx - 10f, horizonY); close() }
            val edgeR = Path().apply { moveTo(vx + 6f, horizonY); lineTo(size.width * 1.10f, size.height); lineTo(size.width * 1.18f, size.height); lineTo(vx + 10f, horizonY); close() }
            onDrawBehind {
                drawRect(asphalt)
                drawRect(halo)
                drawPath(edgeL, Color.White.copy(alpha = 0.10f))
                drawPath(edgeR, Color.White.copy(alpha = 0.10f))
                // Orta şerit: perspektifte kesik çizgiler (t ile akar)
                val t = time.value
                val n = 7
                for (i in 0 until n) {
                    val k = ((i + (t * 0.35f) % 1f) / n)
                    val k2 = k + 0.5f / n
                    val y1 = horizonY + (size.height - horizonY) * k * k
                    val y2 = horizonY + (size.height - horizonY) * k2 * k2
                    val x1 = vx + (size.width * 0.64f - vx) * k * k
                    val x2 = vx + (size.width * 0.64f - vx) * k2 * k2
                    drawLine(Color.White.copy(alpha = 0.10f + 0.20f * k), Offset(x1, y1), Offset(x2, y2), (1f + 5f * k) * density, StrokeCap.Round)
                }
                drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.10f), 1f to Color.Black.copy(alpha = 0.35f)))
            }
        },
    )
}

// ------------------------------------------------------------------ küçük metin yardımcıları

@Composable
internal fun WxEyebrow(text: String, color: Color = WxInk.Secondary, modifier: Modifier = Modifier) =
    Text(text, style = eyebrow(TypeScale.Eyebrow, color), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
internal fun WxText(
    text: String,
    size: TextUnit = TypeScale.Callout,
    color: Color = WxInk.Primary,
    weight: FontWeight = FontWeight.Medium,
    maxLines: Int = 1,
    modifier: Modifier = Modifier,
    align: TextAlign? = null,
) = Text(
    text, style = textStyle(size, weight, color).let { if (align != null) it.copy(textAlign = align) else it },
    maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier,
)

// ------------------------------------------------------------------ saatlik eğri

/**
 * Saatlik şerit: üstte sıcaklık, ortada eğri (Canvas), altta yağış olasılığı çubukları + simge + saat.
 * Eğri noktaları sütun ortalarına hizalıdır. [ink] yazı rengi (renkli yüzeyde beyaz, camda palet).
 */
@Composable
internal fun HourlyChart(
    hours: List<WxHour>,
    r: WeatherReport,
    units: UnitPrefs,
    palette: ApplePalette,
    modifier: Modifier = Modifier,
    ink: Color = WxInk.Primary,
    sub: Color = WxInk.Secondary,
    showProb: Boolean = false,
) {
    if (hours.isEmpty()) return
    val norm = remember(hours) { WeatherInsights.normalize(hours.map { it.tempC }) }
    val rain = palette.teal
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val n = hours.size
            val colW = size.width / n
            val topY = 30.dp.toPx()
            val botY = size.height - 64.dp.toPx()
            if (botY <= topY) return@Canvas
            // yağış olasılığı çubukları (simge bandının arkasında)
            val barBase = size.height - 20.dp.toPx()
            val barMax = 40.dp.toPx()
            hours.forEachIndexed { i, h ->
                val pr = (h.precipProb ?: 0) / 100f
                if (pr >= 0.1f) {
                    val bh = barMax * pr
                    drawRoundRect(
                        rain.copy(alpha = 0.18f + 0.30f * pr), Offset(i * colW + colW * 0.22f, barBase - bh),
                        Size(colW * 0.56f, bh), CornerRadius(4.dp.toPx()),
                    )
                }
            }
            // sıcaklık eğrisi (yumuşak kübik)
            val pts = norm.mapIndexed { i, v -> Offset(i * colW + colW / 2f, botY - (botY - topY) * v) }
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val a = pts[i - 1]; val b = pts[i]
                    val mx = (a.x + b.x) / 2f
                    cubicTo(mx, a.y, mx, b.y, b.x, b.y)
                }
            }
            val lo = hours.minOf { it.tempC }; val hi = hours.maxOf { it.tempC }
            drawPath(
                path, Brush.horizontalGradient(listOf(tempColor(lo, palette), tempColor(hi, palette))),
                style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
            )
            pts.forEachIndexed { i, o ->
                drawCircle(if (i == 0) Color.White else ink.copy(alpha = 0.9f), if (i == 0) 5.dp.toPx() else 3.dp.toPx(), o)
            }
        }
        Row(Modifier.fillMaxSize()) {
            hours.forEachIndexed { i, h ->
                Column(Modifier.weight(1f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    WxText(Units.temperature(h.tempC, units), TypeScale.Callout, ink, FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (showProb && (h.precipProb ?: 0) >= 20) WxText("%${h.precipProb}", TypeScale.Footnote, rain, FontWeight.SemiBold)
                    Icon(wxIcon(h.code, h.isDay), null, tint = ink, modifier = Modifier.size(IconSize.Inline))
                    WxText(
                        if (i == 0) "Şimdi" else WeatherInsights.clock(h.timeSec, r.utcOffsetSec, units).let { if (units.clock == ClockFormat.H24) it.substringBefore(':') else it },
                        TypeScale.Footnote, sub,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ haftalık aralık

/** Apple Hava tarzı min–max çubuğu: tüm haftanın ölçeğinde; bugün için şimdiki sıcaklık noktası. */
@Composable
internal fun RangeBar(day: WxDay, scale: WeekScale, palette: ApplePalette, nowTemp: Double?, track: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.height(8.dp)) {
        val h = size.height
        drawRoundRect(track, Offset.Zero, size, CornerRadius(h / 2))
        val x0 = size.width * scale.pos(day.minC)
        val x1 = size.width * scale.pos(day.maxC)
        drawRoundRect(
            Brush.horizontalGradient(listOf(tempColor(day.minC, palette), tempColor(day.maxC, palette)), x0, x1),
            Offset(x0, 0f), Size((x1 - x0).coerceAtLeast(h), h), CornerRadius(h / 2),
        )
        if (nowTemp != null) {
            val x = size.width * scale.pos(nowTemp.coerceIn(day.minC, day.maxC))
            drawCircle(Color.Black.copy(alpha = 0.45f), h * 0.95f, Offset(x, h / 2))
            drawCircle(Color.White, h * 0.7f, Offset(x, h / 2))
        }
    }
}

@Composable
internal fun WeekList(
    r: WeatherReport,
    nowSec: Long,
    units: UnitPrefs,
    palette: ApplePalette,
    modifier: Modifier = Modifier,
    ink: Color = WxInk.Primary,
    sub: Color = WxInk.Secondary,
    track: Color = Color.White.copy(alpha = 0.16f),
) {
    val days = remember(r, nowSec / 3_600) { WeatherInsights.week(r, nowSec) }
    val scale = remember(days) { WeatherInsights.weekScale(days) }
    Column(modifier, verticalArrangement = Arrangement.SpaceEvenly) {
        days.forEachIndexed { i, d ->
            val today = i == 0
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1 + Space.Half)) {
                WxText(WeatherInsights.dayLabel(d, r, nowSec), TypeScale.Callout, ink, if (today) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.width(64.dp))
                Icon(wxIcon(d.code), null, tint = ink, modifier = Modifier.size(IconSize.Inline))
                WxText(
                    d.precipProbMax?.takeIf { it >= 20 }?.let { "%$it" } ?: "", TypeScale.Footnote, palette.teal, FontWeight.SemiBold,
                    modifier = Modifier.width(44.dp),
                )
                WxText(Units.temperature(d.minC, units), TypeScale.Callout, sub, modifier = Modifier.width(44.dp), align = TextAlign.End)
                RangeBar(d, scale, palette, if (today) r.current.tempC else null, track, Modifier.weight(1f))
                WxText(Units.temperature(d.maxC, units), TypeScale.Callout, ink, FontWeight.SemiBold, modifier = Modifier.width(44.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ yağış çubukları

@Composable
internal fun RainBars(o: RainOutlook, palette: ApplePalette, modifier: Modifier = Modifier, sub: Color = WxInk.Tertiary, labelInk: Color = WxInk.Secondary) {
    val color = if (o.snow) Color.White else palette.teal
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.Half)) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            val n = o.slots.size.coerceAtLeast(1)
            val gap = 4.dp.toPx()
            val w = (size.width - gap * (n - 1)) / n
            val base = size.height
            o.slots.forEachIndexed { i, v ->
                val x = i * (w + gap)
                val f = (v / 4.0).coerceIn(0.0, 1.0).toFloat()
                if (f <= 0.02f) {
                    drawLine(sub, Offset(x + w * 0.2f, base - 1.dp.toPx()), Offset(x + w * 0.8f, base - 1.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                } else {
                    val bh = (size.height * (0.18f + 0.82f * f)).coerceAtMost(size.height)
                    drawRoundRect(color.copy(alpha = 0.55f + 0.45f * f), Offset(x, base - bh), Size(w, bh), CornerRadius(min(w, bh) / 3f))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            WxText("Şimdi", TypeScale.Footnote, labelInk)
            WxText("+1 sa", TypeScale.Footnote, labelInk)
            WxText("+2 sa", TypeScale.Footnote, labelInk)
        }
    }
}

// ------------------------------------------------------------------ yol riskleri

/** Renkli risk rozeti (kapsül). */
@Composable
internal fun RiskBadge(level: RiskLevel, palette: ApplePalette, modifier: Modifier = Modifier) {
    val c = riskColor(level, palette)
    Box(
        modifier.clip(CircleShape).background(c.copy(alpha = 0.24f)).padding(horizontal = Space.S1 + Space.Half, vertical = Space.Half),
        contentAlignment = Alignment.Center,
    ) { WxText(level.label, TypeScale.Footnote, lerp(c, Color.White, 0.35f), FontWeight.Bold) }
}

@Composable
internal fun RiskRow(risk: RoadRisk, palette: ApplePalette, showDetail: Boolean, modifier: Modifier = Modifier, ink: Color = WxInk.Primary, sub: Color = WxInk.Secondary) {
    val c = riskColor(risk.level, palette)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1 + Space.Half)) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(c.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Icon(hazardIcon(risk.hazard), null, tint = lerp(c, Color.White, 0.25f), modifier = Modifier.size(IconSize.Inline))
        }
        Column(Modifier.weight(1f)) {
            WxText(risk.hazard.title, TypeScale.Callout, ink, FontWeight.SemiBold)
            if (showDetail) WxText(risk.detail, TypeScale.Footnote, sub)
        }
        RiskBadge(risk.level, palette)
    }
}

/** Değer + etiket kutucuğu (tam ekran ayrıntılar). */
@Composable
internal fun WxStat(label: String, value: String, note: String?, ink: Color, sub: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.Half)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.Half + 2.dp)) {
            if (icon != null) Icon(icon, null, tint = sub, modifier = Modifier.size(16.dp))
            WxEyebrow(label.uppercase(java.util.Locale("tr", "TR")), sub)
        }
        Text(value, style = displayNumber(TypeScale.Title * 1.27f, FontWeight.SemiBold, ink), maxLines = 1)
        if (note != null) WxText(note, TypeScale.Footnote, sub, maxLines = 2)
    }
}

/** Gökyüzü yayı boyutları: kart küçükse yay kapatılır (yazıyla çakışmasın). */
internal fun arcFits(w: Dp, h: Dp): Boolean = w >= 160.dp && h >= 150.dp

