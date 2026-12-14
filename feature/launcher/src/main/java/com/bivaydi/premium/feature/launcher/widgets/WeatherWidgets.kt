package com.bivaydi.premium.feature.launcher.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.WidgetTokens
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.vehicle.settings.Units
import com.bivaydi.premium.feature.launcher.DriveMode
import com.bivaydi.premium.feature.launcher.weather.HourlyChart
import com.bivaydi.premium.feature.launcher.weather.RainBars
import com.bivaydi.premium.feature.launcher.weather.RiskBadge
import com.bivaydi.premium.feature.launcher.weather.RiskRow
import com.bivaydi.premium.feature.launcher.weather.RoadBackground
import com.bivaydi.premium.feature.launcher.weather.SkyBackground
import com.bivaydi.premium.feature.launcher.weather.SkyPhase
import com.bivaydi.premium.feature.launcher.weather.WEATHER_ROUTE
import com.bivaydi.premium.feature.launcher.weather.WeatherInsights
import com.bivaydi.premium.feature.launcher.weather.WeatherReport
import com.bivaydi.premium.feature.launcher.weather.WeatherRepository
import com.bivaydi.premium.feature.launcher.weather.WxEyebrow
import com.bivaydi.premium.feature.launcher.weather.WxInk
import com.bivaydi.premium.feature.launcher.weather.WxKind
import com.bivaydi.premium.feature.launcher.weather.WxText
import com.bivaydi.premium.feature.launcher.weather.WeekList
import com.bivaydi.premium.feature.launcher.weather.arcFits
import com.bivaydi.premium.feature.launcher.weather.rememberAmbientTime
import com.bivaydi.premium.feature.launcher.weather.rememberNowSec
import com.bivaydi.premium.feature.launcher.weather.rememberWeatherReport
import com.bivaydi.premium.feature.launcher.weather.rememberWxAnimate

/*
 * Beş hava widget'ı (2026-12). Hepsi salt okunur; dokununca tam ekran "Hava" sayfası açılır. Arka planlar Canvas
 * ile çizilir ve yalnız park/şarjda canlanır (RuntimePace); sürüşte tek kare.
 */

/** Hava widget'larının ortak iskeleti: veri yoksa bekleme kartı, varsa [content]. */
@Composable
private fun WeatherCardFrame(
    pw: PlacedWidget,
    env: WidgetEnv,
    content: @Composable (r: WeatherReport, nowSec: Long, updated: String, animate: Boolean) -> Unit,
) {
    val r = rememberWeatherReport()
    val now = rememberNowSec()
    val offline by WeatherRepository.offline.collectAsState()
    val animate = rememberWxAnimate(env.mode == DriveMode.DRIVE || env.editing)
    WidgetCard(pw, env, padded = r == null, onClick = { env.onOpen(WEATHER_ROUTE) }) {
        if (r == null) {
            WeatherWaiting(offline)
        } else {
            val updated = (if (offline) "Çevrimdışı · " else "") + WeatherInsights.updatedText(r, env.units)
            content(r, now, updated, animate)
        }
    }
}

@Composable
private fun WeatherWaiting(offline: Boolean) {
    val p = LocalApplePalette.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.CloudOff, null, tint = p.tertiaryLabel, modifier = Modifier.size(IconSize.Row))
        Text(
            if (offline) "Hava alınamadı · internet bekleniyor" else "Hava bekleniyor",
            style = com.bivaydi.premium.core.ui.textStyle(TypeScale.Callout, FontWeight.Medium, p.tertiaryLabel), maxLines = 2,
            modifier = Modifier.padding(top = Space.S1),
        )
    }
}

private fun phaseOf(r: WeatherReport, now: Long): SkyPhase {
    val today = WeatherInsights.today(r, now)
    return WeatherInsights.skyPhase(now, today?.sunriseSec, today?.sunsetSec, r.current.isDay)
}

// ------------------------------------------------------------------ a) Gökyüzü 2×2

@Composable
internal fun WxSkyWidget(pw: PlacedWidget, env: WidgetEnv) = WeatherCardFrame(pw, env) { r, now, updated, animate ->
    val time = rememberAmbientTime(animate)
    val phase = remember(r, now) { phaseOf(r, now) }
    val today = WeatherInsights.today(r, now)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        SkyBackground(phase, WeatherInsights.kind(r.current.code), time, Modifier.fillMaxSize(), arc = arcFits(maxWidth, maxHeight))
        Column(Modifier.fillMaxSize().padding(WidgetTokens.PaddingLarge)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WxEyebrow("ŞİMDİ", modifier = Modifier.weight(1f))
                WxText(updated, TypeScale.Footnote, WxInk.Tertiary)
            }
            Spacer(Modifier.weight(1f))
            Text(
                Units.temperature(r.current.tempC, env.units),
                style = displayNumber(WidgetTokens.valueSize(pw.w, pw.h) * 1.15f, FontWeight.Light, WxInk.Primary), maxLines = 1,
            )
            WxText(WeatherInsights.conditionText(r.current.code, r.current.isDay), TypeScale.Headline, WxInk.Primary, FontWeight.SemiBold)
            val hl = today?.let { "↑${Units.temperature(it.maxC, env.units)}  ↓${Units.temperature(it.minC, env.units)}" }
            val sun = sunLine(r, now, env)
            WxText(listOfNotNull(hl, sun).joinToString("  ·  "), TypeScale.Footnote, WxInk.Secondary)
        }
    }
}

