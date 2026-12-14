package com.bivaydi.premium.feature.launcher.widgets

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.WidgetTokens
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.settings.UnitPrefs
import com.bivaydi.premium.core.vehicle.settings.Units
import com.bivaydi.premium.feature.launcher.DriveMode
import com.bivaydi.premium.feature.launcher.HomeData
import com.bivaydi.premium.feature.launcher.MapSlot
import com.bivaydi.premium.feature.launcher.PersonalRange
import com.bivaydi.premium.feature.launcher.TurnGlyph
import com.bivaydi.premium.feature.launcher.applibrary.AppEntry
import com.bivaydi.premium.feature.launcher.applibrary.AppIconCache
import com.bivaydi.premium.feature.launcher.isCharging
import com.bivaydi.premium.feature.launcher.trustedPowerKw
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Widget'ların ortak girdisi (salt okunur veri + gezinme geri çağrıları). */
class WidgetEnv(
    val data: HomeData,
    val mode: DriveMode,
    val units: UnitPrefs,
    /** Ortalama tüketim (kWh/km); demo ya da yetersiz veri → null. */
    val avgKwhPerKm: Double?,
    val dashcamRecording: Boolean,
    val mapSlot: MapSlot,
    val mediaPanel: (@Composable (Modifier) -> Unit)?,
    val mediaStrip: (@Composable (Modifier) -> Unit)?,
    val recents: RecentApps.Result?,
    val apps: List<AppEntry>,
    val editing: Boolean,
    val onOpen: (String) -> Unit,
    val onLaunch: (AppEntry) -> Unit,
)

private val TR = Locale("tr", "TR")
private const val LOW_SOC = 20f

// ------------------------------------------------------------------ ortak parçalar

/** Widget yüzeyi: cam katman, sürekli köşe; dokununca yayla hafif küçülür (Material dalgası yok). */
@Composable
internal fun WidgetCard(
    pw: PlacedWidget,
    env: WidgetEnv,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    padded: Boolean = true,
    onClick: (() -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = LocalApplePalette.current
    val corner = if (pw.h >= 2) WidgetTokens.CornerLarge else WidgetTokens.Corner
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !env.editing) 0.97f else 1f, appleSpring(), label = "press")
    Box(
        modifier.fillMaxSize()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .appleMaterial(p, corner, tint)
            .then(
                if (onClick != null && !env.editing) Modifier.clickable(interactionSource = source, indication = null, onClick = onClick)
                else Modifier,
            )
            .then(if (padded) Modifier.padding(if (pw.h >= 2) WidgetTokens.PaddingLarge else WidgetTokens.Padding) else Modifier),
        content = content,
    )
}

@Composable
private fun Eyebrow(text: String, color: Color = LocalApplePalette.current.secondaryLabel) =
    Text(text, style = eyebrow(WidgetTokens.EyebrowText, color), maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Body(text: String, color: Color = LocalApplePalette.current.secondaryLabel, maxLines: Int = 1, modifier: Modifier = Modifier) =
    Text(
        text, style = textStyle(WidgetTokens.BodyText, FontWeight.Medium, color),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier,
    )

/** Dev değer + küçük birim (aynı taban çizgisinde). */
@Composable
private fun ValueLine(value: String, unit: String?, size: TextUnit, color: Color, unitColor: Color = LocalApplePalette.current.secondaryLabel) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(value, style = displayNumber(size, FontWeight.SemiBold, color), maxLines = 1, modifier = Modifier.alignByBaseline())
        if (!unit.isNullOrEmpty()) {
            Text(unit, style = textStyle(WidgetTokens.BodyText, FontWeight.Medium, unitColor), maxLines = 1, modifier = Modifier.alignByBaseline())
        }
    }
}

/** Zarif yer tutucu: soluk simge + açıklama (DEMO verisi gerçek gibi gösterilmez). */
@Composable
private fun Placeholder(icon: ImageVector, text: String) {
    val p = LocalApplePalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = p.tertiaryLabel, modifier = Modifier.size(24.dp))
        Body(text, p.tertiaryLabel, maxLines = 2)
    }
}

