package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Speed
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GlassCard
import com.bivaydi.premium.core.ui.SectionTitle
import android.os.SystemClock
import com.bivaydi.premium.core.vehicle.hud.AssistLive
import com.bivaydi.premium.core.vehicle.hud.HudBroadcaster
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.core.vehicle.camera.CameraRepository

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClusterHudControlScreen(
    manager: ClusterPresentationManager,
    settings: AppSettings,
    hud: HudBroadcaster,
    liveInstruction: HudInstruction?,
    projectedContent: @Composable () -> Unit,
    /** Ekran HUD'u için gerçek araç durumu ve rota özeti. */
    state: VehicleState,
    nav: NavSummary,
    modifier: Modifier = Modifier,
    cameras: CameraRepository? = null,
) {
    val blindSpotCameras = cameras ?: run {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        remember { CameraRepository(ctx.applicationContext) }
    }
    val layoutIdx by settings.clusterLayout.collectAsState()
    val profileIdx by settings.clusterProfile.collectAsState()
    val fps by settings.projectionFps.collectAsState()
    val mirror by settings.hudMirror.collectAsState()
    val mirrorAxisIdx by settings.hudMirrorAxis.collectAsState()
    val hudDesignIdx by settings.hudDesign.collectAsState()
    val mirrorAxis = HudMirrorAxis.entries.getOrElse(mirrorAxisIdx) { HudMirrorAxis.VERTICAL }
    val hudDesign = HudDesign.entries.getOrElse(hudDesignIdx) { HudDesign.PURE_SPEED }
    var hudFullscreen by rememberSaveable { mutableStateOf(false) }
    val assist by AssistLive.reading.collectAsState()
    val broadcast by settings.hudBroadcastEnabled.collectAsState()
    val assistLane by settings.assistLaneWarning.collectAsState()
    val assistHeadway by settings.assistHeadwayWarning.collectAsState()
    val assistCollision by settings.assistCollisionWarning.collectAsState()
    val assistLeadDeparted by settings.assistLeadDeparted.collectAsState()
    val active by manager.active.collectAsState()
    val followWallpaper by settings.clusterFollowWallpaper.collectAsState()
    val diag by ClusterDiagnostics.state.collectAsState()
    val hudLink by com.bivaydi.premium.core.vehicle.hud.HudLinkStatus.state.collectAsState()
    val receiverCheck = remember(broadcast) { hud.receiverCheck() }
    val testUntil by ClusterTestPattern.until.collectAsState()
    var testNow by remember { androidx.compose.runtime.mutableLongStateOf(SystemClock.elapsedRealtime()) }
    androidx.compose.runtime.LaunchedEffect(testUntil) {
        while (true) {
            testNow = SystemClock.elapsedRealtime()
            if (!ClusterTestPattern.isActive(testUntil, testNow)) break
            kotlinx.coroutines.delay(500)
        }
    }
    var testStatus by remember { mutableStateOf<String?>(null) }
    val layout = ClusterLayout.entries.getOrElse(layoutIdx) { ClusterLayout.MAP }
    val profile = ClusterSizeProfile.entries.getOrElse(profileIdx) { ClusterSizeProfile.INCH_10_25 }

    var refreshKey by remember { mutableIntStateOf(0) }
    val displays = remember(refreshKey, layout) { manager.listDisplays(layout) }
    var testManeuver by rememberSaveable { mutableStateOf(Maneuver.RIGHT) }
    var sendStatus by remember { mutableStateOf<String?>(null) }
    val preview = liveInstruction ?: HudInstruction(testManeuver, 350, "Büyükdere Caddesi",
        if (testManeuver == Maneuver.ROUNDABOUT) 2 else null)

    val pal = LocalApplePalette.current

    // Ekran HUD verisi: tam ekranda yalnız gerçek rota; önizlemede rota yoksa test talimatı (aşağıda seçilir).
    val liveHud = CockpitTelemetry.from(state, nav, assist, SystemClock.elapsedRealtime())
    val previewHud = if (liveHud.instruction == null) liveHud.copy(instruction = preview) else liveHud
    if (hudFullscreen) {
        ScreenHudFullscreen(hudDesign, liveHud, mirror, mirrorAxis, onDismiss = { hudFullscreen = false })
    }

    val previewPane: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("GÖSTERGE ÖNİZLEME", style = eyebrow(14.sp, pal.secondaryLabel), modifier = Modifier.padding(start = 18.dp))
            Box(
                Modifier.fillMaxWidth().aspectRatio(1920f / 720f).clip(RoundedCornerShape(28.dp))
                    .background(Color.Black).border(1.dp, pal.separator, RoundedCornerShape(28.dp)),
            ) { projectedContent() }
            Text("EKRAN HUD · ${hudDesign.title.uppercase()}", style = eyebrow(14.sp, pal.secondaryLabel), modifier = Modifier.padding(start = 18.dp))
            ScreenHudView(
                hudDesign, previewHud, mirror, mirrorAxis,
                Modifier.fillMaxWidth().aspectRatio(HUD_ASPECT).clip(RoundedCornerShape(18.dp)).border(1.dp, pal.separator, RoundedCornerShape(18.dp)),
            )
            ThemePickerBar(
                p = pal, items = HudDesign.entries, selected = hudDesign,
                title = { it.title }, subtitle = { it.subtitle }, onSelect = { settings.setHudDesign(it.ordinal) },
                previewAspect = HUD_ASPECT, cardWidth = 210.dp,
            ) { d, pm -> ScreenHudView(d, previewHud, mirrored = false, axis = mirrorAxis, modifier = pm) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Tam ekran HUD'u aç", { hudFullscreen = true }, primary = true)
                Text(
                    if (mirror) "Ayna: ${mirrorAxis.label}" else "Ayna kapalı",
                    style = textStyle(14.sp, FontWeight.Medium, pal.secondaryLabel),
                )
            }
            Text("ARACIN HUD'U (CAN) · YALNIZ OK, MESAFE, SOKAK", style = eyebrow(14.sp, pal.secondaryLabel), modifier = Modifier.padding(start = 18.dp))
            // Aracın kendi HUD'u görüntüyü kendisi çizer; ayna burada uygulanmaz.
            HudPreview(preview, false, Modifier.fillMaxWidth().aspectRatio(3.2f))
            if (liveInstruction == null) {
                CupertinoSegmented(
                    listOf(Maneuver.LEFT, Maneuver.STRAIGHT, Maneuver.RIGHT, Maneuver.UTURN, Maneuver.ROUNDABOUT, Maneuver.ARRIVE).map { it.label() },
                    listOf(Maneuver.LEFT, Maneuver.STRAIGHT, Maneuver.RIGHT, Maneuver.UTURN, Maneuver.ROUNDABOUT, Maneuver.ARRIVE).indexOf(testManeuver),
                    { testManeuver = listOf(Maneuver.LEFT, Maneuver.STRAIGHT, Maneuver.RIGHT, Maneuver.UTURN, Maneuver.ROUNDABOUT, Maneuver.ARRIVE)[it] },
                )
            } else {
                Text("Aktif rotadan canlı talimat gösteriliyor.", style = textStyle(14.sp, FontWeight.Medium, pal.secondaryLabel), modifier = Modifier.padding(start = 18.dp))
            }
        }
    }

    val settingsPane: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            GroupedSection(
                header = "Gösterge ekranları",
                footer = if (displays.isEmpty()) "İkincil ekran bulunamadı. Araçta com.byd.containerservice ekranları burada listelenir." else null,
            ) {
                displays.forEachIndexed { i, d ->
                    GroupedRow(
                        title = "Ekran #${d.displayId} · ${d.name}",
                        subtitle = "${d.width}×${d.height}" + (if (d.isPresentation) " · Presentation" else "") +
                            (if (d.isOn) "" else " · kapalı") + " · yerleşim ${ClusterDisplayRanking.layoutFor(d.name, layout).suffix}" +
                            (if (d.rank <= 1) " · Önerilen" else ""),
                        icon = Icons.Rounded.Speed, iconTint = if (d.rank <= 1) pal.green else pal.indigo,
                        divider = i < displays.lastIndex || active != null,
                        trailing = { PillButton("Yansıt", { manager.show(d.displayId, layout, profile, fps, projectedContent) }, primary = true) },
                    )
                }
                active?.let { r ->
                    GroupedRow(
                        title = when (r) {
                            is ShowResult.ViaPresentation -> "Yansıtılıyor → #${r.displayId}"
                            is ShowResult.ViaActivity -> "Yansıtılıyor (etkinlik) → #${r.displayId}"
                            is ShowResult.Failed -> "Başarısız"
                        },
                        subtitle = (r as? ShowResult.Failed)?.message ?: ClusterDiagnostics.line(diag).ifBlank { null },
                        icon = Icons.Rounded.Cast, iconTint = if (r is ShowResult.Failed) pal.red else pal.green,
                        divider = false,
                        trailing = { PillButton("Durdur", { manager.dismiss() }) },
                    )
                }
                if (displays.isEmpty() && active == null) {
                    GroupedRow("Ekranları yeniden tara", icon = Icons.Rounded.Refresh, iconTint = pal.blue, onClick = { refreshKey++ })
                }
                val testing = ClusterTestPattern.isActive(testUntil, testNow)
                GroupedRow(
                    "Göstergeye test görüntüsü gönder",
                    subtitle = if (testing) "Gösteriliyor · ${ClusterTestPattern.secondsLeft(testUntil, testNow)} sn — göstergede renkli çubuklar görünüyor mu?"
                    else testStatus ?: "10 sn parlak desen: projeksiyonun göstergeye ulaştığını doğrular",
                    icon = Icons.Rounded.Cast, iconTint = pal.orange, divider = false,
                    onClick = {
                        testStatus = startClusterTestPattern(manager, layout, profile, fps, projectedContent)
                        refreshKey++
                    },
                )
            }
            OverDriveCastSection()
            GroupedSection(header = "Yerleşim ve boyut") {
                GroupedRow("Yerleşim", trailing = {
                    CupertinoSegmented(ClusterLayout.entries.map { it.label }, layout.ordinal, { settings.setClusterLayout(it) })
                })
                GroupedRow("Boyut profili", trailing = {
                    CupertinoSegmented(ClusterSizeProfile.entries.map { it.label }, profile.ordinal, { settings.setClusterProfile(it) })
                })
                GroupedRow("Kare hızı", trailing = {
                    CupertinoSegmented(listOf("30 FPS", "60 FPS"), if (fps >= 60) 1 else 0, { settings.setProjectionFps(if (it == 1) 60 else 30) })
                })
                GroupedRow("Kadran rengi duvar kâğıdını izlesin", subtitle = "Koyu/açık ton ve vurgu rengi duvar kâğıdından · yalnız ekran",
                    divider = false, trailing = { CupertinoSwitch(followWallpaper, settings::setClusterFollowWallpaper) })
            }
            GroupedSection(
                header = "Ekran HUD",
                footer = "Torpidoya konan telefon/tablet ya da orta ekran için saf siyah tam ekran gösterge; ön cama yansıtılabilir. " +
                    "Dikey ayna: cihazın üst kenarı cama dönükken. Yatay ayna: cihaz ters konduğunda. " +
                    "Güç, vites, batarya ve menzil yalnız doğrulanmış araç verisinden; takip aralığı ve şerit yalnız AR kamera açıkken tahmindir. " +
                    "Aracın kendi HUD'una görüntü gönderilmez.",
            ) {
                GroupedRow("Ayna modu", subtitle = "Cam yansımasını düzeltir", icon = Icons.Rounded.Flip, iconTint = pal.teal,
                    trailing = { CupertinoSwitch(mirror, settings::setHudMirror) })
                GroupedRow("Ayna ekseni", trailing = {
                    CupertinoSegmented(HudMirrorAxis.entries.map { it.label }, mirrorAxis.ordinal, { settings.setHudMirrorAxis(it) })
                })
                GroupedRow("Tam ekran HUD'u aç", subtitle = hudDesign.title, icon = Icons.Rounded.Fullscreen, iconTint = pal.blue,
                    divider = false, onClick = { hudFullscreen = true })
            }
            GroupedSection(
                header = "Aracın ön cam HUD'u",
                footer = "Deneysel: talimatlar BYD'nin gösterge alıcısı üzerinden aracın iç ağına (CAN) yazılır. Yalnız ok, mesafe ve " +
                    "sokak adı gönderilir; araç kontrolü yoktur. Yalnız DiLink 5.1 / Android 13'ün bir sürümünde doğrulandı; " +
                    "sizin yazılımınızda denenmedi. Sorun görürseniz kapatın. " + hud.diagnostics(),
            ) {
                GroupedRow("Aracın HUD'una gönder (deneysel)", subtitle = com.bivaydi.premium.core.vehicle.hud.HudLinkStatus.receiverText(receiverCheck),
                    icon = Icons.Rounded.Navigation, iconTint = pal.orange,
                    trailing = { CupertinoSwitch(broadcast, settings::setHudBroadcastEnabled) })
                // Durum: kapalı / açık ama rota yok / gönderiliyor / alıcı yok (HUD döngüsü her saniye yazar).
                val linkState = if (!broadcast) com.bivaydi.premium.core.vehicle.hud.HudLinkState.Off else hudLink
                GroupedRow(
                    "Durum", subtitle = com.bivaydi.premium.core.vehicle.hud.HudLinkStatus.text(linkState),
                    icon = Icons.Rounded.Speed,
                    iconTint = when (linkState) {
                        com.bivaydi.premium.core.vehicle.hud.HudLinkState.Sending -> pal.green
                        com.bivaydi.premium.core.vehicle.hud.HudLinkState.Off -> pal.gray
                        com.bivaydi.premium.core.vehicle.hud.HudLinkState.NoRoute -> pal.blue
                        else -> pal.red
                    },
                )
                GroupedRow(
                    "Test talimatı gönder", subtitle = sendStatus, icon = Icons.Rounded.Send, iconTint = pal.blue, divider = false,
                    onClick = if (!broadcast) null else ({
                        sendStatus = when (val r = hud.send(preview, force = true)) {
                            HudBroadcaster.SendResult.Sent -> "Gönderildi — HUD'da ok görünüyor mu?"
                            HudBroadcaster.SendResult.Skipped -> "Az önce gönderildi"
                            HudBroadcaster.SendResult.NotConfigured -> "Yapılandırılmamış"
                            HudBroadcaster.SendResult.ReceiverMissing -> "Alıcı yok"
                            is HudBroadcaster.SendResult.Failed -> "Hata: ${r.message}"
                        }
                    }),
                )
            }
            GroupedSection(
                header = "Sürüş asistanı",
                footer = "Tahmine dayalı uyarılardır; aracı kontrol etmez. Şerit uyarısı, araçtan sinyal bilgisi alınamadığı için sinyal verseniz de çalabilir; bu yüzden varsayılan kapalıdır. Çarpışma uyarısı ve öndeki araç bildirimi tek kameranın ≈ mesafe tahminine dayanır; geç kalabilir ya da yanılabilir, varsayılan kapalıdır.",
            ) {
                GroupedRow("Şerit uyarısı", subtitle = "AR kamerada · 60 km/s üstü · kısa ton",
                    trailing = { CupertinoSwitch(assistLane, settings::setAssistLaneWarning) })
                GroupedRow("Takip mesafesi uyarısı", subtitle = "≈ 1 sn'den yakın takipte ton + sesli uyarı",
                    trailing = { CupertinoSwitch(assistHeadway, settings::setAssistHeadwayWarning) })
                GroupedRow("Çarpışma uyarısı (deneysel)", subtitle = "Tahmini · yalnız uyarı · ≈ 2 sn'den kısa çarpışma zamanında, 30 km/s üstü",
                    trailing = { CupertinoSwitch(assistCollision, settings::setAssistCollisionWarning) })
                GroupedRow("Öndeki araç kalktı", subtitle = "Dururken öndeki araç ≈ 3 m uzaklaşınca kısa ton + sesli bildirim", divider = false,
                    trailing = { CupertinoSwitch(assistLeadDeparted, settings::setAssistLeadDeparted) })
            }
            DriveSceneSettingsSection(settings)
            ArCameraResolutionSection()
            BlindSpotCameraSettings(settings, blindSpotCameras)
            SignalCameraSettingsSection(settings, blindSpotCameras, state)
        }
    }

    BoxWithConstraints(modifier) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                previewPane(Modifier.weight(1.15f).verticalScroll(rememberScrollState()))
                settingsPane(Modifier.weight(1f).verticalScroll(rememberScrollState()))
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                previewPane(Modifier.fillMaxWidth())
                settingsPane(Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * OverDrive "Gösterge paneline aktar": ana uygulama yerine ayrı görevli "bivaydi Gösterge" seçilmeli; yoksa Android
 * tek görevi (ana ekranı) göstergeye taşır ve uygulama orta ekrandan kaybolur. OverDrive yalnız AÇILIR (komut yok).
 */
@Composable
private fun OverDriveCastSection() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pal = LocalApplePalette.current
    val overDrive = remember { OverDriveLauncher.find(ctx) }
    val castDisplay by ClusterCastState.displayId.collectAsState()
    var openStatus by remember { mutableStateOf<String?>(null) }
    GroupedSection(
        header = "OverDrive ile yansıtma",
        footer = "OverDrive ile göstergeye yansıtırken uygulama listesinden 'bivaydi Gösterge'yi seçin; ana uygulama orta ekranda kalır.",
    ) {
        val occupied = ClusterCastPolicy.occupied(castDisplay)
        GroupedRow(
            "bivaydi Gösterge",
            subtitle = when {
                occupied != null -> "Göstergede görünüyor · Ekran #$occupied (ana uygulamanın yansıtması bu ekrana açılmaz)"
                castDisplay != null -> "Orta ekranda açık"
                else -> "Kapalı · OverDrive listesinde 'bivaydi Gösterge' olarak görünür"
            },
            icon = Icons.Rounded.Cast, iconTint = if (occupied != null) pal.green else pal.gray,
        )
        GroupedRow(
            "OverDrive'ı aç",
            subtitle = openStatus ?: overDrive?.let { "${it.label.ifBlank { it.packageName }} · ${it.packageName}" } ?: "OverDrive kurulu değil",
            icon = Icons.Rounded.Speed, iconTint = pal.blue, divider = false,
            trailing = {
                PillButton("Aç", {
                    openStatus = if (OverDriveLauncher.open(ctx)) null else "OverDrive açılamadı"
                }, primary = true, enabled = overDrive != null)
            },
        )
    }
}

