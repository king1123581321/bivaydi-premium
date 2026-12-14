package com.bivaydi.premium.feature.launcher.weather

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.vehicle.settings.UnitPrefs
import com.bivaydi.premium.core.vehicle.settings.Units
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Tam ekran "Hava" sayfası (hava widget'larına dokununca). Üstte canlı gökyüzü kahramanı; altında 24 saat eğrisi,
 * 7 gün, 2 saatlik yağış, yol koşulları ve ayrıntı kutucukları. Salt okunur; araçla ilgisi yok.
 *
 * @param gps şu anki GPS (yenile düğmesi için); null → son bilinen konum / İstanbul.
 * @param driving sürüşte arka plan animasyonu durur.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeatherScreen(units: UnitPrefs, gps: Pair<Double, Double>?, driving: Boolean, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val r = rememberWeatherReport()
    val now = rememberNowSec()
    val offline by WeatherRepository.offline.collectAsState()
    val loading by WeatherRepository.loading.collectAsState()
    val time = rememberAmbientTime(rememberWxAnimate(driving))
    val refresh: () -> Unit = { scope.launch { WeatherRepository.refresh(ctx, gps?.first, gps?.second, force = true) } }

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(bottom = Space.S5),
        verticalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        if (r == null) {
            Column(
                Modifier.fillMaxWidth().glass(p, Radius.Card, GlassLevel.Regular).padding(Space.S4),
                verticalArrangement = Arrangement.spacedBy(Space.S2),
            ) {
                Icon(Icons.Rounded.CloudOff, null, tint = p.secondaryLabel, modifier = Modifier.size(IconSize.Tile))
                Text(
                    if (offline) "Hava durumu alınamadı. İnternet bağlantısı gelince otomatik yenilenir." else "Hava durumu yükleniyor…",
                    style = TypeScale.title(p.label),
                )
                RefreshButton(loading, refresh)
            }
            return@Column
        }
        val today = WeatherInsights.today(r, now)
        val phase = remember(r, now) { WeatherInsights.skyPhase(now, today?.sunriseSec, today?.sunsetSec, r.current.isDay) }
        val updated = (if (offline) "Çevrimdışı · son veri · " else "") + WeatherInsights.updatedText(r, units)

        // ---- kahraman
        Box(Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(Radius.Sheet))) {
            SkyBackground(phase, WeatherInsights.kind(r.current.code), time, Modifier.fillMaxSize())
            Row(Modifier.fillMaxSize().padding(Space.S4), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(
                        Units.temperature(r.current.tempC, units),
                        style = displayNumber(TypeScale.Display * 1.5f, FontWeight.Light, WxInk.Primary), maxLines = 1,
                    )
                    WxText(WeatherInsights.conditionText(r.current.code, r.current.isDay), TypeScale.Title, WxInk.Primary, FontWeight.SemiBold)
                    val parts = listOfNotNull(
                        today?.let { "↑${Units.temperature(it.maxC, units)}  ↓${Units.temperature(it.minC, units)}" },
                        r.current.feelsC?.let { "Hissedilen ${Units.temperature(it, units)}" },
                    )
                    WxText(parts.joinToString("  ·  "), TypeScale.Callout, WxInk.Secondary)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Space.S1)) {
                    WxText(updated, TypeScale.Footnote, WxInk.Secondary)
                    RefreshButton(loading, refresh)
                }
            }
        }

        // ---- 24 saat
        Section("24 SAAT") {
            val hours = remember(r, now / 3_600) { WeatherInsights.nextHours(r, now, 24) }
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                HourlyChart(
                    hours, r, units, p, Modifier.width((hours.size * 64).dp).height(176.dp),
                    ink = p.label, sub = p.secondaryLabel, showProb = true,
                )
            }
        }

        // ---- 7 gün + yağış + yol koşulları (genişte iki sütun)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 900.dp
            val week: @Composable (Modifier) -> Unit = { m ->
                Section("7 GÜN", m) {
                    WeekList(
                        r, now, units, p, Modifier.fillMaxWidth().height(364.dp),
                        ink = p.label, sub = p.secondaryLabel, track = p.fill,
                    )
                }
            }
            val side: @Composable (Modifier) -> Unit = { m ->
                Column(m, verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                    val o = remember(r, now) { WeatherInsights.rainOutlook(r, now) }
                    Section(if (o.fromHourly) "YAĞIŞ · 2 SAAT (SAATLİK TAHMİN)" else "YAĞIŞ · 2 SAAT (15 DK)") {
                        Text(WeatherInsights.rainText(o, r.utcOffsetSec, units), style = TypeScale.title(p.label))
                        RainBars(o, p, Modifier.fillMaxWidth().height(96.dp).padding(top = Space.S1), sub = p.tertiaryLabel, labelInk = p.secondaryLabel)
                    }
                    val risks = remember(r, now, units) { WeatherInsights.roadRisks(r, now, units) }
                    Section("YOL KOŞULLARI", trailing = { RiskBadge(WeatherInsights.overall(risks), p) }) {
                        risks.forEach { RiskRow(it, p, showDetail = true, ink = p.label, sub = p.secondaryLabel) }
                    }
                }
            }
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    week(Modifier.weight(1f))
                    side(Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                    week(Modifier.fillMaxWidth())
                    side(Modifier.fillMaxWidth())
                }
            }
        }

        // ---- ayrıntılar
        val h = WeatherInsights.currentHour(r, now)
        val c = r.current
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols = when {
                maxWidth >= 1100.dp -> 4
                maxWidth >= 700.dp -> 3
                else -> 2
            }
            val tileW: Dp = (maxWidth - Space.S2 * (cols - 1)) / cols
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                val wind = (c.windKmh ?: h?.windKmh)?.let { Units.speed(it, units) }
                val gust = (c.gustKmh ?: h?.gustKmh)?.let { Units.speed(it, units) }
                Tile(tileW, "Rüzgâr", wind?.toString() ?: "—", listOfNotNull(
                    WeatherInsights.windDirText(c.windDirDeg)?.let { "Yön $it" }, gust?.let { "hamle $it" },
                ).joinToString(" · ").ifEmpty { null }, Icons.Rounded.Air)
                Tile(tileW, "Nem", c.humidity?.let { "%$it" } ?: "—", h?.dewPointC?.let { "Çiy noktası ${Units.temperature(it, units)}" }, Icons.Rounded.WaterDrop)
                val uvNow = if (c.isDay) h?.uv else 0.0
                Tile(tileW, "UV", uvNow?.let { "${it.roundToInt()} · ${WeatherInsights.uvLabel(it)}" } ?: "—",
                    today?.uvMax?.let { "Bugün en çok ${it.roundToInt()}" }, Icons.Rounded.WbSunny)
                Tile(tileW, "Görüş", h?.visibilityM?.let { m ->
                    if (m < 1_000) Units.shortDistance(m.roundToInt(), units).toString() else Units.wholeDistance(m / 1_000, units).toString()
                } ?: "—", null, Icons.Rounded.Visibility)
                Tile(tileW, "Gün doğumu / batımı", listOfNotNull(
                    today?.sunriseSec?.let { WeatherInsights.clock(it, r.utcOffsetSec, units) },
                    today?.sunsetSec?.let { WeatherInsights.clock(it, r.utcOffsetSec, units) },
                ).joinToString(" – ").ifEmpty { "—" }, null, Icons.Rounded.WbTwilight)
                val air = r.air
                Tile(tileW, "Hava kalitesi", air?.europeanAqi?.let { "$it · ${WeatherInsights.aqiLabel(it)}" } ?: "—", listOfNotNull(
                    air?.pm25?.let { "PM2,5 ${it.roundToInt()}" }, air?.pm10?.let { "PM10 ${it.roundToInt()} µg/m³" },
                ).joinToString(" · ").ifEmpty { null }, Icons.Rounded.Masks)
                Tile(tileW, "Hissedilen", c.feelsC?.let { Units.temperature(it, units) } ?: "—", null, Icons.Rounded.Thermostat)
                Tile(tileW, "Bugün yağış", today?.precipSumMm?.let { String.format(java.util.Locale("tr", "TR"), "%.1f mm", it) } ?: "—",
                    today?.precipProbMax?.let { "Olasılık %$it" }, Icons.Rounded.Umbrella)
            }
        }

        Text(
            "Kaynak: Open-Meteo (anahtarsız), 30 dakikada bir yenilenir; çevrimdışında son veri gösterilir. 15 dakikalık yağış " +
                "bazı bölgelerde saatlik tahminden türetilir; radar görüntüsü değildir. Yol koşulları tahmindir, yol yüzeyini ölçmez.",
            style = TypeScale.footnote(p.secondaryLabel), modifier = Modifier.padding(horizontal = Space.S1),
        )
    }
}

@Composable
private fun RefreshButton(loading: Boolean, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    Row(
        Modifier.styledButton(ButtonRole.Secondary, CircleShape, onClick = onClick, enabled = !loading)
            .padding(horizontal = Space.S2, vertical = Space.S1 + Space.Half),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        Icon(Icons.Rounded.Refresh, null, tint = p.label, modifier = Modifier.size(IconSize.Inline))
        Text(if (loading) "Yenileniyor…" else "Yenile", style = TypeScale.callout(p.label))
    }
}

@Composable
private fun Section(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val p = LocalApplePalette.current
    Column(
        modifier.glass(p, Radius.Card, GlassLevel.Regular).padding(Space.S3),
        verticalArrangement = Arrangement.spacedBy(Space.S1 + Space.Half),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WxEyebrow(title, p.secondaryLabel, Modifier.weight(1f))
            trailing?.invoke()
        }
        content()
    }
}

@Composable
private fun Tile(width: Dp, label: String, value: String, note: String?, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val p = LocalApplePalette.current
    Box(Modifier.width(width).glass(p, Radius.Card, GlassLevel.Regular).padding(Space.S3)) {
        WxStat(label, value, note, p.label, p.secondaryLabel, icon = icon)
    }
}