private fun demoOrWaiting(isDemo: Boolean, small: Boolean): String = when {
    isDemo && small -> "OverDrive bekleniyor"
    isDemo -> "Gerçek değer OverDrive bağlanınca görünür"
    else -> "Araç verisi bekleniyor"
}

/** Uygulama simgesi (önbellekten; yoksa gri kutucuk). */
@Composable
internal fun WidgetAppIcon(entry: AppEntry?, size: Dp) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bmp by produceState<ImageBitmap?>(entry?.let { AppIconCache.peek(it.packageName) }, entry?.packageName) {
        if (entry != null && value == null) value = AppIconCache.load(ctx, entry, px)
    }
    val b = bmp
    if (b != null) Image(b, entry?.label, Modifier.size(size)) else IconTile(Icons.Rounded.Apps, p.gray, size)
}

internal fun weatherIcon(code: Int): ImageVector = when (code) {
    0 -> Icons.Rounded.WbSunny
    1, 2 -> Icons.Rounded.WbCloudy
    3, 45, 48 -> Icons.Rounded.Cloud
    in 51..67, in 80..82 -> Icons.Rounded.Grain
    in 71..77, 85, 86 -> Icons.Rounded.AcUnit
    in 95..99 -> Icons.Rounded.Thunderstorm
    else -> Icons.Rounded.Cloud
}

private fun weatherText(code: Int): String = when (code) {
    0 -> "Açık"
    1, 2 -> "Parçalı bulutlu"
    3 -> "Bulutlu"
    45, 48 -> "Sisli"
    in 51..67, in 80..82 -> "Yağmurlu"
    in 71..77, 85, 86 -> "Karlı"
    in 95..99 -> "Fırtınalı"
    else -> "Bulutlu"
}

/** Galeri / alt çubuk için tür simgesi ve rengi (yalnız ApplePalette). */
internal fun kindIcon(kind: WidgetKind): ImageVector = when (kind) {
    WidgetKind.SPEED -> Icons.Rounded.Speed
    WidgetKind.BATTERY -> Icons.Rounded.BatteryChargingFull
    WidgetKind.ENERGY -> Icons.Rounded.Bolt
    WidgetKind.TIRES -> Icons.Rounded.DirectionsCar
    WidgetKind.WEATHER -> Icons.Rounded.WbSunny
    WidgetKind.NOW_PLAYING -> Icons.Rounded.MusicNote
    WidgetKind.NAV -> Icons.Rounded.Map
    WidgetKind.CLOCK -> Icons.Rounded.DateRange
    WidgetKind.CARPLAY -> Icons.Rounded.CastConnected
    WidgetKind.CAMERA -> Icons.Rounded.Camera
    WidgetKind.APP -> Icons.Rounded.Apps
    WidgetKind.TRIP -> Icons.Rounded.Route
    WidgetKind.SENTRY -> Icons.Rounded.Shield
    WidgetKind.RECENTS -> Icons.Rounded.Restore
    WidgetKind.WX_SKY -> Icons.Rounded.WbSunny
    WidgetKind.WX_HOURLY -> Icons.Rounded.ShowChart
    WidgetKind.WX_WEEKLY -> Icons.Rounded.DateRange
    WidgetKind.WX_RAIN -> Icons.Rounded.Grain
    WidgetKind.WX_ROAD -> Icons.Rounded.Traffic
}

internal fun kindTint(kind: WidgetKind, p: ApplePalette): Color = when (kind) {
    WidgetKind.SPEED, WidgetKind.NAV -> p.blue
    WidgetKind.BATTERY, WidgetKind.ENERGY, WidgetKind.CARPLAY -> p.green
    WidgetKind.TIRES, WidgetKind.TRIP -> p.teal
    WidgetKind.WEATHER -> p.orange
    WidgetKind.NOW_PLAYING -> p.pink
    WidgetKind.CLOCK, WidgetKind.CAMERA, WidgetKind.RECENTS -> p.indigo
    WidgetKind.SENTRY -> p.teal
    WidgetKind.APP -> p.gray
    WidgetKind.WX_SKY -> p.blue
    WidgetKind.WX_HOURLY -> p.orange
    WidgetKind.WX_WEEKLY -> p.indigo
    WidgetKind.WX_RAIN -> p.teal
    WidgetKind.WX_ROAD -> p.red
}