/** "Gün batımı 17:37" (gündüz) / "Gün doğumu 08:20" (gece; gerekirse yarının). */
private fun sunLine(r: WeatherReport, now: Long, env: WidgetEnv): String? {
    val days = WeatherInsights.week(r, now)
    val today = days.firstOrNull() ?: return null
    val rise = today.sunriseSec; val set = today.sunsetSec
    return when {
        rise != null && now < rise -> "Doğum " + WeatherInsights.clock(rise, r.utcOffsetSec, env.units)
        set != null && now < set -> "Batım " + WeatherInsights.clock(set, r.utcOffsetSec, env.units)
        else -> days.getOrNull(1)?.sunriseSec?.let { "Doğum " + WeatherInsights.clock(it, r.utcOffsetSec, env.units) }
    }
}

// ------------------------------------------------------------------ b) Saatlik 4×1

@Composable
internal fun WxHourlyWidget(pw: PlacedWidget, env: WidgetEnv) = WeatherCardFrame(pw, env) { r, now, updated, animate ->
    val p = LocalApplePalette.current
    val time = rememberAmbientTime(animate)
    val phase = remember(r, now) { phaseOf(r, now) }
    val hours = remember(r, now / 3_600) { WeatherInsights.nextHours(r, now, 12) }
    SkyBackground(phase, WeatherInsights.kind(r.current.code), time, Modifier.fillMaxSize(), dim = 0.22f, arc = false)
    Column(Modifier.fillMaxSize().padding(WidgetTokens.Padding)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WxEyebrow("SAATLİK · " + WeatherInsights.conditionText(r.current.code, r.current.isDay).uppercase(java.util.Locale("tr", "TR")), modifier = Modifier.weight(1f))
            WxText(updated, TypeScale.Footnote, WxInk.Tertiary)
        }
        HourlyChart(hours, r, env.units, p, Modifier.fillMaxWidth().weight(1f).padding(top = Space.Half))
    }
}

// ------------------------------------------------------------------ c) Haftalık 4×2

@Composable
internal fun WxWeeklyWidget(pw: PlacedWidget, env: WidgetEnv) = WeatherCardFrame(pw, env) { r, now, updated, animate ->
    val p = LocalApplePalette.current
    val time = rememberAmbientTime(animate)
    val phase = remember(r, now) { phaseOf(r, now) }
    SkyBackground(phase, WeatherInsights.kind(r.current.code), time, Modifier.fillMaxSize(), dim = 0.32f, arc = false)
    Column(Modifier.fillMaxSize().padding(WidgetTokens.PaddingLarge)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WxEyebrow("7 GÜNLÜK TAHMİN", modifier = Modifier.weight(1f))
            WxText(updated, TypeScale.Footnote, WxInk.Tertiary)
        }
        WeekList(r, now, env.units, p, Modifier.fillMaxWidth().weight(1f).padding(top = Space.S1))
    }
}

// ------------------------------------------------------------------ d) Yağış özeti 2×1

@Composable
internal fun WxRainWidget(pw: PlacedWidget, env: WidgetEnv) = WeatherCardFrame(pw, env) { r, now, _, animate ->
    val p = LocalApplePalette.current
    val o = remember(r, now) { WeatherInsights.rainOutlook(r, now) }
    val wet = o.rainingNow || o.startSec != null
    val kind = when {
        !wet -> WeatherInsights.kind(r.current.code).takeIf { it != WxKind.RAIN && it != WxKind.STORM && it != WxKind.DRIZZLE } ?: WxKind.CLOUDY
        o.snow -> WxKind.SNOW
        else -> WxKind.RAIN
    }
    // Yalnız şu an yağıyorsa yağmur canlanır; yaklaşan yağışta bulutlar.
    val time = rememberAmbientTime(animate)
    val phase = remember(r, now) { phaseOf(r, now) }
    SkyBackground(phase, if (wet && !o.rainingNow) WxKind.CLOUDY else kind, time, Modifier.fillMaxSize(), dim = 0.18f, arc = false)
    Column(Modifier.fillMaxSize().padding(WidgetTokens.Padding), verticalArrangement = Arrangement.spacedBy(Space.Half)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WxEyebrow(if (o.fromHourly) "YAĞIŞ · 2 SAAT (SAATLİK)" else "YAĞIŞ · 2 SAAT", modifier = Modifier.weight(1f))
            WxText(WeatherInsights.clock(r.fetchedAtMs / 1000, r.utcOffsetSec, env.units), TypeScale.Footnote, WxInk.Tertiary)
        }
        WxText(WeatherInsights.rainText(o, r.utcOffsetSec, env.units), TypeScale.Headline, WxInk.Primary, FontWeight.SemiBold, maxLines = 2)
        RainBars(o, p, Modifier.fillMaxWidth().weight(1f))
    }
}

// ------------------------------------------------------------------ e) Yol koşulları 2×2

@Composable
internal fun WxRoadWidget(pw: PlacedWidget, env: WidgetEnv) = WeatherCardFrame(pw, env) { r, now, updated, animate ->
    val p = LocalApplePalette.current
    val risks = remember(r, now, env.units) { WeatherInsights.roadRisks(r, now, env.units) }
    val overall = WeatherInsights.overall(risks)
    val time = rememberAmbientTime(animate)
    RoadBackground(overall, p, time, Modifier.fillMaxSize())
    Column(Modifier.fillMaxSize().padding(WidgetTokens.Padding)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                WxEyebrow("YOL KOŞULLARI")
                WxText(updated, TypeScale.Footnote, WxInk.Tertiary)
            }
            RiskBadge(overall, p)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(top = Space.S1)) {
            val detail = maxHeight / risks.size >= 50.dp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                risks.forEach { RiskRow(it, p, showDetail = detail) }
            }
        }
    }
}
