package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WeatherNow(val tempC: Int, val code: Int)

/** Ana ekranın ihtiyaç duyduğu her şey (gerçek veriler; DEMO veri asla gerçek gibi gösterilmez). */
data class HomeData(
    val state: VehicleState,
    val nav: NavSummary,
    val tripKm: Double,
    val tripCost: Double?,
    val tripSavings: Double?,
    val sentryArmed: Boolean,
    val sentryEvents: Int,
    val weather: WeatherNow?,
    val paintArgb: Int,
    val greetingName: String = "Yasir",
    /** Kişisel menzil (km, son gerçek sürüşlerin tüketimiyle); demo / yetersiz veri → null. */
    val personalRangeKm: Double? = null,
)

/**
 * Kişisel menzil metinleri (Araç merkezi + ana ekran ortak kullanır).
 * Demo verisinde hiçbir şey gösterilmez; gerçek veri varken değer, yoksa ne zaman geleceği söylenir.
 */
object PersonalRange {
    const val PENDING = "Kişisel menzil: 20 km gerçek sürüşten sonra"

    fun value(km: Double): String = "Kişisel ≈ ${km.toInt()} km"

    /** Gösterilecek satır ve bunun gerçek bir değer olup olmadığı; demo ise null. */
    fun line(isDemo: Boolean, km: Double?): Pair<String, Boolean>? = when {
        isDemo -> null
        km != null -> value(km) to true
        else -> PENDING to false
    }
}

private const val HW = 1720f
private const val HH = 1040f

/** Seçilen düzene göre ana ekran. Dikey ekranda tüm düzenler ortak dikey yerleşime geçer. */
@Composable
fun HomeHost(
    data: HomeData,
    style: LauncherStyle,
    mode: DriveMode,
    palette: ApplePalette,
    mapSlot: MapSlot,
    onOpen: (String) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        if (maxHeight > maxWidth) {
            PortraitHome(data, mode, palette, mapSlot, onOpen, onEdit)
        } else {
            DesignCanvas(HW, HH, Modifier.fillMaxSize()) {
                when (style) {
                    LauncherStyle.STUDIO -> StudioHome(data, mode, palette, mapSlot, onOpen, onEdit)
                    LauncherStyle.SPLIT -> SplitHome(data, mode, palette, mapSlot, onOpen, onEdit)
                    LauncherStyle.GRID -> GridHome(data, mode, palette, mapSlot, onOpen, onEdit)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- yardımcılar

private fun greeting(): String {
    val h = SimpleDateFormat("H", Locale.getDefault()).format(Date()).toIntOrNull() ?: 12
    return when (h) { in 5..11 -> "Günaydın"; in 12..17 -> "İyi günler"; in 18..22 -> "İyi akşamlar"; else -> "İyi geceler" }
}

private fun weatherIcon(code: Int): ImageVector = when (code) {
    0 -> Icons.Rounded.WbSunny
    1, 2 -> Icons.Rounded.WbCloudy
    3, 45, 48 -> Icons.Rounded.Cloud
    in 51..67, in 80..82 -> Icons.Rounded.Grain
    in 71..77, 85, 86 -> Icons.Rounded.AcUnit
    in 95..99 -> Icons.Rounded.Thunderstorm
    else -> Icons.Rounded.Cloud
}

private fun VehicleState.rangeText(): String = snapshot.rangeKm?.takeIf { !isDemo }?.let { "${it.toInt()}" } ?: "—"
private fun VehicleState.socOrNull(): Float? = snapshot.socPercent?.takeIf { !isDemo }

private fun money(v: Double) = "₺" + String.format(Locale("tr", "TR"), "%,.0f", v)

@Composable
private fun DesignScope.Pill(p: ApplePalette, text: String, icon: ImageVector? = null, tint: Color? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(999.u)).background(tint?.copy(alpha = 0.18f) ?: p.fill).clickable(onClick = onClick)
            .padding(horizontal = 22.u, vertical = 14.u),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.u),
    ) {
        if (icon != null) Icon(icon, null, tint = tint ?: p.label, modifier = Modifier.size(26.u))
        Text(text, style = textStyle(22.su, FontWeight.SemiBold, tint ?: p.label))
    }
}

@Composable
private fun DesignScope.TopRight(p: ApplePalette, data: HomeData, mode: DriveMode, onEdit: () -> Unit, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.u), verticalAlignment = Alignment.CenterVertically) {
        data.weather?.let { w ->
            Row(
                Modifier.appleMaterial(p, 999.u).padding(horizontal = 22.u, vertical = 12.u),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.u),
            ) {
                Icon(weatherIcon(w.code), null, tint = p.label, modifier = Modifier.size(26.u))
                Text("${w.tempC}°", style = textStyle(22.su, FontWeight.SemiBold, p.label))
            }
        }
        Text(
            mode.title, style = textStyle(20.su, FontWeight.SemiBold, p.secondaryLabel),
            modifier = Modifier.appleMaterial(p, 999.u).padding(horizontal = 20.u, vertical = 13.u),
        )
        Box(
            Modifier.size(52.u).appleMaterial(p, 26.u).clickable(onClick = onEdit),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Edit, "Düzenle", tint = p.label, modifier = Modifier.size(24.u)) }
    }
}

