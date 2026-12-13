package com.bivaydi.premium.feature.navigation

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.bivaydi.premium.core.ui.CarTokens
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.liquidGlass
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.CameraTransform
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.camera.isBackground
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.navigation.vision.HorizonCalibrationStore
import com.bivaydi.premium.feature.navigation.vision.VisionResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Kameradan son karenin zamanı (TextureView.onSurfaceTextureUpdated'dan; durum nesnesi değil → kare başına yeniden oluşturma yok). */
class ArFrameClock {
    @Volatile var lastFrameMs: Long? = null
        private set

    fun onFrame(nowMs: Long = SystemClock.elapsedRealtime()) { lastFrameMs = nowMs }
    fun reset() { lastFrameMs = null }
}

/**
 * AR ekranının "Otomatik" modu durumu: koordinatör kararı, AR demo, kare saati, karanlık algılayıcı.
 * Tercihler `bivaydi_ar` dosyasında (MainActivity niyet ekstraları da buraya yazar).
 */
@Stable
class ArAutoController internal constructor(private val prefs: SharedPreferences) {
    internal val coordinator = ArNavigationCoordinator()
    var decision by mutableStateOf(ArDecision.INITIAL)
        private set
    var demoOn by mutableStateOf(prefs.getBoolean(KEY_DEMO, false))
        private set
    /** Ekran görüntüsü için: demo bu mesafede dondurulur (< 0 → akan senaryo). */
    internal val demoHoldM: Double? = prefs.getInt(KEY_DEMO_HOLD, -1).takeIf { it >= 0 }?.toDouble()
    var demoFrame by mutableStateOf<ArDemoFrame?>(null)
        internal set
    val frames = ArFrameClock()
    internal val darkness = DarknessDetector()
    private var lastInput: ArInput? = null

    val view: ArView get() = decision.view

    fun setDemo(on: Boolean) {
        demoOn = on
        prefs.edit().putBoolean(KEY_DEMO, on).apply()
        if (!on) demoFrame = null
    }

    internal fun step(input: ArInput) {
        lastInput = input
        val d = coordinator.update(input)
        if (d != decision) decision = d
    }

    fun toggleManual() {
        coordinator.toggleManual(lastInput?.maneuverKey)
        lastInput?.let { step(it.copy(nowMs = SystemClock.elapsedRealtime())) }
    }

    companion object {
        const val PREFS = "bivaydi_ar"
        const val KEY_DEMO = "ar_demo"
        const val KEY_DEMO_HOLD = "ar_demo_hold_m"
        const val KEY_CAMERA = "ar_camera_id"
    }
}

@Composable
fun rememberArAutoController(): ArAutoController {
    val ctx = LocalContext.current
    return remember { ArAutoController(ctx.applicationContext.getSharedPreferences(ArAutoController.PREFS, Context.MODE_PRIVATE)) }
}

/** Yunuslama/yalpa (derece); çizim aşamasında okunur. */
@Stable
class ArTiltState {
    var pitchDeg by mutableFloatStateOf(0f)
        internal set
    var rollDeg by mutableFloatStateOf(0f)
        internal set
}

/**
 * Cihazın dönme-vektörü sensörü (jiroskop füzyonlu GAME_ROTATION_VECTOR, yoksa ROTATION_VECTOR) →
 * [TiltSmoother]. Sensör yoksa sıfır kalır. [enabled] false olunca ya da ekrandan çıkınca dinleyici kaldırılır.
 */
@Composable
fun rememberArTilt(enabled: Boolean, speedMps: () -> Double): ArTiltState {
    val ctx = LocalContext.current
    val st = remember { ArTiltState() }
    val speed by rememberUpdatedState(speedMps)
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = enabled && life.isAtLeast(Lifecycle.State.STARTED)
    DisposableEffect(active) {
        val sm = if (active) ctx.getSystemService(SensorManager::class.java) else null
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sm == null || sensor == null) {
            st.pitchDeg = 0f; st.rollDeg = 0f
            return@DisposableEffect onDispose { }
        }
        val smoother = TiltSmoother()
        val rot = FloatArray(9)
        var lastPublishMs = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (runCatching { SensorManager.getRotationMatrixFromVector(rot, e.values) }.isFailure) return
                val now = SystemClock.elapsedRealtime()
                val t = smoother.update(rot[6].toDouble(), rot[7].toDouble(), rot[8].toDouble(), now, speed())
                if (now - lastPublishMs >= 33L) {
                    lastPublishMs = now
                    st.pitchDeg = t.pitchDeg.toFloat()
                    st.rollDeg = t.rollDeg.toFloat()
                }
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        runCatching { sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME) }
        onDispose {
            runCatching { sm.unregisterListener(listener) }
            st.pitchDeg = 0f; st.rollDeg = 0f
        }
    }
    return st
}

