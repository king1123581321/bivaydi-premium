package com.bivaydi.premium.feature.launcher.cockpit

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.bivaydi.premium.core.ui.styledButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CarLayoutMetrics
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.StatusDot
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.carCard
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.labelStyle
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.secondaryStyle
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.ui.titleStyle
import com.bivaydi.premium.core.vehicle.hud.AssistLive
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.feature.launcher.DriveMode
import com.bivaydi.premium.feature.launcher.MapSlot
import com.bivaydi.premium.feature.launcher.TurnGlyph
import com.bivaydi.premium.feature.launcher.distanceText
import kotlin.math.roundToInt

/**
 * Kokpit ölçüleri: [CarLayoutMetrics]'ten türetilir (≤520dp yükseklik → kompakt). Ekranlara sabit serpiştirilmez.
 */
@Immutable
data class CockpitMetrics(
    val base: CarLayoutMetrics,
    /** Alt sabit dock (68–76dp). */
    val dockHeight: Dp,
    /** Dev hız rakamı. */
    val speedSize: TextUnit,
    /** Manevra mesafesi (yüzen navigasyon kartı). */
    val navDistanceSize: TextUnit,
    /** Hız sınırı tabelası çapı. */
    val limitBadge: Dp,
    /** Kaydırılabilir bilgi kartı yüksekliği. */
    val pagerHeight: Dp,
    /** Yüzen medya şeridi yüksekliği (kontroller 56/64dp + iç boşluk). */
    val mediaHeight: Dp,
    /** Harita üstü durum çubuğu. */
    val statusHeight: Dp,
    val navCardMaxWidth: Dp,
    val mediaMaxWidth: Dp,
    val carCardMaxWidth: Dp,
    /** Sol sürüş panelinin genişlik oranı (%33). */
    val leftFraction: Float,
) {
    companion object {
        fun from(m: CarLayoutMetrics): CockpitMetrics = CockpitMetrics(
            base = m,
            dockHeight = if (m.compact) 68.dp else 76.dp,
            speedSize = if (m.compact) 64.sp else 96.sp,
            navDistanceSize = if (m.compact) 26.sp else 30.sp,
            limitBadge = if (m.compact) 48.dp else 60.dp,
            pagerHeight = if (m.compact) 84.dp else 112.dp,
            mediaHeight = if (m.compact) 88.dp else 96.dp,
            statusHeight = if (m.compact) 44.dp else 52.dp,
            navCardMaxWidth = 420.dp,
            mediaMaxWidth = 640.dp,
            carCardMaxWidth = 340.dp,
            leftFraction = 0.33f,
        )
    }
}

/**
 * Kokpit ana ekranı (Tesla Model 3 düzeni, Apple dili ile): solda sürüş paneli (%33), sağda tam kenar harita +
 * yüzen kartlar, altta tam genişlik dock. Yalnız yatay ekranda kullanılır (dikeyde klasik düzen).
 *
 * Güvenlik: bu ekran araca kendisi yazmaz. "Klima" BYD'nin kendi ekranını açar (konfor kontrolleri açık ve araç destekliyorsa
 * kök [onClimate] ile bivaydi'nin Araç kontrolleri sayfasını açar; komutlar orada ComfortController'dan geçer); ses düğmeleri ünitenin
 * medya akışını (AudioManager) değiştirir. Otopilot / hız sabitleyici simgesi yoktur (veri yok, uydurulmaz).
 */