@Composable
private fun DesignScope.Card(
    p: ApplePalette, modifier: Modifier, tint: Color? = null, onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier.appleMaterial(p, 36.u, tint)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(26.u),
    ) { content() }
}

@Composable
private fun DesignScope.MediaCard(p: ApplePalette, modifier: Modifier, onOpen: (String) -> Unit) {
    Card(p, modifier, onClick = { onOpen("media") }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.u)) {
            Box(
                Modifier.size(112.u).clip(RoundedCornerShape(22.u))
                    .background(Brush.linearGradient(listOf(p.pink, p.indigo, p.blue))),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(48.u)) }
            Column {
                Text("Medya", style = textStyle(26.su, FontWeight.SemiBold, p.label))
                Text("YouTube · Müzik · Podcast", style = textStyle(19.su, FontWeight.Medium, p.secondaryLabel))
                Text("Video yalnızca P'de", style = textStyle(16.su, FontWeight.Medium, p.tertiaryLabel), modifier = Modifier.padding(top = 8.u))
            }
        }
    }
}

@Composable
private fun DesignScope.WhereCard(p: ApplePalette, modifier: Modifier, onOpen: (String) -> Unit) {
    Card(p, modifier, onClick = { onOpen("navigation") }) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Icon(Icons.Rounded.Search, null, tint = p.secondaryLabel, modifier = Modifier.size(24.u))
                Text("Nereye?", style = textStyle(24.su, FontWeight.SemiBold, p.label))
            }
            Row(Modifier.padding(top = 18.u), horizontalArrangement = Arrangement.spacedBy(12.u)) {
                Pill(p, "Ev", Icons.Rounded.Home) { onOpen("navigation") }
                Pill(p, "İş", Icons.Rounded.Work) { onOpen("navigation") }
                Pill(p, "Şarj", Icons.Rounded.Bolt, p.green) { onOpen("navigation") }
            }
        }
    }
}

@Composable
private fun DesignScope.SentryCard(p: ApplePalette, data: HomeData, modifier: Modifier, onOpen: (String) -> Unit) {
    Card(p, modifier, onClick = { onOpen("sentry") }) {
        Column {
            Text("NÖBETÇİ", style = eyebrow(15.su, p.secondaryLabel))
            Text(
                if (data.sentryArmed) "İzliyor" else "Kapalı",
                style = textStyle(34.su, FontWeight.SemiBold, if (data.sentryArmed) p.green else p.label),
                modifier = Modifier.padding(top = 12.u),
            )
            Text("${data.sentryEvents} kayıtlı olay", style = textStyle(19.su, FontWeight.Medium, p.secondaryLabel))
        }
    }
}

@Composable
private fun DesignScope.TodayCard(p: ApplePalette, data: HomeData, modifier: Modifier, onOpen: (String) -> Unit) {
    Card(p, modifier, onClick = { onOpen("telemetry") }) {
        Column {
            Text("BUGÜN", style = eyebrow(15.su, p.secondaryLabel))
            Text("%.1f km".format(data.tripKm).replace('.', ','), style = textStyle(34.su, FontWeight.SemiBold, p.label), modifier = Modifier.padding(top = 12.u))
            val cost = data.tripCost
            val save = data.tripSavings
            Text(
                if (cost != null && save != null) "${money(cost)} · benzine göre ${money(save)} tasarruf" else "Maliyet için doğrulanmış enerji verisi gerekli",
                style = textStyle(18.su, FontWeight.Medium, p.secondaryLabel), maxLines = 2,
            )
        }
    }
}