/** Saniyede bir, TextureView'dan 32×18 küçük kare alıp ortalama parlaklığı bildirir (karanlık algısı). */
@Composable
private fun LumaProbe(enabled: Boolean, view: () -> TextureView?, onLuma: (Double, Long) -> Unit) {
    val cb by rememberUpdatedState(onLuma)
    val v by rememberUpdatedState(view)
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = enabled && life.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val bmp = Bitmap.createBitmap(LUMA_W, LUMA_H, Bitmap.Config.ARGB_8888)
        val px = IntArray(LUMA_W * LUMA_H)
        try {
            while (isActive) {
                delay(1_000L)
                val tv = v() ?: continue
                if (!tv.isAvailable || tv.width == 0 || tv.height == 0) continue
                val ok = runCatching {
                    tv.getBitmap(bmp)
                    bmp.getPixels(px, 0, LUMA_W, 0, 0, LUMA_W, LUMA_H)
                }.isSuccess
                if (ok) cb(DarknessDetector.meanLuma(px), SystemClock.elapsedRealtime())
            }
        } finally {
            bmp.recycle()
        }
    }
}

private const val LUMA_W = 32
private const val LUMA_H = 18

/** GPS → yumuşatılmış yön + ölü hesapla konum → [ArScene]. */
internal class ArSceneSource {
    private val bearing = BearingSmoother()

    fun onGps(g: GpsSample?) {
        g ?: return
        val t = g.elapsedRealtimeMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
        bearing.update(g.bearing.toDouble(), g.hasBearing, g.speedKmh / 3.6, t)
    }

    fun scene(
        nowMs: Long,
        gps: GpsSample?,
        ins: HudInstruction?,
        lanes: List<Lane>,
        route: List<Pair<Double, Double>>?,
        nearestIndex: Int,
        stepLat: Double?,
        stepLon: Double?,
        previous: RouteStep? = null,
    ): ArScene? {
        val heading = bearing.bearingDeg
        val trusted = gps != null && heading != null && gps.accuracyM in 0f..35f
        if (!trusted || gps == null || heading == null) {
            return ArSceneGeometry.build(ins, lanes, null, nearestIndex, null, null, null, null, null)
        }
        val age = nowMs - gps.elapsedRealtimeMs
        val dt = if (gps.elapsedRealtimeMs <= 0L || age < 0L || age > 3_000L) 0.0 else age / 1000.0
        val (lat, lon) = ArSceneGeometry.predict(gps.latitude, gps.longitude, gps.speedKmh / 3.6, heading, dt)
        return ArSceneGeometry.buildWithLookback(ins, lanes, route, nearestIndex, stepLat, stepLon, lat, lon, heading, previous)
    }
}

private fun maneuverKeyOf(c: NavigationController): Long? {
    val r = c.route ?: return null
    if (c.liveInstruction == null) return null
    return ArNavigationCoordinator.maneuverKey(System.identityHashCode(r), c.stepIndex)
}

private fun fallbackText(f: CameraFeed): String = when (f) {
    CameraFeed.DARK -> "Görüntü çok karanlık · harita"
    CameraFeed.LOST -> "Kamera görüntüsü kesildi · harita"
    else -> "Kamera kullanılamıyor · harita"
}

/**
 * AR ekranının "Otomatik" modu: normalde tam ekran 3D harita, manevraya yaklaşınca canlı kamera + AR
 * katmanına yumuşak geçiş (koordinatör kararı). Kamera önizlemesi çağıranın TextureView'ıdır (kamera sahibi
 * AR ekranı; ikinci kez açılmaz); bu katman onun üstüne haritayı/AR'ı çizer. AR demo açıksa sentetik yol.
 */
