1. ANALİZ VE NETLEŞTİRME
 * Hedef Platform ve Kapsam: Mevcut Android (Jetpack Compose) araç multimedya uygulamasına entegre edilecek 7 farklı Dijital Kadran (Instrument Cluster) ve 7 farklı Head-Up Display (HUD) tasarımı.
 * Teknik ve Ergonomik Kısıtlar:
   * Kadran: #0F1115 koyu zemin, tnum (sabit genişlikli) rakamlar sayesinde hız değişiminde metin titremesi olmaması, 60fps akıcı Canvas çizimi, 1–2 saniyelik bakışta (glanceable) okunabilirlik.
   * HUD: Ön cama yansıtma veya şeffaf katman kullanımı için saf siyah (#000000) zemin, cam yansıması için Ayna Modu (Mirror Flip) desteği, sürücünün görüşünü kapatmayan ultra ince yüksek kontrastlı vektörler (#FFFFFF, #30D158, #0A84FF, #FF9F0A, #FF453A).
 * Varsayımlar:
   * Telemetri verileri (hız, devir/kW, vites, yakıt/batarya, sıradaki manevra, hız sınırı, eğim) tek bir VehicleTelemetry state objesinden beslenecektir.
   * Tüm 14 tasarım, tek bir modüler Compose dosyası üzerinden tema seçimi (ClusterTheme / HudTheme) ile anlık değiştirilebilir yapıda sunulacaktır.
2. PROMPT TASARIMI VE ÖZ-ELEŞTİRİ
3 Kriterli Denetim:
 * (a) Bağlam ve Kısıtlar: HUD için saf siyah (#000000) zemin ve ön cam yansıması için yatay/dikey ayna çevirme (Mirror Flip) gereksinimi eklendi.
 * (b) Çıktı Formatı: 7+7 toplam 14 tasarımın her biri için görsel karakter, renk vurgusu ve kullanım senaryosu özeti + doğrudan derlenebilir Canvas tabanlı Compose kodu şartı kondu.
 * (c) Edge-Case ve Hata Senaryoları: Hız sınırını aşma durumunda (speed > speedLimit) görsel uyarı rengi (#FF453A), EV rejeneratif frenleme (negatif güç akışı), sıfır/boş telemetri değerleri ve tnum rakam sabitleme kapsam altına alındı.
Geliştirilmiş Final Sürümü:
Rol: Kıdemli Araç HMI Tasarımcısı ve Jetpack Compose Canvas Uzmanı.
Görev: Android Head Unit uygulaması için 7 adet Dijital Kadran (Instrument Cluster) ve 7 adet Head-Up Display (HUD) tasarımı üret ve tek dosyada değiştirilebilir Compose bileşenleri olarak kodla.

Kısıtlar:
1. Kadranlar: #0F1115 zemin, Apple Watch/CarPlay Ultra netliğinde tipografi, tnum sabit rakamlar, 60fps Canvas ark/bar çizimleri.
2. HUD'lar: #000000 saf OLED siyah zemin, cam yansıması için isMirrored (ayna modu) desteği, minimum ekran işgali, yüksek kontrast.
3. Edge-Case'ler: Hız sınırı aşımında kırmızı vurgu (#FF453A), EV rejen (negatif kW) yeşil gösterimi, düşük menzil uyarısı.

Çıktı Formatı:
1. 7 Kadran + 7 HUD tasarım spesifikasyonu (isim, yerleşim, renk vurgusu, kullanım amacı).
2. Doğrudan projeye eklenebilir, enum ile tema değiştirilebilen Jetpack Compose kodu.

3. İŞİN İCRASI
A. 7 Dijital Kadran Tasarımı Spesifikasyonu
| # | Tasarım Adı | Yerleşim ve Görsel Karakter | Vurgu Rengi | İdeal Kullanım |
|---|---|---|---|---|
| 1 | Precision Minimal | Ortada dev 88sp hız, çevresinde 270° ince tek ark, altta vites ve menzil. | #0A84FF | Günlük şehir içi sürüş |
| 2 | Dual Chrono | Sol daire Hız, sağ daire RPM/Güç, ortada dijital vites + navigasyon oku. | #F5F7FA / #0A84FF | Klasik otomobil hissi |
| 3 | Performance GT | Üstte yatay F1 tarzı vites/devir LED barı, ortada kalın hız, yanda G-kuvveti/sıcaklık. | #FF453A / #FF9F0A | Sportif sürüş |
| 4 | EV Flow | Merkezde hız, iki yanda simetrik Güç (+) ve Rejen (-) arkları, altta batarya %. | #30D158 / #0A84FF | Elektrikli ve hibrit araçlar |
| 5 | Nav-Centric Cockpit | Merkezde geniş sıradaki dönüş & yol kartı, sol/sağda dikey hız ve yakıt/batarya şeritleri. | #0A84FF | Bilinmeyen rota / uzun yol |
| 6 | Retro Digital 80s | Segmentli blok devir barları, keskin köşeli yüksek kontrastlı neon dijital görünüm. | #00F0FF / #FF9F0A | Gece sürüşü / retro stil |
| 7 | Overland Telemetry | Hızın yanında Pitch/Roll (eğim) göstergesi, pusula yönü ve rakım bilgisi. | #FF9F0A / #30D158 | SUV, arazi ve kamp |
B. 7 Head-Up Display (HUD) Tasarımı Spesifikasyonu
(Tüm HUD tasarımları #000000 saf siyah zemin kullanır ve isMirrored = true ile ön cama yansıtılabilir.)
| # | Tasarım Adı | Yerleşim ve Görsel Karakter | Vurgu Rengi | İdeal Kullanım |
|---|---|---|---|---|
| 1 | Pure Speed | Sadece dev hız (96sp), yanında küçük hız sınırı rozeti ve aktif vites. | #FFFFFF | Gece otoyol (sıfır dikkat dağılması) |
| 2 | Nav-First HUD | Sol tarafta büyük beyaz dönüş oku + mesafe (250 m), sağda sabit hız. | #0A84FF / #FFFFFF | Yoğun şehir içi kavşaklar |
| 3 | Dynamic Arc HUD | Hızın etrafında ince neon RPM/Güç yayı, hız sınırı aşımında kırmızı çerçeve. | #00F0FF / #FF453A | Hız limiti takibi |
| 4 | Sport Shift HUD | Üstte yatay 10 segmentli devir barı, ortada büyük vites (M3) ve hız. | #30D158 → #FF453A | Manuel / sportif kullanım |
| 5 | Eco Glide HUD | Alt kısımda çift yönlü rejen/tüketim barı, kalan menzil ve hız. | #30D158 | Menzil optimizasyonu |
| 6 | ADAS Lane HUD | Perspektif şerit çizgileri, öndeki araç takip mesafesi ikonu + hız. | #0A84FF / #30D158 | Adaptif hız sabitleyici (ACC) |
| 7 | Rally Pace HUD | Büyük keskin manevra ikonu, anlık eğim/kronometre ve kalın hız. | #FF9F0A | Dağ yolları ve virajlı etaplar |
C. Doğrudan Uygulanabilir Jetpack Compose Kodu
Aşağıdaki kodu CarClusterAndHudThemes.kt dosyası olarak projenize ekleyebilirsiniz:
package com.example.carlauncher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

// --- TEMA ENUM'LARI ---
enum class ClusterTheme(val title: String) {
    PRECISION_MINIMAL("Precision Minimal"),
    DUAL_CHRONO("Dual Chrono"),
    PERFORMANCE_GT("Performance GT"),
    EV_FLOW("EV Flow"),
    NAV_CENTRIC("Nav-Centric"),
    RETRO_80S("Retro Digital"),
    OVERLAND("Overland Telemetry")
}

enum class HudTheme(val title: String) {
    PURE_SPEED("Pure Speed"),
    NAV_FIRST("Nav-First"),
    DYNAMIC_ARC("Dynamic Arc"),
    SPORT_SHIFT("Sport Shift"),
    ECO_GLIDE("Eco Glide"),
    ADAS_LANE("ADAS Lane"),
    RALLY_PACE("Rally Pace")
}

// --- ORTAK TELEMETRİ MODELİ ---
data class VehicleTelemetry(
    val speedKmh: Int = 84,
    val speedLimitKmh: Int = 90,
    val rpmRatio: Float = 0.48f,      // 0f..1f
    val powerKwRatio: Float = 0.35f,  // -1f (rejen) .. +1f (güç)
    val gear: String = "D4",
    val batteryOrFuelPct: Int = 76,
    val rangeKm: Int = 340,
    val navDistance: String = "250 m",
    val navStreet: String = "Atatürk Blv.",
    val pitchDeg: Int = 4,
    val rollDeg: Int = -2,
    val heading: String = "KD • 42°",
    val altitudeM: Int = 185,
    val gForce: String = "0.4G"
)

private val ClusterBg = Color(0xFF0F1115)
private val ClusterCard = Color(0xFF1A1E26)
private val HudBlack = Color(0xFF000000)
private val BlueAccent = Color(0xFF0A84FF)
private val GreenAccent = Color(0xFF30D158)
private val AmberAccent = Color(0xFFFF9F0A)
private val RedAlert = Color(0xFFFF453A)
private val CyanNeon = Color(0xFF00F0FF)

@Composable
private fun TabularSpeedText(
    speed: Int,
    sizeSp: Int,
    color: Color,
    fontFamily: FontFamily = FontFamily.Default
) {
    Text(
        text = speed.toString(),
        color = color,
        style = TextStyle(
            fontSize = sizeSp.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = fontFamily,
            fontFeatureSettings = "tnum"
        )
    )
}

// ============================================================================
// 1. KADRAN ANA BİLEŞENİ (7 TASARIM)
// ============================================================================
@Composable
fun CarClusterView(
    theme: ClusterTheme,
    telemetry: VehicleTelemetry,
    modifier: Modifier = Modifier
) {
    val isOverLimit = telemetry.speedKmh > telemetry.speedLimitKmh
    val speedColor = if (isOverLimit) RedAlert else Color(0xFFF5F7FA)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClusterBg)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        when (theme) {
            ClusterTheme.PRECISION_MINIMAL -> {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(300.dp)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 14.dp.toPx()
                        drawArc(
                            color = Color(0xFF232833),
                            startAngle = 135f,
                            sweepAngle = 270f,
                            useCenter = false,
                            style = Stroke(stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = if (isOverLimit) RedAlert else BlueAccent,
                            startAngle = 135f,
                            sweepAngle = 270f * (telemetry.speedKmh / 240f).coerceIn(0f, 1f),
                            useCenter = false,
                            style = Stroke(stroke, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        TabularSpeedText(telemetry.speedKmh, 84, speedColor)
                        Text("km/h • ${telemetry.gear}", color = Color(0xFF9BA3B4), fontSize = 16.sp)
                        Spacer(Modifier.height(6.dp))
                        Text("${telemetry.rangeKm} km menzil", color = GreenAccent, fontSize = 14.sp)
                    }
                }
            }

            ClusterTheme.DUAL_CHRONO -> {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GaugeRing(
                        value = telemetry.speedKmh.toString(),
                        unit = "km/h",
                        progress = (telemetry.speedKmh / 240f).coerceIn(0f, 1f),
                        accent = if (isOverLimit) RedAlert else BlueAccent
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(ClusterCard)
                            .padding(horizontal = 24.dp, vertical = 18.dp)
                    ) {
                        Icon(Icons.Rounded.TurnRight, null, tint = BlueAccent, modifier = Modifier.size(36.dp))
                        Text(telemetry.navDistance, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(telemetry.gear, color = GreenAccent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    GaugeRing(
                        value = "${(telemetry.rpmRatio * 8).toInt()}",
                        unit = "x1000 RPM",
                        progress = telemetry.rpmRatio,
                        accent = if (telemetry.rpmRatio > 0.8f) RedAlert else Color(0xFFF5F7FA)
                    )
                }
            }

            ClusterTheme.PERFORMANCE_GT -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Yatay Shift Light Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(0.85f).height(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val litCount = (telemetry.rpmRatio * 12).toInt()
                        repeat(12) { i ->
                            val barColor = when {
                                i >= litCount -> Color(0xFF232833)
                                i < 6 -> GreenAccent
                                i < 9 -> AmberAccent
                                else -> RedAlert
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(barColor)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(telemetry.gear, color = AmberAccent, fontSize = 42.sp, fontWeight = FontWeight.Black)
                        TabularSpeedText(telemetry.speedKmh, 96, speedColor)
                        Text("km/h", color = Color(0xFF9BA3B4), fontSize = 20.sp, modifier = Modifier.padding(bottom = 16.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        Text("G-FORCE: ${telemetry.gForce}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("YAĞ: 94°C", color = GreenAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("LİMİT: ${telemetry.speedLimitKmh}", color = if (isOverLimit) RedAlert else Color(0xFF9BA3B4), fontSize = 15.sp)
                    }
                }
            }

            ClusterTheme.EV_FLOW -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.size(310.dp)) {
                        val stroke = 16.dp.toPx()
                        // Sol Ark: Rejenerasyon (-) / Güç (+)
                        val p = telemetry.powerKwRatio
                        val arcColor = if (p < 0f) GreenAccent else BlueAccent
                        drawArc(Color(0xFF232833), 130f, 100f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(arcColor, 230f - (kotlin.math.abs(p) * 100f), kotlin.math.abs(p) * 100f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                        // Sağ Ark: Batarya %
                        drawArc(Color(0xFF232833), -50f, 100f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(GreenAccent, 50f - telemetry.batteryOrFuelPct, telemetry.batteryOrFuelPct.toFloat(), false, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (telemetry.powerKwRatio < 0) "CHARGE" else "POWER", color = if (telemetry.powerKwRatio < 0) GreenAccent else BlueAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        TabularSpeedText(telemetry.speedKmh, 84, speedColor)
                        Text("⚡ %${telemetry.batteryOrFuelPct} • ${telemetry.rangeKm} km", color = Color.White, fontSize = 16.sp)
                    }
                }
            }

            ClusterTheme.NAV_CENTRIC -> {
                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Sol Hız Şeridi
                    Column(
                        modifier = Modifier.weight(0.28f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(ClusterCard).padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        TabularSpeedText(telemetry.speedKmh, 64, speedColor)
                        Text("km/h • ${telemetry.gear}", color = Color(0xFF9BA3B4), fontSize = 15.sp)
                    }
                    // Orta Geniş Rota
                    Column(
                        modifier = Modifier.weight(0.44f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Color(0xFF162032)).border(1.dp, BlueAccent.copy(0.4f), RoundedCornerShape(20.dp)).padding(20.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.TurnRight, null, tint = BlueAccent, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(telemetry.navDistance, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text(telemetry.navStreet, color = Color(0xFF9BA3B4), fontSize = 16.sp)
                    }
                    // Sağ Menzil Şeridi
                    Column(
                        modifier = Modifier.weight(0.28f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(ClusterCard).padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("%${telemetry.batteryOrFuelPct}", color = GreenAccent, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                        Text("${telemetry.rangeKm} km", color = Color.White, fontSize = 16.sp)
                    }
                }
            }

            ClusterTheme.RETRO_80S -> {
                Column(
                    modifier = Modifier.fillMaxSize().border(1.dp, CyanNeon.copy(0.3f), RoundedCornerShape(16.dp)).padding(20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("SYS // READY", color = CyanNeon, fontFamily = FontFamily.Monospace, fontSize = 15.sp)
                        Text("GEAR [${telemetry.gear}]", color = AmberAccent, fontFamily = FontFamily.Monospace, fontSize = 15.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        TabularSpeedText(telemetry.speedKmh, 88, if (isOverLimit) RedAlert else CyanNeon, FontFamily.Monospace)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("RPM", color = AmberAccent, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().height(26.dp)) {
                                val blocks = (telemetry.rpmRatio * 10).toInt()
                                repeat(10) { idx ->
                                    Box(
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                            .background(if (idx < blocks) (if (idx > 7) RedAlert else CyanNeon) else Color(0xFF1F2633))
                                    )
                                }
                            }
                        }
                    }
                    Text("RANGE: ${telemetry.rangeKm} KM  |  FUEL: ${telemetry.batteryOrFuelPct}%", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                }
            }

            ClusterTheme.OVERLAND -> {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        TabularSpeedText(telemetry.speedKmh, 76, speedColor)
                        Text("${telemetry.gear} • ${telemetry.heading}", color = AmberAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Column(
                        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(ClusterCard).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("EĞİM (PITCH): ${telemetry.pitchDeg}°", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text("YATMA (ROLL): ${telemetry.rollDeg}°", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text("RAKIM: ${telemetry.altitudeM} m", color = GreenAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GaugeRing(value: String, unit: String, progress: Float, accent: Color) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(210.dp)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            drawArc(Color(0xFF232833), 135f, 270f, false, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(accent, 135f, 270f * progress.coerceIn(0f, 1f), false, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            Text(unit, color = Color(0xFF9BA3B4), fontSize = 14.sp)
        }
    }
}

// ============================================================================
// 2. HEAD-UP DISPLAY (HUD) ANA BİLEŞENİ (7 TASARIM + AYNA MODU)
// ============================================================================
@Composable
fun CarHudView(
    theme: HudTheme,
    telemetry: VehicleTelemetry,
    isMirrored: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isOverLimit = telemetry.speedKmh > telemetry.speedLimitKmh
    val primaryColor = if (isOverLimit) RedAlert else Color.White

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HudBlack)
            .graphicsLayer {
                // Ön cama yansıtma için dikey ayna çevirme
                scaleY = if (isMirrored) -1f else 1f
            }
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        when (theme) {
            HudTheme.PURE_SPEED -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    TabularSpeedText(telemetry.speedKmh, 108, primaryColor)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier.size(48.dp).clip(CircleShape).border(3.dp, RedAlert, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${telemetry.speedLimitKmh}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(telemetry.gear, color = GreenAccent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            HudTheme.NAV_FIRST -> {
                Row(
                    modifier = Modifier.fillMaxWidth(0.8f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(Icons.Rounded.TurnRight, null, tint = BlueAccent, modifier = Modifier.size(72.dp))
                        Column {
                            Text(telemetry.navDistance, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                            Text(telemetry.navStreet, color = Color(0xFFB0B8C8), fontSize = 18.sp)
                        }
                    }
                    TabularSpeedText(telemetry.speedKmh, 84, primaryColor)
                }
            }

            HudTheme.DYNAMIC_ARC -> {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(250.dp)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawArc(
                            color = if (isOverLimit) RedAlert else CyanNeon,
                            startAngle = 140f,
                            sweepAngle = 260f * telemetry.rpmRatio.coerceIn(0f, 1f),
                            useCenter = false,
                            style = Stroke(10.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        TabularSpeedText(telemetry.speedKmh, 88, primaryColor)
                        Text("LİMİT ${telemetry.speedLimitKmh}", color = if (isOverLimit) RedAlert else CyanNeon, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            HudTheme.SPORT_SHIFT -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(0.7f).height(14.dp)) {
                        val lit = (telemetry.rpmRatio * 10).toInt()
                        repeat(10) { i ->
                            Box(
                                modifier = Modifier.weight(1f).fillMaxHeight()
                                    .background(if (i < lit) (if (i > 7) RedAlert else GreenAccent) else Color(0xFF1C1C1E))
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Text(telemetry.gear, color = AmberAccent, fontSize = 52.sp, fontWeight = FontWeight.Black)
                        TabularSpeedText(telemetry.speedKmh, 92, primaryColor)
                    }
                }
            }

            HudTheme.ECO_GLIDE -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    TabularSpeedText(telemetry.speedKmh, 86, primaryColor)
                    Box(modifier = Modifier.fillMaxWidth(0.6f).height(10.dp).clip(CircleShape).background(Color(0xFF1F242D))) {
                        val fill = kotlin.math.abs(telemetry.powerKwRatio).coerceIn(0.1f, 1f)
                        Box(
                            modifier = Modifier.fillMaxWidth(fill).fillMaxHeight().clip(CircleShape)
                                .background(if (telemetry.powerKwRatio < 0) GreenAccent else BlueAccent)
                        )
                    }
                    Text("${telemetry.rangeKm} km  •  %${telemetry.batteryOrFuelPct}", color = GreenAccent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            HudTheme.ADAS_LANE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(0.8f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Canvas(modifier = Modifier.size(160.dp, 130.dp)) {
                        // Perspektif şerit çizgileri
                        drawLine(BlueAccent, Offset(size.width * 0.25f, 0f), Offset(0f, size.height), strokeWidth = 6f)
                        drawLine(BlueAccent, Offset(size.width * 0.75f, 0f), Offset(size.width, size.height), strokeWidth = 6f)
                        // Öndeki araç takip barı
                        drawLine(GreenAccent, Offset(size.width * 0.35f, size.height * 0.35f), Offset(size.width * 0.65f, size.height * 0.35f), strokeWidth = 8f)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        TabularSpeedText(telemetry.speedKmh, 84, primaryColor)
                        Text("ACC AKTİF", color = GreenAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            HudTheme.RALLY_PACE -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.TurnSharpRight, null, tint = AmberAccent, modifier = Modifier.size(64.dp))
                        Text(telemetry.navDistance, color = AmberAccent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                    TabularSpeedText(telemetry.speedKmh, 94, primaryColor)
                    Column {
                        Text(telemetry.gear, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text("${telemetry.pitchDeg}° EĞİM", color = Color(0xFFB0B8C8), fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

4. SONRAKİ ADIM PROMPTU
Oluşturduğumuz `CarClusterView` ve `CarHudView` bileşenlerini gerçek araç verileriyle ve akıcı animasyonlarla güçlendir:
1. `VehicleTelemetry` içindeki `speedKmh`, `rpmRatio` ve `powerKwRatio` değerlerini `animateFloatAsState` (tween/spring) ile yumuşatarak ibre ve ark geçişlerini 60fps akıcılığa getir.
2. Android `CarPropertyManager` (veya Bluetooth OBD-II ELM327 soket akışı) üzerinden gelen gerçek zamanlı hız/RPM verilerini bu state'e bağlayan bir `TelemetryRepository` yaz.
3. Kullanıcının kadran ve HUD temalarını tek dokunuşla değiştirebileceği yatay kaydırmalı bir "Tema Seçici Alt Çubuğu" ekle.