fun Maneuver.label(): String = when (this) {
    Maneuver.STRAIGHT -> "Düz"
    Maneuver.LEFT -> "Sol"
    Maneuver.RIGHT -> "Sağ"
    Maneuver.SLIGHT_LEFT -> "Hafif sol"
    Maneuver.SLIGHT_RIGHT -> "Hafif sağ"
    Maneuver.SHARP_LEFT -> "Keskin sol"
    Maneuver.SHARP_RIGHT -> "Keskin sağ"
    Maneuver.UTURN -> "U dönüşü"
    Maneuver.ROUNDABOUT -> "Döner kavşak"
    Maneuver.ARRIVE -> "Varış"
}

fun formatDistance(m: Int): String = if (m >= 1000) "%.1f km".format(m / 1000f) else "${(m / 10) * 10} m"

/** Ön cama yansıyacak HUD: ayna modu açıkken yatay çevrilir (cam yansıması düzelir). */
@Composable
fun HudPreview(instruction: HudInstruction, mirror: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black)
            .graphicsLayer { scaleX = if (mirror) -1f else 1f }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ManeuverArrow(instruction.maneuver, instruction.roundaboutExit, Modifier.size(84.dp))
            Column {
                Text(formatDistance(instruction.distanceMeters), color = DiLinkColors.Green, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(instruction.street, color = Color.White, fontSize = 18.sp, maxLines = 1)
            }
        }
    }
}