@Composable
fun CockpitHome(
    state: CockpitHomeState,
    palette: ApplePalette,
    paintArgb: Int,
    mapSlot: MapSlot,
    onOpen: (String) -> Unit,
    onCancelRoute: () -> Unit,
    onClassic: () -> Unit,
    modifier: Modifier = Modifier,
    climatePackage: String = "",
    /** "Klima" düğmesi: null = BYD'nin klima ekranı (varsayılan); dolu = kökün verdiği eylem (Araç kontrolleri sayfası). */
    onClimate: (() -> Unit)? = null,
    mediaSlot: (@Composable (Modifier) -> Unit)? = null,
    /** Dock'un sağında bas-konuş mikrofon düğmesi (56dp); null = gizli (ayar kapalı / tanıma servisi yok). */
    voiceSlot: (@Composable () -> Unit)? = null,
    /** "Aracım" kartının altına eklenen içerik (mod seçici, P-Kilidi satırı). */
    carCardExtra: (@Composable () -> Unit)? = null,
    /** Rutin hedef önerisi ("Eve mi gidiyorsunuz?"); null = yok / Vale modu. */
    suggestion: RouteSuggestionUi? = null,
    onSuggestion: () -> Unit = {},
    /** Önümüzdeki bozuk yol / çukur çipi metni ("ÇUKUR · 120 m"); null = yok. */
    hazardChip: String? = null,
    /** "Uygulamalar"ın hemen sağında hızlı bellek temizliği düğmesi (56dp); null = gizli. */
    cleanSlot: (@Composable () -> Unit)? = null,
    /** Uygulama Arşivi web kutucukları (YouTube / YT Music / tarayıcı) için uygulama içi hedef. */
    onOpenInternal: ((String) -> Unit)? = null,
    /** Sol kart (varsayılan Sürüş durumu) ve sağ büyük alan (varsayılan Harita) içerikleri; bkz. [CockpitSlot]. */
    leftSlot: CockpitSlot = CockpitSlot.DRIVE,
    rightSlot: CockpitSlot = CockpitSlot.MAP,
    /** Yuvaya basılı tutunca seçici açılır; null = seçici kapalı. Dönüş (sol, sağ) kalıcı kaydedilir. */
    onSlotsChange: ((CockpitSlot, CockpitSlot) -> Unit)? = null,
    /**
     * Uygulama kökünün sağladığı içerikler (DiPlay, TV, tarayıcı, medya, sahne, kamera). Harita, Sürüş durumu ve uygulama
     * kartı burada çizilir. null ya da desteklenmeyen tür → açıklamalı yer tutucu.
     */
    slotContent: (@Composable (CockpitSlot, CockpitSlotPosition, Modifier) -> Unit)? = null,
) {
    val p = palette
    val assist by AssistLive.reading.collectAsState()
    val fresh = AssistLive.fresh(assist, SystemClock.elapsedRealtime())
    var showCar by rememberSaveable { mutableStateOf(false) }
    var drawer by rememberSaveable { mutableStateOf(false) }
    var picking by remember { mutableStateOf<CockpitSlotPosition?>(null) }
    val pickRequest by CockpitSlotRequests.pending.collectAsState()
    androidx.compose.runtime.LaunchedEffect(pickRequest) {
        val r = pickRequest ?: return@LaunchedEffect
        CockpitSlotRequests.consume()
        if (onSlotsChange != null) picking = r
    }
    androidx.activity.compose.BackHandler(enabled = picking != null) { picking = null }
    val paint = remember(paintArgb) { Color(paintArgb) }
    val leadGap = fresh?.gapSeconds?.takeIf { it.isFinite() && it >= 0f }
    val laneOffset = fresh?.laneOffsetFraction?.takeIf { it.isFinite() }
    // Yuva içeriği: harita / sürüş görünümü / uygulama kartı burada, diğerleri kökten (slotContent).
    val renderSlot: @Composable (CockpitSlot, CockpitSlotPosition, Modifier) -> Unit = { slot, pos, mod ->
        when (slot.kind) {
            CockpitSlot.Kind.MAP -> mapSlot(mod, !p.dark)
            CockpitSlot.Kind.DRIVE -> CockpitRoadView(p, paint, leadGap, laneOffset, state.blindSpotLeft, state.blindSpotRight, mod.background(p.surface))
            CockpitSlot.Kind.APP -> CockpitAppCard(p, slot.packageName, mod)
            else -> if (slotContent != null) slotContent(slot, pos, mod) else CockpitSlotUnavailable(p, slot, mod)
        }
    }
    val leftContent: @Composable (Modifier) -> Unit = { mod -> renderSlot(leftSlot, CockpitSlotPosition.LEFT, mod) }
    val rightContent: @Composable (Modifier) -> Unit = { mod -> renderSlot(rightSlot, CockpitSlotPosition.RIGHT, mod) }
    val pickLeft: (() -> Unit)? = onSlotsChange?.let { { picking = CockpitSlotPosition.LEFT } }
    val pickRight: (() -> Unit)? = onSlotsChange?.let { { picking = CockpitSlotPosition.RIGHT } }
    // Duvar kâğıdı panellerin arkasında: sol panel ve dock Park'ta hafif saydam, sürüşte neredeyse opak.
    val drive = state.mode == DriveMode.DRIVE
    val wallpaperOn = com.bivaydi.premium.core.ui.rememberWallpaper(p) != null
    val panelP = if (!wallpaperOn) p else p.copy(surface = with(com.bivaydi.premium.core.ui.WallpaperTokens) {
        p.surface.copy(alpha = if (drive) PanelAlphaDrive else PanelAlpha)
    })

    BoxWithConstraints(modifier.fillMaxSize().background(p.background)) {
        val m = remember(maxHeight) { CarLayoutMetrics.fromHeight(maxHeight) }
        val cm = remember(m) { CockpitMetrics.from(m) }
        val leftW = maxWidth * cm.leftFraction
        com.bivaydi.premium.core.ui.WallpaperBackdrop(
            p, Modifier.fillMaxSize(), com.bivaydi.premium.core.ui.WallpaperSurface.Cockpit, drive = drive,
        )
        CompositionLocalProvider(LocalCarMetrics provides m) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    DrivingPanel(
                        state, leadGap, laneOffset,
                        panelP, cm, paint, onOpen, Modifier.width(leftW).fillMaxHeight(),
                        collision = fresh?.collisionAlert == true,
                        slot = if (leftSlot.kind != CockpitSlot.Kind.DRIVE) leftContent else null,
                        onLongPress = pickLeft,
                    )
                    MapArea(
                        state, p, cm, mapSlot, if (CockpitSlots.showsMediaStrip(rightSlot)) mediaSlot else null, onOpen, onCancelRoute,
                        showCar = showCar, onCloseCar = { showCar = false },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        carCardExtra = carCardExtra, suggestion = suggestion, onSuggestion = onSuggestion, hazardChip = hazardChip,
                        content = if (rightSlot.kind != CockpitSlot.Kind.MAP) rightContent else null,
                        onLongPress = pickRight,
                    )
                }
                CockpitDock(
                    state, panelP, cm, climatePackage, showCar,
                    onClimate = onClimate,
                    onToggleCar = { showCar = !showCar }, onOpen = onOpen, onClassic = onClassic, onDrawer = { drawer = true },
                    voiceSlot = voiceSlot,
                    cleanSlot = cleanSlot,
                )
            }
            // Uygulama Arşivi (iOS App Library dili): dock'taki "Uygulamalar" düğmesinden (sağ alt) yayla büyür.
            com.bivaydi.premium.feature.launcher.applibrary.AppLibraryOverlay(
                visible = drawer, onDismiss = { drawer = false }, palette = p,
                origin = androidx.compose.ui.graphics.TransformOrigin(0.72f, 1f),
                onOpenInternal = onOpenInternal,
            )
            // Yuva seçici: yuvaya basılı tutunca (sol kart / sağ alan).
            AnimatedVisibility(
                visible = picking != null && onSlotsChange != null,
                enter = fadeIn(appleSpring()), exit = fadeOut(appleSpring()),
                modifier = Modifier.fillMaxSize(),
            ) {
                val pos = picking ?: CockpitSlotPosition.RIGHT
                Box(Modifier.fillMaxSize()) {
                    CockpitSlotPicker(
                        p = p, position = pos,
                        current = if (pos == CockpitSlotPosition.LEFT) leftSlot else rightSlot,
                        onPick = { choice ->
                            val (l, r) = CockpitSlots.assign(leftSlot, rightSlot, pos, choice)
                            onSlotsChange?.invoke(l, r)
                            picking = null
                        },
                        onDismiss = { picking = null },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- sol: sürüş paneli

@Composable
private fun DrivingPanel(
    s: CockpitHomeState, leadGap: Float?, laneOffset: Float?, p: ApplePalette, cm: CockpitMetrics, paint: Color,
    onOpen: (String) -> Unit, modifier: Modifier,
    collision: Boolean = false,
    /** Sol kartın içeriği; null = sürüş görünümü (şeritler, araç, "Sürüşe Hazır"). */
    slot: (@Composable (Modifier) -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val m = cm.base
    Column(
        modifier.background(p.surface)
            .drawBehind { drawLine(p.border, Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height), 1.dp.toPx()) }
            .padding(m.gutter),
        verticalArrangement = Arrangement.spacedBy(m.gutter),
    ) {
        TelemetryStrip(s, p, cm)
        BatteryRow(s, p, m)
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(ContinuousRoundedShape(if (slot != null) m.cardCorner else 0.dp))
                .slotLongPress(onLongPress),
        ) {
            if (slot != null) slot(Modifier.fillMaxSize())
            else CockpitRoadView(p, paint, leadGap, laneOffset, s.blindSpotLeft, s.blindSpotRight, Modifier.fillMaxSize())
            // ≈ çarpışma uyarısı (AR kamerası tahmini; deneysel, yalnız uyarı): üstte nabız gibi kırmızı şerit
            if (collision) com.bivaydi.premium.core.ui.CollisionAlertBar(
                Modifier.align(Alignment.TopCenter), showLabel = false, color = p.red,
            )
            when {
                // Başka içerik seçiliyken yalnız güvenlik uyarısı (çarpışma) üstte kalır.
                slot != null && !collision -> Unit
                collision -> Text(
                    "≈ Çarpışma riski · Tahmini · yalnız uyarı", style = m.labelStyle(p.red), maxLines = 1,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp),
                )
                leadGap != null -> Text(
                    "Öndeki araç · ${"%.1f".format(leadGap).replace('.', ',')} sn",
                    style = m.labelStyle(if (leadGap < 1f) p.orange else p.secondaryLabel), maxLines = 1,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                s.mode == DriveMode.CHARGE -> Text(
                    "Şarj oluyor", style = m.titleStyle(p.green), maxLines = 1, modifier = Modifier.align(Alignment.TopCenter),
                )
                // Sürüşte görüntü verisi yoksa sakin: yalnız şeritler ve araç (metin yok)
                s.mode == DriveMode.PARK -> Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Sürüşe Hazır", style = m.titleStyle(p.label), maxLines = 1)
                    if (!m.compact) {
                        Text(
                            "Öndeki araçlar AR kamerası açıkken çizilir", style = m.labelStyle(p.secondaryLabel),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                else -> Unit
            }
        }
        InfoPager(s, p, m, Modifier.fillMaxWidth().height(cm.pagerHeight))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
            ShortcutPill("Enerji", Icons.Rounded.Bolt, p.green, p, m, Modifier.weight(1f)) { onOpen("telemetry") }
            ShortcutPill("Kamera", Icons.Rounded.Videocam, p.blue, p, m, Modifier.weight(1f)) { onOpen("ar") }
            ShortcutPill(
                if (s.sentryArmed) "İzliyor" else "Nöbetçi", Icons.Rounded.Shield, if (s.sentryArmed) p.green else p.gray,
                p, m, Modifier.weight(1f),
            ) { onOpen("sentry") }
        }
    }
}

/** Dev hız (eşit genişlikli) · KM/S; sağda hız sınırı tabelası ve P R N D. */
@Composable
private fun TelemetryStrip(s: CockpitHomeState, p: ApplePalette, cm: CockpitMetrics) {
    val m = cm.base
    val speedColor by animateColorAsState(if (s.overLimit) p.red else p.label, appleSpring(), label = "speedColor")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${s.speedKmh}", style = displayNumber(cm.speedSize, FontWeight.Light, speedColor), maxLines = 1)
            Text("KM/S", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(m.gutter)) {
            s.speedLimitKmh?.let { SpeedLimitBadge(it, p, m, cm.limitBadge) }
            GearSelector(s.gear, p, m)
        }
    }
}

/** Avrupa tipi hız sınırı tabelası (beyaz zemin, kırmızı halka). */
@Composable
private fun SpeedLimitBadge(limit: Int, p: ApplePalette, m: CarLayoutMetrics, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Color.White).border(size * 0.09f, p.red, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("$limit", style = textStyle(m.titleSize, FontWeight.Bold, Color.Black), maxLines = 1)
    }
}

/** P R N D: etkin vites parlak, diğerleri sönük; vites bilinmiyorsa (DEMO / veri yok) hepsi sönük. */
@Composable
private fun GearSelector(gear: Gear?, p: ApplePalette, m: CarLayoutMetrics) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(Gear.P, Gear.R, Gear.N, Gear.D).forEach { g ->
            val active = gear == g
            val c by animateColorAsState(if (active) p.label else p.tertiaryLabel, appleSpring(), label = "gear${g.name}")
            Text(g.name, style = textStyle(m.titleSize, if (active) FontWeight.Bold else FontWeight.Medium, c), maxLines = 1)
        }
    }
}

