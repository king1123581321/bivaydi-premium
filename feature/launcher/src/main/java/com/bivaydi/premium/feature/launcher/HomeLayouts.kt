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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Dashboard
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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.staticCompositionLocalOf
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.rememberButtonTokens
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.CarLayoutMetrics
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.overWallpaper
import com.bivaydi.premium.core.ui.rememberWallpaper
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.carCard
import com.bivaydi.premium.core.ui.labelStyle
import com.bivaydi.premium.core.ui.secondaryStyle
import com.bivaydi.premium.core.ui.titleStyle
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.cockpit.COCKPIT_TOGGLE_ID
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
    /** "Şimdi Çalınıyor" dikey kartı (media modülü); verilmezse launcher'ın kendi medya kartı. */
    mediaSlot: (@Composable (Modifier) -> Unit)? = null,
    /** DiPlay canlı CarPlay haritası akıyor mu (medya alanındaki telefon kartının durum satırı için). */
    projectionStreaming: Boolean = false,
) {
    // Duvar kâğıdı varsa kartlar hafif cam olur (Park), sürüşte neredeyse opak; renk anlamları değişmez.
    val p = if (rememberWallpaper(palette) != null) palette.overWallpaper(mode == DriveMode.DRIVE) else palette
    CompositionLocalProvider(LocalApplePalette provides p, LocalProjectionStreaming provides projectionStreaming) {
        BoxWithConstraints(modifier) {
            if (maxHeight > maxWidth) {
                PortraitHome(data, mode, p, mapSlot, onOpen, onEdit)
            } else if (style == LauncherStyle.SPLIT || style == LauncherStyle.COCKPIT) {
                // Bölünmüş düzen gerçek dp ile (spec oranları + CarLayoutMetrics): %40 harita/araç · %35 medya · %25 kısayol.
                // Kokpit tam ekran olarak BivaydiRoot'ta çizilir; buraya düşerse güvenli yedek Bölünmüş düzendir.
                SplitHome(data, mode, p, mapSlot, mediaSlot, onOpen, onEdit, Modifier.fillMaxSize())
            } else {
                DesignCanvas(HW, HH, Modifier.fillMaxSize(), minTextSp = MinLabelSize.value) {
                    when (style) {
                        // WIDGETS uygulama kökünde WidgetHome ile çizilir (ayarlara erişir); buraya düşerse Stüdyo.
                        LauncherStyle.STUDIO, LauncherStyle.WIDGETS -> StudioHome(data, mode, p, mapSlot, onOpen, onEdit)
                        LauncherStyle.GRID -> GridHome(data, mode, p, mapSlot, onOpen, onEdit)
                        LauncherStyle.SPLIT, LauncherStyle.COCKPIT -> Unit
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- yardımcılar

/** Medya alanındaki telefon kartı için DiPlay akış durumu (HomeHost sağlar). */
private val LocalProjectionStreaming = staticCompositionLocalOf { false }

/** Medya alanı: seçime göre müzik kartı ya da telefon yansıtma kartı (uzun basma → "Bu alana koy"). */
@Composable
private fun MediaSlot(modifier: Modifier, music: @Composable (Modifier) -> Unit) =
    HomeSlotHost(LocalProjectionStreaming.current, modifier, music)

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
    val t = rememberButtonTokens(ButtonRole.Secondary, tint)
    val fg = tint ?: t.content
    Row(
        Modifier.styledButton(ButtonRole.Secondary, RoundedCornerShape(50), onClick, tint = tint)
            .padding(horizontal = 22.u, vertical = 14.u),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.u),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(26.u))
        Text(text, style = textStyle(22.su, FontWeight.SemiBold, fg))
    }
}

@Composable
private fun DesignScope.TopRight(
    p: ApplePalette, data: HomeData, mode: DriveMode, onEdit: () -> Unit, modifier: Modifier,
    /** Verilirse "Kokpit" hızlı geçiş kapsülü (yalnız yatay düzenlerde). */
    onCockpit: (() -> Unit)? = null,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.u), verticalAlignment = Alignment.CenterVertically) {
        val bt = rememberButtonTokens(ButtonRole.Secondary)
        if (onCockpit != null) {
            Row(
                Modifier.height(maxOf(52.u, TouchTarget)).styledButton(ButtonRole.Secondary, RoundedCornerShape(50), onCockpit)
                    .padding(horizontal = 24.u),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.u),
            ) {
                Icon(Icons.Rounded.Dashboard, null, tint = if (bt.accentContent) p.blue else bt.content, modifier = Modifier.size(24.u))
                Text("Kokpit", style = textStyle(20.su, FontWeight.SemiBold, bt.content))
            }
        }
        // 2026-12: üst sağ kapsüllerin hepsi aynı yükseklikte (≥64dp) — önce Park/hava kapsülü daha kısaydı.
        val chipH = maxOf(52.u, TouchTarget)
        data.weather?.let { w ->
            Row(
                Modifier.height(chipH).appleMaterial(p, chipH / 2).padding(horizontal = 24.u),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.u),
            ) {
                Icon(weatherIcon(w.code), null, tint = p.label, modifier = Modifier.size(26.u))
                Text("${w.tempC}°", style = textStyle(22.su, FontWeight.SemiBold, p.label))
            }
        }
        Box(
            Modifier.height(chipH).appleMaterial(p, chipH / 2).padding(horizontal = 24.u),
            contentAlignment = Alignment.Center,
        ) { Text(mode.title, style = textStyle(20.su, FontWeight.SemiBold, p.secondaryLabel), maxLines = 1) }
        Box(
            // ≥64dp dokunma hedefi (ölçekli tasarımda da)
            Modifier.size(chipH).styledButton(ButtonRole.Secondary, CircleShape, onEdit),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Edit, "Düzenle", tint = bt.content, modifier = Modifier.size(24.u)) }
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
            .padding(24.u),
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
                if (cost != null && save != null) "${money(cost)} · benzine göre ${money(save)} tasarruf" else "Maliyet: enerji verisi bekleniyor",
                style = textStyle(18.su, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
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
        val rt = data.state.rangeText()
        if (rt == "—") {
            // 2026-12: dev "—— km" + boş çubuk yerine zarif yer tutucu: küçük büyük-harf etiket + açıklayıcı başlık.
            Text("MENZİL", style = eyebrow(15.su, p.secondaryLabel))
            Text(
                "Araç verisi bekleniyor", style = displayNumber((numberSize * 0.26f).su, FontWeight.Light, p.label),
                maxLines = 1, modifier = Modifier.padding(top = 8.u),
            )
        } else {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.u)) {
                Text(rt, style = displayNumber(numberSize.toFloat().su, FontWeight.ExtraLight, p.label))
                Text("km", style = textStyle((numberSize * 0.24f).su, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(bottom = (numberSize * 0.16f).u))
            }
        }
        if (soc != null) Box(Modifier.width(330.u).height(8.u).clip(RoundedCornerShape(4.u)).background(p.fill)) {
            Box(Modifier.width((330 * soc / 100f).u).height(8.u).clip(RoundedCornerShape(4.u)).background(if (soc < LOW_SOC) p.orange else p.green))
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
    // Duvar kâğıdı seçiliyse zemin onundur (BivaydiRoot → WallpaperBackdrop); "Düz" seçiliyse stüdyo ışığı.
    if (com.bivaydi.premium.core.ui.rememberWallpaper(p) == null) Box(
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
    TopRight(p, data, mode, onEdit, Modifier.align(Alignment.TopEnd).offset((-30).u, 36.u), onCockpit = { onOpen(COCKPIT_TOGGLE_ID) })
    // zemin çizgisi + araç
    Box(Modifier.at(500, 690, 1180, 2).background(Brush.horizontalGradient(listOf(Color.Transparent, p.separator, Color.Transparent))))
    Box(Modifier.at(700, 200, 1000, 560).clip(RoundedCornerShape(44.u))) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
    // widget şeridi
    Row(Modifier.at(0, 850, 1720, 180), horizontalArrangement = Arrangement.spacedBy(20.u)) {
        MediaSlot(Modifier.weight(1.3f).fillMaxSize()) { mod -> MediaCard(p, mod, onOpen) }
        WhereCard(p, Modifier.weight(1.2f).fillMaxSize(), onOpen)
        SentryCard(p, data, Modifier.weight(1f).fillMaxSize(), onOpen)
        TodayCard(p, data, Modifier.weight(1.1f).fillMaxSize(), onOpen)
    }
}

// ---------------------------------------------------------------- L2 · Bölünmüş (spec 40 / 35 / 25)

/** Kısayol tanımı: hedef sekme (ya da düzenleyici), simge, renkli kare zemin. */
private data class HomeShortcut(val id: String, val label: String, val icon: ImageVector, val tint: Color)

@Composable
private fun SplitHome(
    data: HomeData, mode: DriveMode, p: ApplePalette, mapSlot: MapSlot,
    mediaSlot: (@Composable (Modifier) -> Unit)?,
    onOpen: (String) -> Unit, onEdit: () -> Unit, modifier: Modifier,
) {
    val m = LocalCarMetrics.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
        NavVehicleCard(data, mode, p, m, mapSlot, onOpen, Modifier.weight(0.40f).fillMaxHeight())
        MediaSlot(Modifier.weight(0.35f).fillMaxHeight()) { mod ->
            if (mediaSlot != null) {
                mediaSlot(mod)
            } else {
                DesignCanvas(636f, 1040f, mod, minTextSp = MinLabelSize.value) {
                    MediaCard(p, Modifier.fillMaxSize(), onOpen)
                }
            }
        }
        val shortcuts = listOf(
            HomeShortcut("navigation", "Harita", Icons.Rounded.Map, p.blue),
            HomeShortcut("carplay", "CarPlay", Icons.Rounded.CastConnected, p.indigo),
            // Kadran dock'ta zaten var; bu kutu Kokpit düzenine hızlı geçiştir.
            HomeShortcut(COCKPIT_TOGGLE_ID, "Kokpit", Icons.Rounded.Dashboard, p.teal),
            HomeShortcut("sentry", if (data.sentryArmed) "İzliyor" else "Nöbetçi", Icons.Rounded.Shield, if (data.sentryArmed) p.green else p.gray),
            HomeShortcut("telemetry", "Enerji", Icons.Rounded.Bolt, p.green),
            HomeShortcut(EDIT_ID, "Düzen", Icons.Rounded.Edit, p.gray),
        )
        ShortcutGrid(shortcuts, p, m, { id -> if (id == EDIT_ID) onEdit() else onOpen(id) }, Modifier.weight(0.25f).fillMaxHeight())
    }
}