@Composable
fun ManeuverArrow(m: Maneuver, exit: Int?, modifier: Modifier = Modifier) {
    val color = DiLinkColors.Green
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val w = size.width
            val stroke = Stroke(w * 0.11f, cap = StrokeCap.Round)
            when (m) {
                Maneuver.ROUNDABOUT -> {
                    drawCircle(color, radius = w * 0.22f, style = Stroke(w * 0.08f))
                    drawLine(color, Offset(w / 2, w * 0.95f), Offset(w / 2, w * 0.72f), w * 0.1f, StrokeCap.Round)
                }
                Maneuver.ARRIVE -> drawCircle(color, radius = w * 0.18f)
                Maneuver.UTURN -> {
                    val p = Path().apply {
                        moveTo(w * 0.65f, w * 0.9f); lineTo(w * 0.65f, w * 0.4f)
                        cubicTo(w * 0.65f, w * 0.1f, w * 0.3f, w * 0.1f, w * 0.3f, w * 0.4f)
                        lineTo(w * 0.3f, w * 0.65f)
                    }
                    drawPath(p, color, style = stroke)
                    arrowHead(this, Offset(w * 0.3f, w * 0.75f), 180f, w, color)
                }
                else -> {
                    val angle = when (m) {
                        Maneuver.LEFT -> -90f; Maneuver.RIGHT -> 90f
                        Maneuver.SLIGHT_LEFT -> -45f; Maneuver.SLIGHT_RIGHT -> 45f
                        Maneuver.SHARP_LEFT -> -135f; Maneuver.SHARP_RIGHT -> 135f
                        else -> 0f
                    }
                    rotate(angle) {
                        drawLine(color, Offset(w / 2, w * 0.88f), Offset(w / 2, w * 0.25f), w * 0.11f, StrokeCap.Round)
                        arrowHead(this, Offset(w / 2, w * 0.15f), 0f, w, color)
                    }
                }
            }
        }
        if (m == Maneuver.ROUNDABOUT && exit != null) {
            Text("$exit", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun arrowHead(scope: androidx.compose.ui.graphics.drawscope.DrawScope, tip: Offset, rotation: Float, w: Float, color: Color) {
    with(scope) {
        rotate(rotation, pivot = tip) {
            val p = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(tip.x - w * 0.18f, tip.y + w * 0.2f)
                lineTo(tip.x + w * 0.18f, tip.y + w * 0.2f)
                close()
            }
            drawPath(p, color)
        }
    }
}

/**
 * Test desenini başlatır; gösterge bağlı değilse önce en uygun ekrana bağlanır. Dönen metin ayarlar satırında görünür.
 */
fun startClusterTestPattern(
    manager: ClusterPresentationManager,
    layout: ClusterLayout,
    profile: ClusterSizeProfile,
    fps: Int,
    content: @Composable () -> Unit,
): String {
    var connected = manager.liveDisplayId()
    if (connected == null) {
        val all = manager.listDisplays(layout)
        val best = all.firstOrNull { it.rank <= 3 } ?: all.firstOrNull()
            ?: return "Gösterge ekranı yok: direksiyondan \"Full/Small screen navi\" seçip yeniden deneyin"
        when (val r = manager.show(best.displayId, layout, profile, fps, content)) {
            is ShowResult.Failed -> return "Bağlanılamadı: ${r.message}"
            is ShowResult.ViaPresentation -> connected = r.displayId
            is ShowResult.ViaActivity -> connected = r.displayId
        }
    }
    ClusterTestPattern.start(SystemClock.elapsedRealtime())
    return "Gönderildi → ekran #$connected"
}

/** AR kamera önizleme çözünürlüğü (PreviewSizePolicy). Değişiklik AR ekranında kamerayı hemen yeniden açar. */
@Composable
private fun ArCameraResolutionSection() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { com.bivaydi.premium.core.vehicle.camera.PreviewSizeStore.get(ctx.applicationContext) }
    val mode by store.mode.collectAsState()
    val modes = com.bivaydi.premium.core.vehicle.camera.PreviewResolutionMode.entries
    val enhanceStore = remember { com.bivaydi.premium.core.vehicle.camera.ImageEnhanceStore.get(ctx.applicationContext) }
    val enhance by enhanceStore.mode.collectAsState()
    val enhanceModes = com.bivaydi.premium.core.vehicle.camera.ImageEnhanceMode.entries
    GroupedSection(
        header = "AR kamera",
        footer = "Otomatik: 1280×720 (en uyumlu). 1080p yalnız kamera listeliyorsa ve bu araçta temiz çalıştığı doğrulandıysa " +
            "seçilir. Görüntü gökkuşağı şeritli/kaymış gelirse 2 sn içinde bir alt çözünürlüğe kendiliğinden geçilir. " +
            "Görüntü iyileştirme yapay zekâ ile netleştirme değildir: parlaklık/kontrast ve gece parlatma (GPU, kare hızını " +
            "düşürmez); cihaz ısınınca kendiliğinden kapanır.",
    ) {
        GroupedRow(
            "Kamera çözünürlüğü",
            trailing = {
                CupertinoSegmented(
                    options = modes.map { it.label },
                    selected = mode.ordinal,
                    onSelect = { store.setMode(modes[it]) },
                )
            },
        )
        GroupedRow(
            "Görüntü iyileştirme", divider = false,
            trailing = {
                CupertinoSegmented(
                    options = enhanceModes.map { it.label },
                    selected = enhance.ordinal,
                    onSelect = { enhanceStore.setMode(enhanceModes[it]) },
                )
            },
        )
    }
}