@Composable
private fun DesignScope.NavCard(p: ApplePalette, data: HomeData, modifier: Modifier, onOpen: (String) -> Unit) {
    val ins = data.nav.instruction
    Card(p, modifier, tint = p.blue, onClick = { onOpen(if (ins != null) "ar" else "navigation") }) {
        Column {
            Text("NAVİGASYON", style = eyebrow(15.su, p.label))
            if (ins != null) {
                Row(Modifier.padding(top = 14.u), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.u)) {
                    TurnGlyph(ins.maneuver, p.label, Modifier.size(64.u))
                    Text(distanceText(ins.distanceMeters), style = displayNumber(56.su, FontWeight.SemiBold, p.label))
                }
                Text(listOfNotNull(ins.street.ifBlank { null }, data.nav.eta).joinToString(" · "), style = textStyle(22.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
            } else {
                Text("Nereye gidiyoruz?", style = textStyle(34.su, FontWeight.SemiBold, p.label), modifier = Modifier.padding(top = 14.u))
                Text("Haritadan seçin ya da telefondan gönderin", style = textStyle(20.su, FontWeight.Medium, p.secondaryLabel))
            }
        }
    }
}

@Composable
private fun DesignScope.EnergyCard(p: ApplePalette, data: HomeData, modifier: Modifier, onOpen: (String) -> Unit) {
    val soc = data.state.socOrNull()
    Card(p, modifier, tint = if (data.state.isCharging()) p.green else null, onClick = { onOpen("telemetry") }) {
        Column {
            Text(if (data.state.isCharging()) "ŞARJ OLUYOR" else "ENERJİ", style = eyebrow(15.su, p.secondaryLabel))
            Text(soc?.let { "${it.toInt()}%" } ?: "—", style = displayNumber(56.su, FontWeight.SemiBold, p.label), modifier = Modifier.padding(top = 12.u))
            Text("${data.state.rangeText()} km menzil", style = textStyle(20.su, FontWeight.Medium, p.secondaryLabel))
            PersonalRange.line(data.state.isDemo, data.personalRangeKm)?.let { (text, real) ->
                Text(
                    text,
                    style = textStyle(if (real) 20.su else 16.su, FontWeight.Medium, if (real) p.secondaryLabel else p.tertiaryLabel),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DesignScope.RangeHeader(p: ApplePalette, data: HomeData, numberSize: Int) {
    val soc = data.state.socOrNull()
    Column {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.u)) {
            val rt = data.state.rangeText()
            Text(rt, style = displayNumber((if (rt == "—") numberSize * 0.5f else numberSize.toFloat()).su, FontWeight.ExtraLight, if (rt == "—") p.tertiaryLabel else p.label))
            Text("km", style = textStyle((numberSize * 0.24f).su, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(bottom = (numberSize * 0.16f).u))
        }
        Box(Modifier.width(330.u).height(8.u).clip(RoundedCornerShape(4.u)).background(p.fill)) {
            if (soc != null) Box(Modifier.width((330 * soc / 100f).u).height(8.u).clip(RoundedCornerShape(4.u)).background(if (soc < 20) p.red else p.green))
        }
        Text(
            soc?.let { "${it.toInt()}% batarya" } ?: if (data.state.isDemo) "Demo · gerçek veri için OverDrive" else "Batarya verisi yok",
            style = textStyle(20.su, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(top = 12.u),
        )
        // Kişisel menzil: OEM menzilinin yanında ikincil değer (yalnız gerçek veri); yoksa ne zaman geleceği.
        PersonalRange.line(data.state.isDemo, data.personalRangeKm)?.let { (text, real) ->
            Text(
                text,
                style = textStyle(if (real) 20.su else 16.su, FontWeight.Medium, if (real) p.secondaryLabel else p.tertiaryLabel),
                maxLines = 1, modifier = Modifier.padding(top = 4.u),
            )
        }
    }
}

// ---------------------------------------------------------------- L1 · Stüdyo

@Composable
private fun DesignScope.StudioHome(data: HomeData, mode: DriveMode, p: ApplePalette, mapSlot: MapSlot, onOpen: (String) -> Unit, onEdit: () -> Unit) {
    Box(
        Modifier.at(0, 0, 1720, 1040).background(
            if (p.dark) Brush.radialGradient(listOf(Color(0xFF1D2636), Color(0xFF0A0D14), Color.Black), center = Offset(1000f * k, 780f * k), radius = 1200f * k)
            else Brush.radialGradient(listOf(Color.White, Color(0xFFE9ECF1), Color(0xFFDADFE6)), center = Offset(1000f * k, 760f * k), radius = 1200f * k),
        ),
    )
    Column(Modifier.offset(40.u, 40.u)) {
        Text("${greeting()} ${data.greetingName}", style = textStyle(30.su, FontWeight.SemiBold, p.label))
        Text(
            listOf(mode.title, if (data.sentryArmed) "Nöbetçi açık" else null).filterNotNull().joinToString(" · "),
            style = textStyle(20.su, FontWeight.Medium, p.secondaryLabel),
        )
        Spacer(Modifier.height(36.u))
        RangeHeader(p, data, 190)
    }
    TopRight(p, data, mode, onEdit, Modifier.align(Alignment.TopEnd).offset((-30).u, 36.u))
    // zemin çizgisi + araç
    Box(Modifier.at(500, 690, 1180, 2).background(Brush.horizontalGradient(listOf(Color.Transparent, p.separator, Color.Transparent))))
    Box(Modifier.at(700, 200, 1000, 560).clip(RoundedCornerShape(44.u))) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
    // widget şeridi
    Row(Modifier.at(0, 850, 1720, 180), horizontalArrangement = Arrangement.spacedBy(20.u)) {
        MediaCard(p, Modifier.weight(1.3f).fillMaxSize(), onOpen)
        WhereCard(p, Modifier.weight(1.2f).fillMaxSize(), onOpen)
        SentryCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
        TodayCard(p, data, Modifier.weight(1.1f).fillMaxSize(), onOpen)
    }
}

// ---------------------------------------------------------------- L2 · Bölünmüş

@Composable
private fun DesignScope.SplitHome(data: HomeData, mode: DriveMode, p: ApplePalette, mapSlot: MapSlot, onOpen: (String) -> Unit, onEdit: () -> Unit) {
    Box(Modifier.at(0, 0, 1060, 1040).clip(RoundedCornerShape(40.u)).clickable { onOpen("navigation") }) {
        mapSlot(Modifier.fillMaxSize(), !p.dark)
        data.nav.instruction?.let { ins ->
            Row(
                Modifier.padding(28.u).appleMaterial(p, 32.u).padding(horizontal = 28.u, vertical = 22.u),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.u),
            ) {
                Box(Modifier.size(92.u).clip(RoundedCornerShape(26.u)).background(Brush.linearGradient(listOf(p.blue, p.indigo))), contentAlignment = Alignment.Center) {
                    TurnGlyph(ins.maneuver, Color.White, Modifier.size(58.u))
                }
                Column {
                    Text(distanceText(ins.distanceMeters), style = displayNumber(50.su, FontWeight.SemiBold, p.label))
                    Text(ins.street.ifBlank { "—" }, style = textStyle(22.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                }
            }
        }
        if (data.nav.eta != null) {
            Row(
                Modifier.align(Alignment.BottomStart).padding(28.u).appleMaterial(p, 999.u).padding(horizontal = 30.u, vertical = 16.u),
                horizontalArrangement = Arrangement.spacedBy(30.u),
            ) {
                Text(data.nav.eta, style = textStyle(26.su, FontWeight.SemiBold, p.label))
                Text("${data.nav.remainingKm?.let { "%.0f km".format(it) } ?: "—"}", style = textStyle(26.su, FontWeight.SemiBold, p.secondaryLabel))
                Text("${data.nav.remainingMin ?: "—"} dk", style = textStyle(26.su, FontWeight.SemiBold, p.secondaryLabel))
            }
        }
        // hız (sürüşte her zaman görünür)
        Column(
            Modifier.align(Alignment.BottomEnd).padding(28.u).appleMaterial(p, 32.u).padding(horizontal = 26.u, vertical = 14.u),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("${data.state.displaySpeedKmh.toInt()}", style = displayNumber(58.su, FontWeight.Light, p.label))
            Text("KM/S", style = eyebrow(14.su, p.secondaryLabel))
        }
    }
    Column(Modifier.at(1084, 0, 636, 1040), verticalArrangement = Arrangement.spacedBy(20.u)) {
        Box(Modifier.fillMaxWidth().height(340.u).appleMaterial(p, 40.u).clickable { onOpen("cluster") }) {
            Box(Modifier.fillMaxSize().padding(top = 60.u, start = 20.u, end = 20.u).clip(RoundedCornerShape(36.u))) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
            Column(Modifier.padding(28.u)) {
                Text("${data.state.rangeText()} km", style = displayNumber(46.su, FontWeight.SemiBold, p.label))
                PersonalRange.line(data.state.isDemo, data.personalRangeKm)?.let { (text, real) ->
                    Text(
                        text, style = textStyle(if (real) 20.su else 16.su, FontWeight.Medium, if (real) p.secondaryLabel else p.tertiaryLabel),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            data.state.socOrNull()?.let {
                Text("${it.toInt()}%", style = textStyle(24.su, FontWeight.SemiBold, p.green), modifier = Modifier.align(Alignment.TopEnd).padding(34.u))
            }
        }
        MediaCard(p, Modifier.fillMaxWidth().height(200.u), onOpen)
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(20.u)) {
            SentryCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
            TodayCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
        }
        TopRight(p, data, mode, onEdit, Modifier.align(Alignment.End))
    }
}

// ---------------------------------------------------------------- L3 · Izgara

@Composable
private fun DesignScope.GridHome(data: HomeData, mode: DriveMode, p: ApplePalette, mapSlot: MapSlot, onOpen: (String) -> Unit, onEdit: () -> Unit) {
    val clock = rememberClockText()
    val date = SimpleDateFormat("EEEE d MMMM", Locale("tr", "TR")).format(Date())
    Row(Modifier.at(20, 0, 1680, 80), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.u)) {
        Text(clock, style = textStyle(34.su, FontWeight.SemiBold, p.label))
        Text(date.replaceFirstChar { it.uppercase() }, style = textStyle(22.su, FontWeight.Medium, p.secondaryLabel))
        Spacer(Modifier.weight(1f))
        TopRight(p, data, mode, onEdit, Modifier)
    }
    Row(Modifier.at(0, 100, 1720, 940), horizontalArrangement = Arrangement.spacedBy(24.u)) {
        Box(Modifier.weight(1.25f).fillMaxSize().appleMaterial(p, 44.u).clickable { onOpen("cluster") }) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        listOf(if (p.dark) Color(0xFF22304A) else Color.White, Color.Transparent),
                        center = Offset(330f * k, 640f * k), radius = 520f * k,
                    ),
                ),
            )
            Column(Modifier.padding(40.u)) {
                Text("SEAL U EV", style = eyebrow(15.su, p.secondaryLabel))
                RangeHeader(p, data, 150)
            }
            Box(Modifier.align(Alignment.Center).offset(y = 120.u).fillMaxWidth().aspectRatio(2.1f).clip(RoundedCornerShape(36.u))) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
        }
        Column(Modifier.weight(2f).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.u)) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.u)) {
                NavCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
                MediaCard(p, Modifier.weight(1f).fillMaxSize(), onOpen)
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.u)) {
                EnergyCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
                SentryCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
                TodayCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
            }
        }
    }
}