// ------------------------------------------------------------------ yönlendirici

@Composable
internal fun WidgetContent(pw: PlacedWidget, env: WidgetEnv) {
    when (pw.item.kind) {
        WidgetKind.SPEED -> SpeedWidget(pw, env)
        WidgetKind.BATTERY -> BatteryWidget(pw, env)
        WidgetKind.ENERGY -> EnergyWidget(pw, env)
        WidgetKind.TIRES -> TiresWidget(pw, env)
        WidgetKind.WEATHER -> WeatherWidget(pw, env)
        WidgetKind.NOW_PLAYING -> NowPlayingWidget(pw, env)
        WidgetKind.NAV -> NavWidget(pw, env)
        WidgetKind.CLOCK -> ClockWidget(pw, env)
        WidgetKind.CARPLAY -> ShortcutWidget(pw, env, "CarPlay", "TELEFON", Icons.Rounded.CastConnected, LocalApplePalette.current.green, "carplay")
        WidgetKind.CAMERA -> ShortcutWidget(pw, env, "360° Görüş", "KAMERALAR", Icons.Rounded.Camera, LocalApplePalette.current.indigo, "surround")
        WidgetKind.APP -> AppWidget(pw, env)
        WidgetKind.TRIP -> TripWidget(pw, env)
        WidgetKind.SENTRY -> SentryWidget(pw, env)
        WidgetKind.RECENTS -> RecentsWidget(pw, env)
        WidgetKind.WX_SKY -> WxSkyWidget(pw, env)
        WidgetKind.WX_HOURLY -> WxHourlyWidget(pw, env)
        WidgetKind.WX_WEEKLY -> WxWeeklyWidget(pw, env)
        WidgetKind.WX_RAIN -> WxRainWidget(pw, env)
        WidgetKind.WX_ROAD -> WxRoadWidget(pw, env)
    }
}

// ------------------------------------------------------------------ widget'lar

