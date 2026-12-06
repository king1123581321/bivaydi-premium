package com.bivaydi.premium.surround

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LabeledSlider
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.StatusDot
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.SubPage
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.camera.surround.CameraRef
import com.bivaydi.premium.core.vehicle.camera.surround.FeedHealth
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundCalibration
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundController
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundGlView
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundPosition
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundPreset
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundSafetyGate
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState

/** Simülasyondayken görüntünün üstünde her zaman görünen etiket. */
const val SIMULATION_LABEL = "Simülasyon — araç kameraları erişilemiyor"

/**
 * "360° Görüş": dört çevre kamerasından kâse görünümü (ya da açıkça etiketli simülasyon), tanılama,
 * hazır görünümler ve basit kalibrasyon. Yalnız manevra hızında canlıdır ([SurroundSafetyGate]).
 */
@Composable
fun SurroundScreen(
    controller: SurroundController,
    state: VehicleState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    val speed = state.displaySpeedKmh
    val gear = state.snapshot.gear
    val gearTrusted = !state.isDemo
    val gate = remember { SurroundSafetyGate() }
    val allowed = gate.update(speed, gear, gearTrusted)

    SideEffect { controller.setVehicle(speed, p.dark) }

    // Geri vites (yalnız gerçek kaynaktan): arka görünüm + yanında kuşbakışı; vitesten çıkınca kuşbakışı.
    var prevGear by remember { mutableStateOf(Gear.UNKNOWN) }
    LaunchedEffect(gear, gearTrusted) {
        if (gearTrusted) {
            if (gear == Gear.R && prevGear != Gear.R) controller.setPreset(SurroundPreset.REAR)
            if (gear != Gear.R && prevGear == Gear.R) controller.setPreset(SurroundPreset.BIRDS_EYE)
        }
        prevGear = gear
    }

    SubPage(
        title = "360° Görüş",
        onBack = onBack,
        backLabel = "Araç",
        modifier = modifier,
        trailing = {
            if (gearTrusted && gear == Gear.R) StatusBadge("Geri vites", p.blue)
            if (state.isDemo) StatusBadge("Demo verisi", p.orange)
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val wide = maxWidth > maxHeight
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    ViewCard(controller, allowed, speed, Modifier.weight(1.6f).fillMaxHeight())
                    SidePanel(controller, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    ViewCard(controller, allowed, speed, Modifier.fillMaxWidth().aspectRatio(1f))
                    SidePanel(controller, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ViewCard(controller: SurroundController, allowed: Boolean, speed: Float, modifier: Modifier) {
    val p = LocalApplePalette.current
    val source by controller.source.collectAsStateWithLifecycle()
    val stats by controller.stats.collectAsStateWithLifecycle()
    val feeds by controller.feeds.collectAsStateWithLifecycle()
    val preset by controller.preset.collectAsStateWithLifecycle()
    val corner = 36.dp
    Box(modifier) {
        if (!allowed) {
            Column(
                Modifier.fillMaxSize().appleMaterial(p, corner).padding(40.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StatusGlyph(Icons.Rounded.Speed, p.orange)
                Text("360° görüş yalnız P ve R'de açılır", style = textStyle(28.sp, FontWeight.SemiBold, p.label))
                Text(
                    "Vitesi P'ye ya da R'ye aldığınızda görüntü kendiliğinden açılır. Araç vitesi okunamıyorsa (demo) açılmaz.",
                    style = textStyle(17.sp, FontWeight.Medium, p.secondaryLabel),
                )
            }
            return@Box
        }
        SurroundGlHost(controller, Modifier.fillMaxSize())
        // SurfaceView Compose kırpmasına uymaz: köşeleri zemin rengiyle maskele.
        CornerMask(p.background, corner, Modifier.fillMaxSize())

        val sim = source.kind == SurroundSourceKind.SIMULATION
        Column(Modifier.align(Alignment.TopStart).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sim) {
                Row(
                    Modifier.appleMaterial(p, 22.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatusBadge("Simülasyon", p.orange)
                    Column(Modifier.widthIn(max = 520.dp)) {
                        Text(SIMULATION_LABEL, style = textStyle(17.sp, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        source.reason?.let {
                            Text(it, style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                Row(
                    Modifier.appleMaterial(p, 22.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatusDot(if (stats.anyAlive) p.green else p.orange)
                    Text(
                        if (stats.anyAlive) "Canlı · ${stats.alive.count { it }}/4 kamera" else "Kameralar açılıyor…",
                        style = textStyle(17.sp, FontWeight.SemiBold, p.label), maxLines = 1,
                    )
                }
            }
        }
        if (preset == SurroundPreset.REAR || preset == SurroundPreset.FRONT) {
            Text(
                "KUŞBAKIŞI", style = eyebrow(MinLabelSize, Color.White.copy(alpha = 0.85f)),
                modifier = Modifier.align(Alignment.TopEnd).padding(24.dp),
            )
        }

        // Tüm kameralar düştü: yedek görünüm (zemin karoları + araç) ve açıklama.
        val waiting = feeds.values.any { it.health == FeedHealth.OPENING }
        if (!sim && !stats.anyAlive && !waiting && feeds.isNotEmpty()) {
            Column(
                Modifier.align(Alignment.Center).appleMaterial(p, 30.dp).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatusGlyph(Icons.Rounded.VideocamOff, p.orange, 72.dp)
                Text("Kamera görüntüsü gelmiyor", style = textStyle(22.sp, FontWeight.SemiBold, p.label))
                Text("Sistem kamerayı başka bir uygulamaya vermiş olabilir.", style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel))
                PillButton("Yeniden dene", { controller.retryCameras() }, primary = true, modifier = Modifier.height(TouchTarget))
            }
        }

        CupertinoSegmented(
            options = SurroundPreset.entries.map { it.label },
            selected = preset.ordinal,
            onSelect = { controller.setPreset(SurroundPreset.entries[it]) },
            large = true,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
        )
    }
}

/** GLSurfaceView'i Compose'a bağlar; ekranın yaşam döngüsüne göre duraklatır/sürdürür, kameraları bırakır. */
@Composable
private fun SurroundGlHost(controller: SurroundController, modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var glView by remember { mutableStateOf<SurroundGlView?>(null) }
    AndroidView(factory = { ctx -> controller.createView(ctx).also { glView = it } }, modifier = modifier)
    DisposableEffect(lifecycle, glView) {
        val v = glView
        if (v == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, e ->
                when (e) {
                    Lifecycle.Event.ON_RESUME -> controller.resume()
                    Lifecycle.Event.ON_PAUSE -> controller.pause()
                    else -> Unit
                }
            }
            // addObserver, ekran zaten RESUMED ise ON_RESUME'u hemen iletir.
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                controller.onViewDisposed(v)
            }
        }
    }
}

@Composable
private fun CornerMask(color: Color, radius: Dp, modifier: Modifier) {
    Canvas(modifier) {
        val r = radius.toPx()
        val path = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(r, r)))
        }
        drawPath(path, color)
    }
}

@Composable
private fun SidePanel(controller: SurroundController, modifier: Modifier) {
    var tab by remember { mutableIntStateOf(0) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CupertinoSegmented(
            options = listOf("Durum", "Kameralar", "Kalibrasyon"),
            selected = tab, onSelect = { tab = it }, large = true, modifier = Modifier.fillMaxWidth(),
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            when (tab) {
                0 -> StatusTab(controller)
                1 -> CamerasTab(controller)
                else -> CalibrationTab(controller)
            }
        }
    }
}

@Composable
private fun StatusTab(controller: SurroundController) {
    val p = LocalApplePalette.current
    val source by controller.source.collectAsStateWithLifecycle()
    val stats by controller.stats.collectAsStateWithLifecycle()
    val feeds by controller.feeds.collectAsStateWithLifecycle()
    val probe by controller.probe.collectAsStateWithLifecycle()
    val probing by controller.probing.collectAsStateWithLifecycle()

    GroupedSection(header = "Akış") {
        GroupedRow(
            title = if (source.kind == SurroundSourceKind.CAMERA2) "Araç kameraları (Camera2)" else "Simülasyon",
            subtitle = source.reason,
        )
        SurroundPosition.entries.forEachIndexed { i, pos ->
            val f = feeds[pos]
            val alive = stats.alive.getOrElse(i) { false }
            val color = when {
                alive -> p.green
                f?.health == FeedHealth.FAILED -> p.red
                f?.health == FeedHealth.OPENING -> p.orange
                else -> p.gray
            }
            GroupedRow(
                title = pos.label,
                subtitle = f?.let { s -> listOfNotNull(s.message.ifBlank { null }, if (s.width > 0) "${s.width}×${s.height}" else null).joinToString(" · ") },
                value = if (alive) "%.0f fps · ×%.2f".format(stats.cameraFps[i], stats.gains[i]) else "—",
                trailing = { StatusDot(color, 12.dp) },
            )
        }
        GroupedRow(
            title = "Kare eşleme",
            subtitle = if (stats.sensorTimestamps) "Sensör zaman damgası" else "Varış zamanı (zaman tabanı karşılaştırılamıyor)",
            value = if (stats.synced) "≤16 ms · %.1f ms".format(stats.spreadMs) else "Eşlenmedi",
        )
        GroupedRow(
            title = "Çizim",
            subtitle = stats.error,
            value = "GLES ${if (stats.glVersion >= 3) "3.0" else "2.0"} · %.0f fps".format(stats.renderFps),
            divider = false,
        )
    }

    GroupedSection(
        header = "Kamera keşfi",
        footer = "Bu listeyi araçta fotoğraflayın: hangi kimliklerin göründüğü ve açılabildiği DiLink sürümüne göre değişir.",
    ) {
        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(if (probing) "Taranıyor…" else "Yeniden tara", { controller.runProbe(false) }, enabled = !probing,
                modifier = Modifier.weight(1f).height(TouchTarget))
            PillButton("Açma testi", { controller.runProbe(true) }, primary = true, enabled = !probing,
                modifier = Modifier.weight(1f).height(TouchTarget))
        }
        val lines = probe?.reportLines() ?: listOf(if (probing) "Taranıyor…" else "Henüz taranmadı")
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            lines.forEach { line ->
                Text(line, style = textStyle(MinLabelSize, FontWeight.Normal, p.label).copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}

@Composable
private fun CamerasTab(controller: SurroundController) {
    val p = LocalApplePalette.current
    val assignment by controller.assignment.collectAsStateWithLifecycle()
    val probe by controller.probe.collectAsStateWithLifecycle()
    val forceSim by controller.forceSimulation.collectAsStateWithLifecycle()
    val source by controller.source.collectAsStateWithLifecycle()
    val drop by controller.simDrop.collectAsStateWithLifecycle()
    val options: List<CameraRef?> = listOf<CameraRef?>(null) + (probe?.assignableRefs().orEmpty())

    GroupedSection(
        header = "Kamera eşlemesi",
        footer = "Hangi kimliğin hangi kamera olduğu DOĞRULANMADI. Her konuma dokunarak sırayla seçin ve soldaki " +
            "görüntüden doğru kamerayı onaylayın. Fiziksel alt kameralar \"#mantıksal › fiziksel\" olarak görünür.",
    ) {
        SurroundPosition.entries.forEachIndexed { i, pos ->
            val cur = assignment[pos]
            GroupedRow(
                title = pos.label,
                value = cur?.label ?: "Seçilmedi",
                divider = i < SurroundPosition.entries.size - 1,
                onClick = {
                    if (options.size > 1) {
                        val idx = options.indexOf(cur).let { if (it < 0) 0 else it }
                        controller.setAssignment(pos, options[(idx + 1) % options.size])
                    }
                },
            )
        }
    }
    if (options.size <= 1) {
        Text(
            "Camera2 hiç kamera bildirmedi; eşleme yapılamaz. Durum sekmesindeki keşif listesini fotoğraflayın.",
            style = textStyle(MinLabelSize, FontWeight.Medium, p.orange), modifier = Modifier.padding(horizontal = 18.dp),
        )
    }

    GroupedSection(header = "Kaynak") {
        GroupedRow(
            title = "Simülasyonu kullan",
            subtitle = "Araç kameraları yerine sentetik görüntü",
            trailing = { CupertinoSwitch(forceSim, { controller.setForceSimulation(it) }) },
        )
        GroupedRow(
            title = "Kameraları yeniden dene",
            subtitle = controller.lastCameraFailure,
            onClick = { controller.retryCameras() },
            divider = source.kind == SurroundSourceKind.SIMULATION,
        )
        if (source.kind == SurroundSourceKind.SIMULATION) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Kopma testi (simülasyon)", style = textStyle(17.sp, FontWeight.Medium, p.label))
                val opts = listOf("Yok") + SurroundPosition.entries.map { it.label }
                CupertinoSegmented(
                    options = opts,
                    selected = drop?.let { it.ordinal + 1 } ?: 0,
                    onSelect = { controller.setSimulationDrop(if (it == 0) null else SurroundPosition.entries[it - 1]) },
                )
            }
        }
    }
}

@Composable
private fun CalibrationTab(controller: SurroundController) {
    val p = LocalApplePalette.current
    val cal by controller.calibration.collectAsStateWithLifecycle()
    val gyro by controller.gyroEnabled.collectAsStateWithLifecycle()
    var sel by remember { mutableIntStateOf(0) }
    val pos = SurroundPosition.entries[sel]
    val c = cal.camera(pos)
    val def = SurroundCalibration.defaults().camera(pos)
    val update = { nc: com.bivaydi.premium.core.vehicle.camera.surround.SurroundCameraCalib -> controller.updateCalibration(cal.withCamera(pos, nc)) }
    val commit = { controller.commitCalibration() }

    CupertinoSegmented(
        options = SurroundPosition.entries.map { it.label }, selected = sel, onSelect = { sel = it },
        large = true, modifier = Modifier.fillMaxWidth(),
    )
    GroupedSection(
        header = "${pos.label} kamera",
        footer = "Varsayılanlar ~4,8 m SUV için tahmindir, ölçülmedi. Zemindeki düz çizgiler dikişlerde kırılmayana dek ayarlayın.",
    ) {
        LabeledSlider("Yön (yaw)", "%.0f°".format(c.yawDeg), c.yawDeg, { update(c.copy(yawDeg = it)) },
            (def.yawDeg - 45f)..(def.yawDeg + 45f), onFinished = commit)
        LabeledSlider("Eğim (aşağı)", "%.0f°".format(c.pitchDeg), c.pitchDeg, { update(c.copy(pitchDeg = it)) }, 0f..89f, onFinished = commit)
        LabeledSlider("Yükseklik", "%.2f m".format(c.heightM), c.heightM, { update(c.copy(heightM = it)) }, 0.3f..1.6f, onFinished = commit)
        LabeledSlider("Balıkgözü gücü", "×%.2f".format(c.strength), c.strength, { update(c.copy(strength = it)) }, 0.6f..1.6f, onFinished = commit)
        GroupedRow(
            title = "Görüntü aynalı",
            subtitle = "Geri görüş kameraları çoğu zaman aynalı verir",
            trailing = { CupertinoSwitch(c.flipX, { update(c.copy(flipX = it)); commit() }) },
            divider = false,
        )
    }
    GroupedSection(header = "Genel") {
        LabeledSlider("Dikiş yumuşaklığı", "%.0f°".format(cal.featherDeg), cal.featherDeg,
            { controller.updateCalibration(cal.copy(featherDeg = it)) }, 4f..30f, onFinished = commit)
        GroupedRow(
            title = "Titreşim dengeleme (deneysel)",
            subtitle = if (controller.gyroAvailable) "Ana ünite jiroskobuyla zemin sarsıntısını azaltır" else "Jiroskop yok",
            trailing = { CupertinoSwitch(gyro, { controller.setGyro(it) }, enabled = controller.gyroAvailable) },
        )
        GroupedRow(title = "Varsayılana dön", onClick = { controller.resetCalibration() }, divider = false)
    }
    Text(
        "Ayarlar yalnız bu uygulamada saklanır; araca hiçbir şey gönderilmez.",
        style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), modifier = Modifier.padding(horizontal = 18.dp),
    )
}