private const val EDIT_ID = "__edit"

/** %40: harita (rota varken manevra kartı) + menzil + ana rota eylemi (64dp). */
@Composable
private fun NavVehicleCard(
    data: HomeData, mode: DriveMode, p: ApplePalette, m: CarLayoutMetrics, mapSlot: MapSlot,
    onOpen: (String) -> Unit, modifier: Modifier,
) {
    val ins = data.nav.instruction
    val routeActive = ins != null || data.nav.eta != null
    Column(modifier.carCard(p, m).padding(m.cardPadding), verticalArrangement = Arrangement.spacedBy(m.gutter)) {
        // Başlık satırı: bağlam (eyebrow) · sağda varış özeti ya da hava + mod
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (routeActive) "NAVİGASYON" else "SEAL U EV",
                style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1, modifier = Modifier.weight(1f),
            )
            val right = if (routeActive) {
                listOfNotNull(
                    data.nav.eta?.let { "Varış $it" },
                    data.nav.remainingKm?.let { "%.0f km".format(it) },
                    data.nav.remainingMin?.let { "$it dk" },
                ).joinToString(" · ")
            } else {
                listOfNotNull(data.weather?.let { "${it.tempC}°" }, mode.title).joinToString(" · ")
            }
            Text(right, style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Harita (kartın en büyük alanı); dokununca tam harita
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(m.innerCorner)).clickable { onOpen("navigation") },
        ) {
            mapSlot(Modifier.fillMaxSize(), !p.dark)
            if (ins != null) {
                Row(
                    Modifier.padding(12.dp).appleMaterial(p, m.innerCorner + 4.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.size(m.secondaryTarget).clip(RoundedCornerShape(m.innerCorner)).background(p.blue),
                        contentAlignment = Alignment.Center,
                    ) { TurnGlyph(ins.maneuver, Color.White, Modifier.size(34.dp)) }
                    Column {
                        Text(distanceText(ins.distanceMeters), style = displayNumber(32.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                        if (ins.street.isNotBlank()) {
                            Text(ins.street, style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            data.nav.cameraAheadM?.let { dist ->
                Text(
                    "HIZ KAMERASI · $dist m",
                    style = eyebrow(m.labelSize, Color.White), maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
                        .clip(RoundedCornerShape(50)).background(p.orange).padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            // Sürüşte hız her zaman görünür
            if (mode == DriveMode.DRIVE) {
                Column(
                    Modifier.align(Alignment.BottomEnd).padding(12.dp).appleMaterial(p, m.innerCorner + 4.dp)
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val limit = data.nav.speedLimit
                    val speed = data.state.displaySpeedKmh
                    Text("${speed.toInt()}", style = displayNumber(32.sp, FontWeight.Medium, if (limit != null && speed > limit * 1.05f) p.red else p.label))
                    Text("KM/S", style = eyebrow(m.labelSize, p.secondaryLabel))
                }
            }
        }
        // Menzil: doğrulanmış veri varsa dev rakam; yoksa zarif yer tutucu (demo veri gerçek gibi gösterilmez)
        val range = data.state.snapshot.rangeKm?.takeIf { !data.state.isDemo }
        val soc = data.state.socOrNull()
        val low = soc != null && soc < LOW_SOC
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (range != null) {
                Text("${range.toInt()}", style = displayNumber(40.sp, FontWeight.SemiBold, if (low) p.orange else p.label), maxLines = 1)
                Text("km menzil", style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, modifier = Modifier.padding(bottom = 6.dp).weight(1f))
                soc?.let {
                    Text("${it.toInt()}%", style = m.titleStyle(if (low) p.orange else p.green), maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
                }
            } else {
                Column(Modifier.weight(1f)) {
                    Text("Menzil", style = m.titleStyle(p.label), maxLines = 1)
                    Text(
                        if (data.state.isDemo) "Gerçek değer OverDrive bağlanınca görünür" else "Araç verisi bekleniyor",
                        style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        PersonalRange.line(data.state.isDemo, data.personalRangeKm)?.let { (text, real) ->
            if (real) Text(text, style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Ana rota eylemi (64dp, kart içi düğme köşesi 16dp)
        val bt = rememberButtonTokens(ButtonRole.Secondary)
        Row(
            Modifier.fillMaxWidth().height(TouchTarget)
                .styledButton(ButtonRole.Secondary, ContinuousRoundedShape(m.innerCorner), { onOpen(if (routeActive) "ar" else "navigation") }),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Rounded.Navigation, null, tint = if (bt.accentContent) p.blue else bt.content, modifier = Modifier.size(24.dp))
            Text(
                if (routeActive) "Rotayı yönet" else "Nereye gidiyoruz?",
                style = textStyle(m.secondarySize, FontWeight.SemiBold, bt.content), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

/** %25: 2 sütunlu kısayol ızgarası (4–6 kutu), her kutu ≥56dp hedef, renkli kare simge + 14sp etiket. */
@Composable
private fun ShortcutGrid(
    items: List<HomeShortcut>, p: ApplePalette, m: CarLayoutMetrics, onClick: (String) -> Unit, modifier: Modifier,
) {
    val tile = rememberButtonTokens(ButtonRole.Tile)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(m.gutter)) {
        items.take(6).chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
                row.forEach { s ->
                    Column(
                        // Kısayol kutusu: etkin tuş stilinin "kutu" yüzeyi (basınca 0.94 + parlaklık, yay).
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = m.secondaryTarget)
                            .styledButton(ButtonRole.Tile, ContinuousRoundedShape(m.cardCorner), { onClick(s.id) }).padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        IconTile(s.icon, s.tint, if (m.compact) 40.dp else 48.dp)
                        Text(
                            s.label, style = m.labelStyle(tile.content), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = if (m.compact) 6.dp else 10.dp),
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Düşük menzil eşiği (%); altında menzil ve yüzde turuncu (spec: AccentWarning). */
private const val LOW_SOC = 20f

// ---------------------------------------------------------------- L3 · Izgara

@Composable
private fun DesignScope.GridHome(data: HomeData, mode: DriveMode, p: ApplePalette, mapSlot: MapSlot, onOpen: (String) -> Unit, onEdit: () -> Unit) {
    val clock = rememberClockText()
    val date = SimpleDateFormat("EEEE d MMMM", Locale("tr", "TR")).format(Date())
    Row(Modifier.at(20, 0, 1680, 80), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.u)) {
        Text(clock, style = textStyle(34.su, FontWeight.SemiBold, p.label))
        Text(date.replaceFirstChar { it.uppercase() }, style = textStyle(22.su, FontWeight.Medium, p.secondaryLabel))
        Spacer(Modifier.weight(1f))
        TopRight(p, data, mode, onEdit, Modifier, onCockpit = { onOpen(COCKPIT_TOGGLE_ID) })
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
                MediaSlot(Modifier.weight(1f).fillMaxSize()) { mod -> MediaCard(p, mod, onOpen) }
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
                MediaSlot(Modifier.fillMaxWidth().height(190.u)) { mod -> MediaCard(p, mod, onOpen) }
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