@Composable
private fun SpeedWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val state = env.data.state
    val kmh = state.displaySpeedKmh.toDouble()
    val v = Units.speed(kmh, env.units)
    val limit = env.data.nav.speedLimit?.takeIf { it > 0 }
    val over = limit != null && kmh > limit * 1.05
    val hasGps = state.gps != null && (state.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000
    WidgetCard(pw, env, onClick = { env.onOpen("cluster") }) {
        Column(Modifier.fillMaxSize()) {
            Eyebrow("HIZ")
            Spacer(Modifier.weight(1f))
            ValueLine(v.value, v.unit, WidgetTokens.valueSize(pw.w, pw.h), if (over) p.red else if (hasGps) p.label else p.tertiaryLabel)
            if (!hasGps) Body("GPS bekleniyor", p.tertiaryLabel)
        }
        if (limit != null) {
            // Hız sınırı levhası: evrensel kırmızı halka (anlam: sınır), içinde gösterim birimindeki değer.
            val shown = Units.speed(limit.toDouble(), env.units).value
            val d = if (pw.h >= 2) 64.dp else 44.dp
            Box(
                Modifier.align(Alignment.TopEnd).size(d).clip(CircleShape).background(Color.White)
                    .border(if (pw.h >= 2) 6.dp else 4.dp, p.red, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text(shown, style = displayNumber(WidgetTokens.BodyText, FontWeight.Bold, Color.Black), maxLines = 1) }
        }
    }
}

@Composable
private fun BatteryWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val state = env.data.state
    val soc = state.snapshot.socPercent?.takeIf { !state.isDemo && it.isFinite() }?.coerceIn(0f, 100f)
    val range = state.snapshot.rangeKm?.takeIf { !state.isDemo && it.isFinite() && it >= 0f }
    val charging = state.isCharging()
    val low = soc != null && soc < LOW_SOC
    val accent = when { charging -> p.green; low -> p.orange; else -> p.green }
    WidgetCard(pw, env, tint = if (charging) p.green else null, onClick = { env.onOpen("telemetry") }) {
        Column(Modifier.fillMaxSize()) {
            Eyebrow(if (charging) "ŞARJ OLUYOR" else "MENZİL")
            Spacer(Modifier.weight(1f))
            if (soc == null && range == null) {
                Placeholder(Icons.Rounded.BatteryChargingFull, demoOrWaiting(state.isDemo, pw.w == 1))
            } else {
                if (range != null) {
                    val r = Units.wholeDistance(range.toDouble(), env.units)
                    ValueLine(r.value, r.unit, WidgetTokens.valueSize(pw.w, pw.h), if (low) p.orange else p.label)
                } else {
                    ValueLine("${soc!!.toInt()}%", null, WidgetTokens.valueSize(pw.w, pw.h), if (low) p.orange else p.label)
                }
                if (soc != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.fill)) {
                            Box(Modifier.fillMaxWidth(soc / 100f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(accent))
                        }
                        if (range != null) Body("${soc.toInt()}%", if (low) p.orange else p.secondaryLabel)
                    }
                } else if (pw.w >= 2) Body("Pil yüzdesi okunmuyor", p.tertiaryLabel)
                if (pw.h >= 2) {
                    val power = state.trustedPowerKw()
                    if (charging && power != null) {
                        val pv = Units.power(-power.toDouble(), env.units)
                        Body("Şarj gücü ${pv.value} ${pv.unit}", p.green, modifier = Modifier.padding(top = 6.dp))
                    }
                    PersonalRange.line(state.isDemo, env.data.personalRangeKm)?.let { (text, real) ->
                        Body(text, if (real) p.secondaryLabel else p.tertiaryLabel, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EnergyWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val state = env.data.state
    val avg = env.avgKwhPerKm?.takeIf { !state.isDemo && it.isFinite() && it > 0 }
    val power = state.trustedPowerKw()?.takeIf { it.isFinite() }
    WidgetCard(pw, env, onClick = { env.onOpen("telemetry") }) {
        Column(Modifier.fillMaxSize()) {
            Eyebrow("TÜKETİM")
            Spacer(Modifier.weight(1f))
            if (avg == null && power == null) {
                Placeholder(Icons.Rounded.Bolt, if (state.isDemo) demoOrWaiting(true, pw.w == 1) else "Gerçek sürüşten sonra")
            } else {
                if (avg != null) {
                    val c = Units.consumption(avg, env.units)
                    ValueLine(c.value, if (pw.w >= 2) c.unit else null, WidgetTokens.valueSize(pw.w, pw.h), p.label)
                    if (pw.w == 1) Body(c.unit)
                }
                if (power != null && (pw.w >= 2 || avg == null)) {
                    val pv = Units.power(kotlin.math.abs(power).toDouble(), env.units)
                    val regen = power < -0.5f
                    if (avg == null) ValueLine(pv.value, pv.unit, WidgetTokens.valueSize(pw.w, pw.h), if (regen) p.green else p.label)
                    else Body((if (regen) "Rejen " else "Şimdi ") + "${pv.value} ${pv.unit}", if (regen) p.green else p.secondaryLabel)
                }
            }
        }
    }
}

@Composable
private fun TiresWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val state = env.data.state
    // Doğrulanmamış TPMS (demo) gösterilmez: her değer "—".
    val tires = state.snapshot.tires?.takeIf { !state.isDemo }
    val unit = env.units.pressure.title
    val cells = listOf(
        "ÖN SOL" to tires?.frontLeft, "ÖN SAĞ" to tires?.frontRight,
        "ARKA SOL" to tires?.rearLeft, "ARKA SAĞ" to tires?.rearRight,
    )
    WidgetCard(pw, env, onClick = { env.onOpen("vehicle") }) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Eyebrow("LASTİKLER · ${unit.uppercase(TR)}")
                Spacer(Modifier.weight(1f))
                if (tires == null && pw.h >= 2) Body("Doğrulanmadı", p.tertiaryLabel)
            }
            Spacer(Modifier.weight(1f))
            if (pw.h >= 2) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        TireCell(env, pw.h >= 2, cells[0].first, cells[0].second, Modifier)
                        TireCell(env, pw.h >= 2, cells[2].first, cells[2].second, Modifier)
                    }
                    CarOutline(p, Modifier.width(56.dp).height(104.dp))
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        TireCell(env, pw.h >= 2, cells[1].first, cells[1].second, Modifier)
                        TireCell(env, pw.h >= 2, cells[3].first, cells[3].second, Modifier)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    cells.forEach { (label, t) -> TireCell(env, false, label.replace("ARKA", "ARK."), t, Modifier) }
                }
                if (tires == null) Body("Doğrulanmış TPMS verisi yok", p.tertiaryLabel)
            }
        }
    }
}