@Composable
fun ArAutoLayer(
    auto: ArAutoController,
    state: VehicleState,
    controller: NavigationController,
    textureView: () -> TextureView?,
    hasCamera: Boolean,
    cameraError: Boolean,
    /** Kamera/oturum değişince değişen anahtar (açılış zaman aşımı buna göre yeniden başlar). */
    cameraKey: Any?,
    horizon: Float,
    yawFraction: Float,
    laneShiftM: Float,
    vision: VisionResult,
    day: Boolean,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val demoOn = auto.demoOn
    val demo = auto.demoFrame
    LaunchedEffect(demoOn) {
        if (!demoOn) { auto.demoFrame = null; return@LaunchedEffect }
        val scenario = ArDemoScenario(holdDistanceM = auto.demoHoldM)
        val t0 = SystemClock.elapsedRealtime()
        try {
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                auto.demoFrame = scenario.frameAt(now - t0, System.currentTimeMillis(), now)
                delay(100L)
            }
        } finally {
            auto.demoFrame = null
        }
    }

    val speedMps = demo?.speedMps ?: (state.displaySpeedKmh / 3.6)
    val speedNow by rememberUpdatedState(speedMps)
    val tilt = rememberArTilt(enabled = !demoOn, speedMps = { speedNow })
    val camStartedAt = remember(cameraKey, hasCamera) { SystemClock.elapsedRealtime() }
    LaunchedEffect(cameraKey) { auto.darkness.reset() }
    LumaProbe(enabled = !demoOn && hasCamera, view = textureView) { luma, now -> auto.darkness.update(luma, now) }

    val hasCam by rememberUpdatedState(hasCamera)
    val camErr by rememberUpdatedState(cameraError)
    val startedAt by rememberUpdatedState(camStartedAt)
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(auto, controller) {
        while (isActive) {
            val now = SystemClock.elapsedRealtime()
            val f = auto.demoFrame
            val input = if (f != null) {
                ArInput(now, f.maneuverKey, f.instruction.distanceMeters.toDouble(), f.speedMps, CameraFeed.LIVE)
            } else {
                val ins = controller.liveInstruction
                val feed = CameraFeedResolver.resolve(hasCam, camErr, startedAt, auto.frames.lastFrameMs, now, auto.darkness.dark)
                ArInput(now, maneuverKeyOf(controller), ins?.distanceMeters?.toDouble(), latestState.displaySpeedKmh / 3.6, feed)
            }
            auto.step(input)
            delay(200L)
        }
    }

    val source = remember(demoOn) { ArSceneSource() }
    val gps = demo?.gps ?: state.gps
    LaunchedEffect(source, gps) { source.onGps(gps) }

    val horizonNow by rememberUpdatedState(horizon)
    val yawNow by rememberUpdatedState(if (demoOn) 0f else yawFraction)
    val laneShiftNow by rememberUpdatedState(if (demoOn) 0f else laneShiftM)
    val frame: (Float, Float) -> ArRenderFrame = { w, h ->
        val f = auto.demoFrame
        val now = SystemClock.elapsedRealtime()
        val scene = if (f != null) {
            source.scene(now, f.gps, f.instruction, f.lanes, f.route, f.nearestIndex, f.stepLat, f.stepLon, f.previousStep)
        } else {
            val steps = controller.route?.steps
            val step = steps?.getOrNull(controller.stepIndex)
            source.scene(
                now, latestState.gps, controller.liveInstruction, controller.liveLanes, controller.route?.coordinates,
                controller.nearestIndex, step?.latitude, step?.longitude, steps?.getOrNull(controller.stepIndex - 1),
            )
        }
        val cam0 = ArCamera()
        val shift = TiltSmoother.horizonShiftFraction(tilt.pitchDeg.toDouble(), w, h, cam0.horizontalFovDeg).coerceIn(-0.06, 0.06)
        ArRenderFrame(
            scene = scene,
            camera = cam0.copy(
                horizonFraction = (horizonNow + shift).coerceIn(0.15, 0.8),
                lateralOffsetM = -laneShiftNow.toDouble(),
            ),
            rollDeg = tilt.rollDeg,
            yawFraction = yawNow,
        )
    }

    val showAr = auto.decision.view == ArView.AR
    val arAlpha by animateFloatAsState(if (showAr) 1f else 0f, tween(600), label = "arAlpha")
    val roadFlow = rememberInfiniteTransition(label = "demoRoad")
    val roadPhase by roadFlow.animateFloat(0f, 1f, infiniteRepeatable(tween(860, easing = LinearEasing)), label = "demoRoadPhase")

    Box(modifier) {
        // Harita (3D). AR'da saydamlaşır; alttaki kamera görünür.
        Map3DPanel(
            gps, demo?.route ?: controller.route?.coordinates, day,
            Modifier.fillMaxSize().graphicsLayer { alpha = 1f - arAlpha },
        )
        if (demoOn && arAlpha > 0.001f) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = arAlpha }) {
                drawSimulatedRoad(ArCamera(horizonFraction = horizonNow.toDouble()), if ((auto.demoFrame?.speedMps ?: 0.0) > 0.3) roadPhase else 0f)
            }
        }
        if (arAlpha > 0.001f) {
            ArRenderer(
                frame = frame,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = arAlpha },
                vision = if (demoOn) null else vision,
            )
        }

        // Üstte küçük hap: "45 m • Sağa dönün" (yalnız AR'da; haritada büyük kart çağırandadır)
        val ins = demo?.instruction ?: controller.liveInstruction
        AnimatedVisibility(
            visible = showAr && ins != null,
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
            enter = fadeIn(tween(400)), exit = fadeOut(tween(300)),
        ) {
            ArPill(ins)
        }

        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = if (wide) 16.dp else 132.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (demoOn) InfoChip("AR DEMO · simülasyon", CarTokens.AccentWarning)
            auto.decision.fallback?.let { InfoChip(fallbackText(it), DiLinkColors.Orange) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ArOverflowMenu(demoOn = demoOn, onDemo = auto::setDemo)
                ArToggleButton(active = auto.decision.wantsAr, manual = auto.decision.manual != ArManual.NONE, onClick = auto::toggleManual)
            }
        }
    }
}