/** Batarya / menzil çubuğu: yalnız doğrulanmış veri; DEMO'da turuncu "Demo" rozeti + açıklama. */
@Composable
private fun BatteryRow(s: CockpitHomeState, p: ApplePalette, m: CarLayoutMetrics) {
    val soc = s.socPercent
    when {
        soc != null -> Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val tint = if (s.lowBattery) p.orange else p.green
            if (s.charging) Icon(Icons.Rounded.Bolt, "Şarj oluyor", tint = p.green, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(p.fill)) {
                Box(Modifier.fillMaxWidth((soc / 100f).coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(tint))
            }
            Text(
                listOfNotNull("${soc.roundToInt()}%", s.rangeKm?.let { "$it km" }).joinToString(" · "),
                style = m.secondaryStyle(if (s.lowBattery) p.orange else p.label), maxLines = 1,
            )
        }
        s.isDemo -> Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatusBadge("Demo", p.orange)
            Text(
                "Batarya OverDrive bağlanınca görünür", style = m.secondaryStyle(p.secondaryLabel),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
        }
        else -> Text(
            "Batarya verisi bekleniyor", style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

private enum class CockpitPage { ENERGY, TIRES, BLIND_SPOT }

/** Kaydırılabilir küçük kartlar + sayfa noktaları: tüketim · lastikler (yalnız gerçek veri) · kör nokta. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoPager(s: CockpitHomeState, p: ApplePalette, m: CarLayoutMetrics, modifier: Modifier) {
    val hasTires = s.tires != null
    val pages = remember(hasTires) {
        buildList {
            add(CockpitPage.ENERGY)
            if (hasTires) add(CockpitPage.TIRES)
            add(CockpitPage.BLIND_SPOT)
        }
    }
    val pager = rememberPagerState(pageCount = { pages.size })
    Box(modifier.carCard(p, m, elevated = true)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { i ->
            Column(
                Modifier.fillMaxSize().padding(horizontal = m.cardPadding, vertical = 10.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                when (pages.getOrNull(i)) {
                    CockpitPage.ENERGY -> EnergyPage(s, p, m)
                    CockpitPage.TIRES -> TiresPage(s, p, m)
                    CockpitPage.BLIND_SPOT -> BlindSpotPage(s, p, m)
                    null -> Unit
                }
            }
        }
        if (pages.size > 1) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = m.cardPadding),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pages.size) { i ->
                    val on = i == pager.currentPage
                    Box(Modifier.size(if (on) 8.dp else 6.dp).clip(CircleShape).background(if (on) p.blue else p.tertiaryLabel))
                }
            }
        }
    }
}

@Composable
private fun EnergyPage(s: CockpitHomeState, p: ApplePalette, m: CarLayoutMetrics) {
    Text("TÜKETİM", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
    val avg = s.avgKwhPer100Km
    if (avg != null) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(CockpitText.kwh100(avg), style = m.titleStyle(p.label), maxLines = 1)
            Text("kWh/100 km", style = m.secondaryStyle(p.secondaryLabel), maxLines = 1)
        }
        Text(
            s.tripKwhPer100Km?.let { "Bu yolculuk ${CockpitText.kwh100(it)} · ${CockpitText.km(s.tripKm)}" } ?: "Son ~300 km gerçek ortalama",
            style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    } else {
        Text("Henüz yeterli veri yok", style = m.titleStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "Ortalama 20 km gerçek sürüşten sonra", style = m.secondaryStyle(p.secondaryLabel),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TiresPage(s: CockpitHomeState, p: ApplePalette, m: CarLayoutMetrics) {
    val tires = s.tires ?: return
    Text("LASTİK BASINCI · BAR", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
    Row(Modifier.fillMaxWidth()) {
        tires.all().forEach { (name, t) ->
            Column(Modifier.weight(1f)) {
                Text(
                    CockpitText.bar(t.pressureKpa),
                    style = m.titleStyle(if (t.isLow || t.isHigh) p.orange else p.label), maxLines = 1,
                )
                Text(name, style = m.labelStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun BlindSpotPage(s: CockpitHomeState, p: ApplePalette, m: CarLayoutMetrics) {
    Text("KÖR NOKTA", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
    if (s.blindSpotLeft == null && s.blindSpotRight == null) {
        Text("Radar verisi yok", style = m.titleStyle(p.label), maxLines = 1)
        Text(
            "Aracın kör nokta bilgisi OverDrive ile gelir", style = m.secondaryStyle(p.secondaryLabel),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    } else {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
            BlindSide("Sol", s.blindSpotLeft, p, m, Modifier.weight(1f))
            BlindSide("Sağ", s.blindSpotRight, p, m, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BlindSide(side: String, busy: Boolean?, p: ApplePalette, m: CarLayoutMetrics, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusDot(
            when (busy) { true -> p.orange; false -> p.green; null -> p.tertiaryLabel },
            10.dp,
        )
        Text(
            "$side · " + when (busy) { true -> "Araç var"; false -> "Boş"; null -> "Veri yok" },
            style = m.titleStyle(if (busy == true) p.orange else p.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ShortcutPill(
    label: String, icon: ImageVector, tint: Color, p: ApplePalette, m: CarLayoutMetrics, modifier: Modifier, onClick: () -> Unit,
) {
    // Yüzey etkin tuş stilinden (Ana ekranı düzenle → Tuş stili).
    val t = com.bivaydi.premium.core.ui.rememberButtonTokens(com.bivaydi.premium.core.ui.ButtonRole.Secondary)
    Row(
        modifier.height(m.secondaryTarget)
            .styledButtonCompat(com.bivaydi.premium.core.ui.ButtonRole.Secondary, m.innerCorner, onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, null, tint = if (t.accentContent) tint else t.content, modifier = Modifier.size(22.dp))
        Text(label, style = m.labelStyle(t.content), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- sağ: harita + yüzen kartlar

@Composable
private fun MapArea(
    s: CockpitHomeState, p: ApplePalette, cm: CockpitMetrics, mapSlot: MapSlot,
    mediaSlot: (@Composable (Modifier) -> Unit)?, onOpen: (String) -> Unit, onCancelRoute: () -> Unit,
    showCar: Boolean, onCloseCar: () -> Unit, modifier: Modifier,
    carCardExtra: (@Composable () -> Unit)? = null,
    suggestion: RouteSuggestionUi? = null,
    onSuggestion: () -> Unit = {},
    hazardChip: String? = null,
    /** Haritanın yerine geçen içerik (durum çubuğunun altında kart); null = tam kenar harita. */
    content: (@Composable (Modifier) -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val m = cm.base
    BoxWithConstraints(modifier.clipToBounds()) {
        val navW = minOf(maxWidth * 0.48f, cm.navCardMaxWidth)
        val carW = minOf(maxWidth * 0.40f, cm.carCardMaxWidth)
        val mediaW = minOf(maxWidth - m.gutter * 2, cm.mediaMaxWidth)
        val carMaxH = (maxHeight - cm.statusHeight - cm.mediaHeight - m.gutter * 3).coerceAtLeast(m.secondaryTarget * 2)
        val top = cm.statusHeight + m.gutter / 2

        if (content == null) {
            // Tam kenar harita (diğer düzenlerle aynı kaynak: DiPlay CarPlay haritası ya da kendi haritamız)
            Box(Modifier.fillMaxSize().slotLongPress(onLongPress)) { mapSlot(Modifier.fillMaxSize(), !p.dark) }
            // Durum çubuğu okunurluğu için üstte yumuşak geçiş
            Box(
                Modifier.fillMaxWidth().height(cm.statusHeight + m.gutter * 2)
                    .background(Brush.verticalGradient(listOf(p.background.copy(alpha = 0.85f), Color.Transparent))),
            )
        } else {
            // Seçilen içerik: durum çubuğunun altında, kenarlardan boşluklu sürekli köşeli kart.
            Box(
                Modifier.fillMaxSize().padding(start = m.gutter, end = m.gutter, bottom = m.gutter, top = cm.statusHeight)
                    .clip(ContinuousRoundedShape(m.cardCorner)).slotLongPress(onLongPress),
            ) { content(Modifier.fillMaxSize()) }
        }
        StatusBar(s, p, m, Modifier.align(Alignment.TopEnd).fillMaxWidth().height(cm.statusHeight).padding(horizontal = m.gutter))

        Column(
            Modifier.align(Alignment.TopStart).padding(start = m.gutter, top = top).width(navW),
            verticalArrangement = Arrangement.spacedBy(m.gutter / 2),
        ) {
            if (s.routeActive) NavCard(s, p, cm, onOpen, onCancelRoute, Modifier.fillMaxWidth())
            // Harita yokken arama çubuğu içeriğin üstüne binmez (rota kartı ise sürüşte en önemli bilgi: kalır).
            else if (content == null) SearchBar(p, m, Modifier.fillMaxWidth(), suggestion, onSuggestion) { onOpen("navigation") }
            s.nav.cameraAheadM?.let { dist ->
                Text(
                    "HIZ KAMERASI · $dist m", style = eyebrow(m.labelSize, Color.White), maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(p.orange).padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            // Bozuk yol hafızası: yalnız yerel, ≥3 kez hissedilmiş noktaya yaklaşırken (turuncu = uyarı).
            hazardChip?.let { chip ->
                Text(
                    chip, style = eyebrow(m.labelSize, Color.White), maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(p.orange).padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = showCar,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = m.gutter, top = top).width(carW),
            enter = fadeIn(appleSpring()), exit = fadeOut(appleSpring()),
        ) {
            CarInfoCard(s, p, m, onCloseCar, Modifier.fillMaxWidth().heightIn(max = carMaxH), carCardExtra)
        }

        mediaSlot?.invoke(Modifier.align(Alignment.BottomStart).padding(m.gutter).width(mediaW).height(cm.mediaHeight))
    }
}

/** Üst durum çubuğu: Nöbetçi, Wi-Fi, Bluetooth, ağ, saat (yalnız elimizdeki gerçek durumlar). */
@Composable
private fun StatusBar(s: CockpitHomeState, p: ApplePalette, m: CarLayoutMetrics, modifier: Modifier) {
    val clock = rememberClockText()
    val net = s.network
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.End)) {
        if (s.sentryArmed) Icon(Icons.Rounded.Shield, "Nöbetçi açık", tint = p.green, modifier = Modifier.size(22.dp))
        Icon(
            if (net.wifiOn == false) Icons.Rounded.WifiOff else Icons.Rounded.Wifi, "Wi-Fi",
            tint = when {
                net.wifiOn == true && net.label == "Wi-Fi" -> p.green
                net.wifiOn == true -> p.label
                else -> p.tertiaryLabel
            },
            modifier = Modifier.size(22.dp),
        )
        Icon(
            if (net.bluetoothOn == false) Icons.Rounded.BluetoothDisabled else Icons.Rounded.Bluetooth, "Bluetooth",
            tint = if (net.bluetoothOn == true) p.label else p.tertiaryLabel,
            modifier = Modifier.size(22.dp),
        )
        Text(
            if (net.online) net.label else "Çevrimdışı", style = m.labelStyle(if (net.online) p.secondaryLabel else p.orange),
            maxLines = 1,
        )
        Text(clock, style = textStyle(20.sp, FontWeight.SemiBold, p.label), maxLines = 1)
    }
}

/** Yüzen navigasyon kartı: sıradaki manevra, mesafe, varış; "Rotayı İptal Et" (mevcut rota iptali). */
@Composable
private fun NavCard(
    s: CockpitHomeState, p: ApplePalette, cm: CockpitMetrics, onOpen: (String) -> Unit, onCancelRoute: () -> Unit, modifier: Modifier,
) {
    val m = cm.base
    val ins = s.nav.instruction
    Column(
        modifier.appleMaterial(p, m.cardCorner).clickable { onOpen("ar") }.padding(m.cardPadding),
        verticalArrangement = Arrangement.spacedBy(m.gutter / 2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
            Box(
                Modifier.size(m.secondaryTarget).clip(RoundedCornerShape(m.innerCorner)).background(p.blue),
                contentAlignment = Alignment.Center,
            ) {
                if (ins != null) TurnGlyph(ins.maneuver, Color.White, Modifier.size(34.dp))
                else Icon(Icons.Rounded.Navigation, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f)) {
                // Kaynak etiketi: yönlendirme CarPlay bildiriminden geliyorsa (kendi rotamız yokken).
                if (s.nav.fromCarPlay) {
                    Text("CARPLAY", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
                }
                if (ins != null) {
                    Text(distanceText(ins.distanceMeters), style = displayNumber(cm.navDistanceSize, FontWeight.SemiBold, p.label), maxLines = 1)
                    if (ins.street.isNotBlank()) {
                        Text(ins.street, style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    val t = s.nav.sourceText?.takeIf { s.nav.fromCarPlay && it.isNotBlank() } ?: "Rota hazırlanıyor"
                    Text(t, style = m.titleStyle(p.label), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val eta = CockpitText.etaLine(s.nav)
        if (eta.isNotBlank()) Text(eta, style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        // CarPlay rotası bu uygulamadan iptal edilemez (iPhone'da yönetilir): düğme yalnız kendi rotamızda.
        if (!s.nav.fromCarPlay) {
            val shape = RoundedCornerShape(m.innerCorner)
            Row(
                // Tuş stili sisteminden (basma 0.96 + parlaklık); elle çizilmiş yüzey yok.
                Modifier.fillMaxWidth().height(m.secondaryTarget)
                    .styledButton(com.bivaydi.premium.core.ui.ButtonRole.Secondary, shape, onCancelRoute),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                Icon(Icons.Rounded.Close, null, tint = p.red, modifier = Modifier.size(22.dp))
                Text("Rotayı İptal Et", style = textStyle(m.secondarySize, FontWeight.SemiBold, p.red), maxLines = 1)
            }
        }
    }
}

/**
 * Rota yokken kompakt arama çubuğu (64dp): haritadaki aramayı açar. Rutin hedef önerisi varsa aynı cam kartın
 * altında ince ayraçla ikinci satır (64dp): "Eve mi gidiyorsunuz?" — dokununca rota başlar.
 */
@Composable
private fun SearchBar(
    p: ApplePalette, m: CarLayoutMetrics, modifier: Modifier,
    suggestion: RouteSuggestionUi? = null, onSuggestion: () -> Unit = {}, onClick: () -> Unit,
) {
    Column(modifier.appleMaterial(p, m.cardCorner)) {
        Row(
            Modifier.fillMaxWidth().height(TouchTarget).clickable(onClick = onClick).padding(horizontal = m.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = p.secondaryLabel, modifier = Modifier.size(26.dp))
            Text("Hedef Ara", style = m.titleStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.ChevronRight, null, tint = p.tertiaryLabel, modifier = Modifier.size(24.dp))
        }
        AnimatedVisibility(visible = suggestion != null, enter = fadeIn(appleSpring()), exit = fadeOut(appleSpring())) {
            val sg = suggestion ?: return@AnimatedVisibility
            Column {
                Box(Modifier.fillMaxWidth().padding(start = m.cardPadding).height(1.dp).background(p.separator))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = TouchTarget).clickable(onClick = onSuggestion)
                        .padding(horizontal = m.cardPadding, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(
                        when (sg.kind) {
                            RouteSuggestionUi.Kind.HOME -> Icons.Rounded.Home
                            RouteSuggestionUi.Kind.WORK -> Icons.Rounded.Work
                            RouteSuggestionUi.Kind.OTHER -> Icons.Rounded.Place
                        },
                        p.blue, 36.dp,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(sg.title, style = m.titleStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sg.subtitle, style = m.labelStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = p.tertiaryLabel, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

/** Kapatılabilir "Aracım" kartı: model, batarya/menzil (yalnız gerçek), Nöbetçi, yolculuk, lastik özeti. */
@Composable
private fun CarInfoCard(
    s: CockpitHomeState, p: ApplePalette, m: CarLayoutMetrics, onClose: () -> Unit, modifier: Modifier,
    extra: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.appleMaterial(p, m.cardCorner).verticalScroll(rememberScrollState()).padding(m.cardPadding),
        verticalArrangement = Arrangement.spacedBy(m.gutter / 2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ARACIM", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
                Text("BYD Seal U EV", style = m.titleStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            RoundIconButton(Icons.Rounded.Close, "Kapat", onClose, size = m.secondaryTarget)
        }
        if (s.isDemo) StatusBadge("Demo", p.orange)
        val pending = if (s.isDemo) "OverDrive bekleniyor" else "Veri bekleniyor"
        InfoLine("Batarya", s.socPercent?.let { "${it.roundToInt()}%" } ?: pending, if (s.socPercent == null) p.tertiaryLabel else null, p, m)
        InfoLine("Menzil", s.rangeKm?.let { "$it km" } ?: pending, if (s.rangeKm == null) p.tertiaryLabel else null, p, m)
        s.personalRangeKm?.let { InfoLine("Kişisel menzil", "≈ $it km", null, p, m) }
        InfoLine("Nöbetçi", if (s.sentryArmed) "İzliyor" else "Kapalı", if (s.sentryArmed) p.green else null, p, m)
        InfoLine("Bu yolculuk", CockpitText.km(s.tripKm), null, p, m)
        s.tires?.let { t ->
            val warn = t.all().any { (_, tire) -> tire.isLow || tire.isHigh }
            InfoLine("Lastikler", if (warn) "Kontrol edin" else "Normal", if (warn) p.orange else p.green, p, m)
        }
        extra?.invoke()
    }
}

@Composable
private fun InfoLine(label: String, value: String, valueColor: Color?, p: ApplePalette, m: CarLayoutMetrics) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = m.secondaryStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(value, style = m.secondaryStyle(valueColor ?: p.label), maxLines = 1)
    }
}

// ---------------------------------------------------------------- alt: dock

@Composable
private fun CockpitDock(
    s: CockpitHomeState, p: ApplePalette, cm: CockpitMetrics, climatePackage: String, showCar: Boolean,
    onClimate: (() -> Unit)? = null,
    onToggleCar: () -> Unit, onOpen: (String) -> Unit, onClassic: () -> Unit, onDrawer: () -> Unit,
    voiceSlot: (@Composable () -> Unit)? = null,
    cleanSlot: (@Composable () -> Unit)? = null,
) {
    val m = cm.base
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().height(cm.dockHeight).background(p.surface)
            .drawBehind { drawLine(p.border, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1.dp.toPx()) }
            .padding(horizontal = m.gutter),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(m.gutter),
    ) {
        // Sol: ayarlar · Klasik/Kokpit geçişi · Aracım
        DockButton(Icons.Rounded.Settings, "Araç ve ayarlar", p, m) { onOpen("vehicle") }
        CupertinoSegmented(listOf("Klasik", "Kokpit"), 1, { if (it == 0) onClassic() }, large = true)
        DockButton(Icons.Rounded.DirectionsCar, "Aracım", p, m, active = showCar, onClick = onToggleCar)

        // Orta: Klima — yalnız BYD'nin kendi klima ekranını açar (araca komut yok) + hava sıcaklığı (salt okunur)
        Row(
            Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(m.gutter, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val shape = RoundedCornerShape(m.innerCorner)
            Row(
                Modifier.height(TouchTarget)
                    .styledButton(com.bivaydi.premium.core.ui.ButtonRole.Secondary, shape, { onClimate?.invoke() ?: CockpitLaunchers.openClimate(ctx, climatePackage) })
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.AcUnit, null, tint = p.teal, modifier = Modifier.size(26.dp))
                Text("Klima", style = textStyle(m.secondarySize, FontWeight.SemiBold, p.label), maxLines = 1)
            }
            s.weatherTempC?.let { t ->
                Column {
                    Text("HAVA", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
                    Text("$t°", style = m.titleStyle(p.label), maxLines = 1)
                }
            }
        }

        // Sağ: (sesli komut) · uygulamalar · müzik · telefon · ses (ünitenin medya akışı)
        voiceSlot?.invoke()
        DockButton(Icons.Rounded.Apps, "Uygulamalar", p, m, onClick = onDrawer)
        cleanSlot?.invoke()
        DockButton(Icons.Rounded.MusicNote, "Müzik", p, m) { onOpen("media") }
        DockButton(Icons.Rounded.LiveTv, "TV", p, m) { onOpen("iptv") }
        // Telefon ekranı (rehber, son aramalar, tuş takımı); kök "phone" kimliğini açar.
        DockButton(Icons.Rounded.Call, "Telefon", p, m) { onOpen("phone") }
        DockButton(Icons.Rounded.VolumeDown, "Sesi azalt", p, m) { CockpitLaunchers.adjustMediaVolume(ctx, up = false) }
        DockButton(Icons.Rounded.VolumeUp, "Sesi artır", p, m) { CockpitLaunchers.adjustMediaVolume(ctx, up = true) }
    }
}

/** Dock simge düğmesi: 56dp hedef; etkin → mavi simge (etkileşim). */
@Composable
private fun DockButton(
    icon: ImageVector, description: String, p: ApplePalette, m: CarLayoutMetrics, active: Boolean = false, onClick: () -> Unit,
) {
    // Yüzey etkin tuş stilinden; etkin → seçili yüzey + mavi simge (etkileşim).
    val role = if (active) com.bivaydi.premium.core.ui.ButtonRole.Selected else com.bivaydi.premium.core.ui.ButtonRole.Secondary
    val t = com.bivaydi.premium.core.ui.rememberButtonTokens(role)
    val fg by animateColorAsState(if (active && t.accentContent) p.blue else t.content, appleSpring(), label = "dockFg")
    Box(
        Modifier.size(m.secondaryTarget).styledButtonCompat(role, m.innerCorner, onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = fg, modifier = Modifier.size(26.dp)) }
}

/** Kokpit tuşları: etkin tuş stili + sürekli köşe (Pro Mono'da keskin). */
private fun Modifier.styledButtonCompat(
    role: com.bivaydi.premium.core.ui.ButtonRole, corner: androidx.compose.ui.unit.Dp, onClick: () -> Unit,
): Modifier = styledButton(role, com.bivaydi.premium.core.ui.ContinuousRoundedShape(corner), onClick)