@Composable
private fun TireCell(env: WidgetEnv, big: Boolean, label: String, t: com.bivaydi.premium.core.vehicle.model.Tire?, modifier: Modifier) {
    val p = LocalApplePalette.current
    val warn = t != null && (t.isLow || t.isHigh)
    Column(modifier) {
        Text(
            t?.let { Units.pressure(it.pressureKpa.toDouble(), env.units).value } ?: "—",
            style = displayNumber(
                if (big) WidgetTokens.valueSize(1, 1) else WidgetTokens.titleSize(1, 1), FontWeight.SemiBold,
                when { t == null -> p.tertiaryLabel; warn -> p.orange; else -> p.label },
            ),
            maxLines = 1,
        )
        Eyebrow(label, p.tertiaryLabel)
    }
}

/** Üstten araç silueti (ince çizgi, yuvarlak uçlu; SF Symbols hissi). */
@Composable
private fun CarOutline(p: ApplePalette, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        val w = size.width * 0.62f
        val left = (size.width - w) / 2f
        drawRoundRect(p.tertiaryLabel, Offset(left, 0f), Size(w, size.height), CornerRadius(w * 0.42f), style = Stroke(stroke))
        // ön ve arka cam
        drawLine(p.tertiaryLabel, Offset(left + w * 0.18f, size.height * 0.30f), Offset(left + w * 0.82f, size.height * 0.30f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(p.tertiaryLabel, Offset(left + w * 0.22f, size.height * 0.78f), Offset(left + w * 0.78f, size.height * 0.78f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable
private fun WeatherWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val w = env.data.weather
    WidgetCard(pw, env, onClick = { env.onOpen(com.bivaydi.premium.feature.launcher.weather.WEATHER_ROUTE) }) {
        Column(Modifier.fillMaxSize()) {
            Eyebrow("DIŞARISI")
            Spacer(Modifier.weight(1f))
            if (w == null) {
                Placeholder(Icons.Rounded.Cloud, "Hava bekleniyor")
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(Units.temperature(w.tempC.toDouble(), env.units), style = displayNumber(WidgetTokens.valueSize(pw.w, pw.h), FontWeight.SemiBold, p.label), maxLines = 1)
                    Icon(weatherIcon(w.code), null, tint = p.secondaryLabel, modifier = Modifier.size(if (pw.w >= 2) 36.dp else 28.dp))
                }
                Body(weatherText(w.code))
            }
        }
    }
}

@Composable
private fun NowPlayingWidget(pw: PlacedWidget, env: WidgetEnv) {
    val slot = if (pw.h >= 2) env.mediaPanel ?: env.mediaStrip else env.mediaStrip ?: env.mediaPanel
    if (slot != null) {
        val corner = if (pw.h >= 2) WidgetTokens.CornerLarge else WidgetTokens.Corner
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(corner))) { slot(Modifier.fillMaxSize()) }
        return
    }
    ShortcutWidget(pw, env, "Medya", "ŞİMDİ ÇALINIYOR", Icons.Rounded.MusicNote, LocalApplePalette.current.pink, "media")
}

@Composable
private fun NavWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val nav = env.data.nav
    val ins = nav.instruction
    val routeActive = ins != null || nav.eta != null
    val target = if (routeActive) "ar" else "navigation"
    if (pw.h == 1) {
        WidgetCard(pw, env, tint = if (ins != null) p.blue else null, onClick = { env.onOpen(target) }) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(p.blue), contentAlignment = Alignment.Center) {
                    if (ins != null) TurnGlyph(ins.maneuver, Color.White, Modifier.size(34.dp))
                    else Icon(Icons.Rounded.Search, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Column(Modifier.weight(1f)) {
                    if (ins != null) {
                        val d = Units.shortDistance(ins.distanceMeters, env.units)
                        ValueLine(d.value, d.unit, WidgetTokens.valueSize(1, 1), p.label)
                        Body(listOfNotNull(ins.street.ifBlank { null }, nav.eta?.let { "Varış $it" }).joinToString(" · ").ifBlank { "Rota etkin" })
                    } else {
                        Text("Nereye?", style = textStyle(WidgetTokens.titleSize(pw.w, pw.h), FontWeight.SemiBold, p.label), maxLines = 1)
                        Body(if (nav.eta != null) "Varış ${nav.eta}" else "Haritayı aç")
                    }
                }
            }
        }
        return
    }
    // 2×2 / 4×2: canlı harita kartı; üstünde sıradaki dönüş ve varış.
    WidgetCard(pw, env, padded = false, onClick = { env.onOpen(target) }) {
        env.mapSlot(Modifier.fillMaxSize(), !p.dark)
        // Harita dokunuşları widget'a (açma) gider; harita yalnız bakış içindir.
        Box(
            Modifier.fillMaxSize().then(
                if (!env.editing) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { env.onOpen(target) }
                else Modifier,
            ),
        )
        if (ins != null) {
            Row(
                Modifier.align(Alignment.TopStart).padding(12.dp).appleMaterial(p, 22.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(p.blue), contentAlignment = Alignment.Center) {
                    TurnGlyph(ins.maneuver, Color.White, Modifier.size(30.dp))
                }
                Column {
                    val d = Units.shortDistance(ins.distanceMeters, env.units)
                    ValueLine(d.value, d.unit, WidgetTokens.valueSize(1, 1), p.label)
                    if (ins.street.isNotBlank()) Body(ins.street)
                }
            }
        }
        val bottom = if (routeActive) {
            listOfNotNull(
                nav.eta?.let { "Varış $it" },
                nav.remainingKm?.let { Units.distance(it, env.units).toString() },
                nav.remainingMin?.let { "$it dk" },
            ).joinToString(" · ")
        } else "Nereye gidiyoruz?"
        if (bottom.isNotBlank()) {
            Row(
                Modifier.align(Alignment.BottomStart).padding(12.dp).appleMaterial(p, 999.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!routeActive) Icon(Icons.Rounded.Search, null, tint = p.blue, modifier = Modifier.size(20.dp))
                Body(bottom, if (routeActive) p.label else p.blue)
            }
        }
    }
}