@Composable
private fun ArPill(ins: HudInstruction?) {
    Row(
        Modifier.widthIn(max = 520.dp).liquidGlass(22.dp).padding(start = 12.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (ins != null) {
            ManeuverArrow(ins.maneuver, Modifier.size(28.dp), color = CarTokens.AccentPrimary)
            Text(ArText.pill(ins), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        }
    }
}

@Composable
private fun InfoChip(text: String, color: Color) {
    Text(
        text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1,
        modifier = Modifier.liquidGlass(14.dp).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** AR düğmesi (64dp): basılınca görünenin tersi; altında "Otomatik"/"Elle" (14sp). */
@Composable
private fun ArToggleButton(active: Boolean, manual: Boolean, onClick: () -> Unit, size: androidx.compose.ui.unit.Dp = 64.dp) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(if (active) CarTokens.AccentPrimary else Color(0xE61C2433))
                .clickable(onClickLabel = if (active) "Haritaya geç" else "AR'a geç", onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text("AR", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Text(
            if (manual) "Elle" else "Otomatik", fontSize = 14.sp, color = if (manual) CarTokens.AccentWarning else Color.White,
            modifier = Modifier.liquidGlass(10.dp).padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/** Taşma menüsü (56dp): AR demo (simülasyon) aç/kapat. */
@Composable
private fun ArOverflowMenu(demoOn: Boolean, onDemo: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(Color(0xE61C2433)).clickable { open = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.MoreHoriz, contentDescription = "AR seçenekleri", tint = Color.White) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(if (demoOn) "AR demo: kapat" else "AR demo (simülasyon) aç", fontSize = 16.sp) },
                onClick = { open = false; onDemo(!demoOn) },
                modifier = Modifier.heightIn(min = 56.dp),
            )
        }
    }
}

/**
 * Kokpit ana ekranının sağdaki harita alanı: normalde [map]; manevraya yaklaşınca küçük canlı AR kamera
 * görünümüne yumuşak geçiş. Tek kamera sahibi kuralı: paylaşılan [DashcamLoopController] yalnız BOŞTAYSA
 * (AR ekranı/Nöbetçi tutmuyorsa) önizleme olarak açılır, yalnız kendi oturumu kapatılır; [yieldCamera]
 * (ör. kör nokta kamerası uyarısı) gelince hemen bırakılır. Uygulama arka plandayken kamera açılmaz.
 */
@Composable
fun ArCockpitMapSlot(
    state: VehicleState,
    controller: NavigationController,
    dashcam: DashcamLoopController,
    cameras: CameraRepository,
    yieldCamera: Boolean,
    modifier: Modifier = Modifier,
    map: @Composable (Modifier) -> Unit,
) {
    val ctx = LocalContext.current
    val owner = remember { Any() }
    val coordinator = remember { ArNavigationCoordinator() }
    var decision by remember { mutableStateOf(ArDecision.INITIAL) }
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val started = life.isAtLeast(Lifecycle.State.STARTED)
    val camInfo = remember {
        val list = cameras.cameras()
        val saved = ctx.getSharedPreferences(ArAutoController.PREFS, Context.MODE_PRIVATE).getString(ArAutoController.KEY_CAMERA, null)
        list.firstOrNull { it.id == saved } ?: list.firstOrNull()
    }
    val camId = camInfo?.id
    val rotation = remember(camId) { camInfo?.let { CameraRotationStore(ctx.applicationContext).get(it.id, it.sensorOrientation) } ?: 0 }
    val horizon = remember(camId) {
        val store = HorizonCalibrationStore(ctx.applicationContext)
        camId?.let { id -> if (store.isManual(id)) store.manualHorizon(id) else store.learned(id)?.horizonFraction } ?: 0.42f
    }
    val camState by dashcam.state.collectAsState()
    val frames = remember { ArFrameClock() }
    val darkness = remember { DarknessDetector() }
    var startedAt by remember { mutableStateOf<Long?>(null) }
    var texture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var textureView by remember { mutableStateOf<TextureView?>(null) }

    val wantCamera = started && !yieldCamera && camId != null && decision.keepCameraWarm
    // Ekransız dashcam/nöbetçi oturumu (isBackground) ekrandaki görünüme yol verir; kayıt forceRecord ile burada sürer.
    val dashFree = camState is DashcamState.Idle || camState is DashcamState.Error || camState.isBackground
    LaunchedEffect(wantCamera, texture, dashFree) {
        val t = texture
        if (!wantCamera) {
            dashcam.stopIfOwner(owner)
            startedAt = null
            frames.reset()
            darkness.reset()
            return@LaunchedEffect
        }
        if (t != null && camId != null && dashFree && !dashcam.isOwnedBy(owner)) {
            delay(300L) // geçiş animasyonunda öteki sahip (AR ekranı) kapanışını bitirsin
            val s = dashcam.state.value
            if (s is DashcamState.Idle || s is DashcamState.Error || s.isBackground) {
                frames.reset()
                startedAt = SystemClock.elapsedRealtime()
                dashcam.start(camId, t, record = false, preferHevc = false, by = owner)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { dashcam.stopIfOwner(owner) } }
    LumaProbe(enabled = wantCamera, view = { textureView }) { luma, now -> darkness.update(luma, now) }

    val speedNow by rememberUpdatedState(state.displaySpeedKmh / 3.6)
    val tilt = rememberArTilt(enabled = started && decision.view == ArView.AR, speedMps = { speedNow })
    val latestState by rememberUpdatedState(state)
    val camStateNow by rememberUpdatedState(camState)
    val yieldNow by rememberUpdatedState(yieldCamera)
    val startedAtNow by rememberUpdatedState(startedAt)
    LaunchedEffect(coordinator, controller) {
        while (isActive) {
            val now = SystemClock.elapsedRealtime()
            val cs = camStateNow
            val owned = dashcam.isOwnedBy(owner)
            val busyElsewhere = !owned && (cs is DashcamState.Previewing || cs is DashcamState.Recording)
            val feed = when {
                camId == null || yieldNow || busyElsewhere -> CameraFeed.UNAVAILABLE
                owned && cs is DashcamState.Error -> CameraFeed.UNAVAILABLE
                else -> CameraFeedResolver.resolve(true, false, startedAtNow, frames.lastFrameMs, now, darkness.dark)
            }
            val ins = controller.liveInstruction
            val d = coordinator.update(
                ArInput(now, maneuverKeyOf(controller), ins?.distanceMeters?.toDouble(), latestState.displaySpeedKmh / 3.6, feed),
            )
            if (d != decision) decision = d
            delay(250L)
        }
    }

    val source = remember { ArSceneSource() }
    LaunchedEffect(source, state.gps) { source.onGps(state.gps) }
    val frame: (Float, Float) -> ArRenderFrame = { w, h ->
        val steps = controller.route?.steps
        val step = steps?.getOrNull(controller.stepIndex)
        val scene = source.scene(
            SystemClock.elapsedRealtime(), latestState.gps, controller.liveInstruction, controller.liveLanes,
            controller.route?.coordinates, controller.nearestIndex, step?.latitude, step?.longitude,
            steps?.getOrNull(controller.stepIndex - 1),
        )
        val cam0 = ArCamera(horizonFraction = horizon.toDouble())
        val shift = TiltSmoother.horizonShiftFraction(tilt.pitchDeg.toDouble(), w, h, cam0.horizontalFovDeg).coerceIn(-0.06, 0.06)
        ArRenderFrame(scene, cam0.copy(horizonFraction = (horizon + shift).coerceIn(0.15, 0.8)), tilt.rollDeg, 0f)
    }

    val showAr = decision.view == ArView.AR
    val arAlpha by animateFloatAsState(if (showAr) 1f else 0f, tween(500), label = "cockpitAr")
    // Kayıt sürerken de gerçek kare boyutu kullanılır (yalnız Previewing'e bakmak 4:3 kamerada 16:9 varsayıp basık gösteriyordu).
    val bufferSize = (camState as? DashcamState.Recording)?.size ?: (camState as? DashcamState.Previewing)?.size
    // TextureView dinleyicisi ilk kompozisyonda kurulur: boyut/dönüş güncel değerden okunmalı (bayat yakalama → yanlış oran).
    val bufferNow by rememberUpdatedState(bufferSize)
    val rotationNow by rememberUpdatedState(rotation)
    fun applyTransform() {
        val tv = textureView ?: return
        if (tv.width <= 0 || tv.height <= 0) return
        val b = bufferNow
        tv.setTransform(CameraTransform.matrix(tv.width.toFloat(), tv.height.toFloat(), b?.width ?: 1920, b?.height ?: 1080, rotationNow))
    }
    LaunchedEffect(textureView, bufferSize, rotation) { applyTransform() }

    Box(modifier) {
        map(Modifier.fillMaxSize())
        if (wantCamera) {
            // CarPlay haritası SurfaceView olabilir: kamera ÜSTTE ve saydamlıkla. Isınırken %1 (kareler tüketilsin).
            AndroidView(
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = maxOf(arAlpha, 0.01f) },
                factory = { c ->
                    TextureView(c).apply {
                        textureView = this
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { texture = st; applyTransform() }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = applyTransform()
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                texture = null
                                dashcam.stopIfOwner(owner)
                                return true
                            }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = frames.onFrame()
                        }
                    }
                },
                onRelease = { tv -> if (textureView === tv) textureView = null },
            )
        }
        if (arAlpha > 0.001f) {
            ArRenderer(frame = frame, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = arAlpha }, compact = true)
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            decision.fallback?.let { InfoChip(fallbackText(it), DiLinkColors.Orange) }
            if (controller.route != null || decision.wantsAr) {
                ArToggleButton(
                    active = decision.wantsAr, manual = decision.manual != ArManual.NONE, size = 56.dp,
                    onClick = {
                        coordinator.toggleManual(maneuverKeyOf(controller))
                        decision = coordinator.decision
                    },
                )
            }
        }
    }
}