// ---------------------------------------------------------------- dikey (9:16)

@Composable
private fun PortraitHome(data: HomeData, mode: DriveMode, p: ApplePalette, mapSlot: MapSlot, onOpen: (String) -> Unit, onEdit: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        DesignCanvas(1000f, 560f, Modifier.fillMaxWidth().aspectRatio(1000f / 560f)) {
            Column(Modifier.offset(30.u, 20.u)) {
                Text("${greeting()} ${data.greetingName}", style = textStyle(34.su, FontWeight.SemiBold, p.label))
                RangeHeader(p, data, 150)
            }
            TopRight(p, data, mode, onEdit, Modifier.align(Alignment.TopEnd).offset((-20).u, 20.u))
            Box(Modifier.at(60, 230, 900, 320).clip(RoundedCornerShape(36.u))) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
        }
        DesignCanvas(1000f, 900f, Modifier.fillMaxWidth().aspectRatio(1000f / 900f)) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.u)) {
                NavCard(p, data, Modifier.fillMaxWidth().height(250.u), onOpen)
                MediaCard(p, Modifier.fillMaxWidth().height(190.u), onOpen)
                Row(Modifier.fillMaxWidth().height(200.u), horizontalArrangement = Arrangement.spacedBy(20.u)) {
                    SentryCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
                    TodayCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
                }
                WhereCard(p, Modifier.fillMaxWidth().height(180.u), onOpen)
            }
        }
        Text(" ", fontSize = 4.sp)
    }
}