@Composable
private fun ClockWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val time = rememberClockText(Units.clockPattern(env.units))
    val dayKey = rememberClockText("yyyyMMdd")
    val date = remember(dayKey, pw.w) {
        SimpleDateFormat(if (pw.w >= 2) "EEEE d MMMM" else "EEE d MMM", TR).format(Date()).replaceFirstChar { it.uppercase(TR) }
    }
    WidgetCard(pw, env, onClick = null) {
        Column(Modifier.fillMaxSize()) {
            Eyebrow(if (env.units.clock == com.bivaydi.premium.core.vehicle.settings.ClockFormat.H12) "SAAT · 12" else "SAAT")
            Spacer(Modifier.weight(1f))
            Text(time, style = displayNumber(WidgetTokens.valueSize(pw.w, pw.h), FontWeight.Light, p.label), maxLines = 1)
            Body(date)
        }
    }
}

@Composable
private fun ShortcutWidget(pw: PlacedWidget, env: WidgetEnv, title: String, eyebrowText: String, icon: ImageVector, tint: Color, target: String) {
    WidgetCard(pw, env, onClick = { env.onOpen(target) }) {
        if (pw.w == 1) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                IconTile(icon, tint, 52.dp)
                Body(title, LocalApplePalette.current.label, modifier = Modifier.padding(top = 10.dp))
            }
        } else {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                IconTile(icon, tint, 64.dp)
                Column(Modifier.weight(1f)) {
                    Eyebrow(eyebrowText)
                    Text(title, style = textStyle(WidgetTokens.titleSize(1, 1), FontWeight.SemiBold, LocalApplePalette.current.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun AppWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val entry = env.apps.firstOrNull { it.packageName == pw.item.arg }
    WidgetCard(pw, env, onClick = entry?.let { e -> { env.onLaunch(e) } }) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (entry != null) {
                WidgetAppIcon(entry, 56.dp)
                Body(entry.label, p.label, modifier = Modifier.padding(top = 8.dp))
            } else {
                IconTile(Icons.Rounded.Apps, p.gray, 52.dp)
                Body(if (pw.item.arg.isBlank()) "Uygulama seçin" else "Gizli ya da kurulu değil", p.tertiaryLabel, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun TripWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val d = env.data
    val dist = Units.distance(d.tripKm, env.units)
    WidgetCard(pw, env, onClick = { env.onOpen("telemetry") }) {
        Column(Modifier.fillMaxSize()) {
            Eyebrow("BUGÜN")
            Spacer(Modifier.weight(1f))
            ValueLine(dist.value, dist.unit, WidgetTokens.valueSize(pw.w, pw.h), p.label)
            val cost = d.tripCost
            val save = d.tripSavings
            if (cost != null && save != null) {
                Body("${money(cost)} · benzine göre ${money(save)} tasarruf", maxLines = if (pw.h >= 2) 2 else 1)
            } else {
                Body("Maliyet doğrulanmış enerji verisiyle", p.tertiaryLabel, maxLines = if (pw.h >= 2) 2 else 1)
            }
            if (pw.h >= 2) {
                val avg = env.avgKwhPerKm?.takeIf { !d.state.isDemo && it > 0 }
                avg?.let { Body("Ortalama ${Units.consumption(it, env.units)}", modifier = Modifier.padding(top = 4.dp)) }
            }
        }
    }
}

private fun money(v: Double) = "₺" + String.format(TR, "%,.0f", v)

@Composable
private fun SentryWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val armed = env.data.sentryArmed
    WidgetCard(pw, env, onClick = { env.onOpen("sentry") }) {
        Column(Modifier.fillMaxSize()) {
            Eyebrow("NÖBETÇİ")
            Spacer(Modifier.weight(1f))
            Text(
                if (armed) "İzliyor" else "Kapalı",
                style = textStyle(WidgetTokens.titleSize(pw.w, pw.h), FontWeight.SemiBold, if (armed) p.green else p.label), maxLines = 1,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (env.dashcamRecording) Box(Modifier.size(8.dp).clip(CircleShape).background(p.red))
                Body(
                    when {
                        env.dashcamRecording -> "Dashcam kayıtta"
                        env.data.sentryEvents > 0 -> "${env.data.sentryEvents} olay"
                        else -> "Olay yok"
                    },
                )
            }
        }
    }
}

@Composable
private fun RecentsWidget(pw: PlacedWidget, env: WidgetEnv) {
    val p = LocalApplePalette.current
    val apps = env.recents?.apps.orEmpty()
    val fit = (pw.w * 2).coerceAtLeast(2)
    WidgetCard(pw, env, onClick = null) {
        Column(Modifier.fillMaxSize()) {
            Eyebrow("SON KULLANILANLAR")
            Spacer(Modifier.weight(1f))
            if (apps.isEmpty()) {
                Placeholder(Icons.Rounded.Restore, if (env.recents == null) "Yükleniyor" else "Henüz uygulama açılmadı")
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    apps.take(fit).forEach { a ->
                        Box(
                            Modifier.size(WidgetTokens.RecentIcon).clip(RoundedCornerShape(16.dp))
                                .then(if (!env.editing) Modifier.clickable { env.onLaunch(a) } else Modifier),
                            contentAlignment = Alignment.Center,
                        ) { WidgetAppIcon(a, 52.dp) }
                    }
                    repeat((fit - apps.size).coerceAtLeast(0)) { Spacer(Modifier.size(WidgetTokens.RecentIcon)) }
                }
            }
        }
    }
}
