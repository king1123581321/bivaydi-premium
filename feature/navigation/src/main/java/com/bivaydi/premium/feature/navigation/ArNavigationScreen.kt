package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.camera.CameraTransform
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.ScreenRotation
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.LocalApplePalette
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import com.bivaydi.premium.core.ui.TabularDigits
import com.bivaydi.premium.core.ui.liquidGlass
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.VehicleState
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.runtime.rememberUpdatedState
import com.bivaydi.premium.feature.navigation.assist.AssistBrain
import com.bivaydi.premium.feature.navigation.assist.AssistState
import com.bivaydi.premium.feature.navigation.assist.AssistWarning
import kotlinx.coroutines.delay
import com.bivaydi.premium.feature.navigation.vision.LaneGeometry
import com.bivaydi.premium.feature.navigation.vision.VisionEngine
import com.bivaydi.premium.feature.navigation.vision.VisionOverlay
import com.bivaydi.premium.feature.navigation.vision.VisionStatusChip
import com.bivaydi.premium.feature.navigation.vision.HorizonCalibrationStore
import com.bivaydi.premium.feature.navigation.vision.HorizonEstimator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private val Ribbon = Color(0xFF64D2FF)
private val RibbonDeep = Color(0xFF0A84FF)

/** Manevra yönü: sol −1, sağ +1, düz 0. Türkiye'de dönel kavşağa sağdan girilir. */
fun Maneuver.sign(): Int = when (this) {
    Maneuver.LEFT, Maneuver.SLIGHT_LEFT, Maneuver.SHARP_LEFT, Maneuver.UTURN -> -1
    Maneuver.RIGHT, Maneuver.SLIGHT_RIGHT, Maneuver.SHARP_RIGHT, Maneuver.ROUNDABOUT -> 1
    Maneuver.STRAIGHT, Maneuver.ARRIVE -> 0
}

private fun Maneuver.bendScale(): Float = when (this) {
    Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT -> 0.5f
    Maneuver.SHARP_LEFT, Maneuver.SHARP_RIGHT, Maneuver.UTURN -> 1.25f
    else -> 1f
}

fun formatDistance(m: Int): String = if (m >= 1000) "%.1f km".format(m / 1000f) else "${(m + 5) / 10 * 10} m"

/**
 * AR sürüş kamerası navigasyonu: canlı Camera2 görüntüsü (+ isteğe bağlı döngüsel MP4 kaydı)
 * üzerine perspektif rota kurdelesi, manevra kartı, ETA/kalan km/GPS hızı ve etkileşimli mini harita.
 */
@Composable
fun ArNavigationScreen(
    state: VehicleState,
    controller: NavigationController,
    dashcam: DashcamLoopController,
    cameras: CameraRepository,
    voice: VoiceGuide,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier,
    assistLane: Boolean = true,
    assistHeadway: Boolean = true,
    assistCollision: Boolean = false,
    assistLeadDeparted: Boolean = false,
) {
    val c = controller
    val context = LocalContext.current
    val camList = remember { cameras.cameras() }
    var camIndex by rememberSaveable {
        // Kokpit'teki küçük AR görünümü de aynı kamerayı kullanır (ar_camera_id).
        val saved = context.getSharedPreferences(ArAutoController.PREFS, android.content.Context.MODE_PRIVATE)
            .getString(ArAutoController.KEY_CAMERA, null)
        mutableStateOf(camList.indexOfFirst { it.id == saved }.coerceAtLeast(0))
    }
    var recording by rememberSaveable { mutableStateOf(true) }
    var voiceOn by rememberSaveable { mutableStateOf(voice.enabled) }
    // Elle ufuk değeri (▲▼); otomatik moddayken etkin ufuk YZ'den gelir (aşağıda `horizon`).
    var horizonManual by rememberSaveable { mutableStateOf(0.42f) }
    var texture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var gotFrames by remember { mutableStateOf(false) }
    val camState by dashcam.state.collectAsState()
    // "Otomatik" mod (harita ↔ AR, MINI/MBUX tarzı) + AR demo: ArAutoView.kt
    val arAuto = rememberArAutoController()
    // Cihaz üstü görüntü YZ (araç algılama + şerit); yalnız görsel ipucu, araca komut yok.
    val vision = remember { VisionEngine(context.applicationContext) }
    val visionModel by vision.modelState.collectAsState()
    val visionResult by vision.result.collectAsState()
    val visionStatus by vision.status.collectAsState()

    // Sürüş asistanı UYARILARI (tahmine dayalı): yalnız kısa ton / TTS / görsel; araca hiçbir komut yok.
    val assist = remember { AssistBrain(laneEdgeFraction = 0.22f) }
    var assistState by remember { mutableStateOf(AssistState()) }
    var laneGlow by remember { mutableStateOf<AssistWarning?>(null) }
    var laneGlowAt by remember { mutableStateOf(0L) }
    var headwayAlert by remember { mutableStateOf(false) }
    val speedNow by rememberUpdatedState(state.displaySpeedKmh)
    val signalNow by rememberUpdatedState(state.snapshot.turnSignal)
    val laneOn by rememberUpdatedState(assistLane)
    val headwayOn by rememberUpdatedState(assistHeadway)
    val collisionOn by rememberUpdatedState(assistCollision)
    val departOn by rememberUpdatedState(assistLeadDeparted)
    var collisionAlertAt by remember { mutableStateOf(0L) }
    var collisionAlert by remember { mutableStateOf(false) }
    var departNoticeAt by remember { mutableStateOf(0L) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) }.getOrNull() }
    DisposableEffect(tone) { onDispose { runCatching { tone?.release() } } }
    LaunchedEffect(vision) {
        vision.result.collect { r ->
            val now = SystemClock.elapsedRealtime()
            val s = assist.update(
                now, speedNow, signalNow, r, laneEnabled = laneOn, headwayEnabled = headwayOn,
                collisionEnabled = collisionOn, departEnabled = departOn,
            )
            assistState = s
            // Ekran HUD'u / Kokpit için yalnız okunur tahmin: takip aralığı, şerit konumu, ≈ mesafe/TTC, çarpışma uyarısı.
            com.bivaydi.premium.core.vehicle.hud.AssistLive.publish(
                com.bivaydi.premium.core.vehicle.hud.AssistReading(
                    s.gapSeconds, s.laneOffsetFraction, now, s.leadDistanceM, s.ttcSeconds,
                    collisionAlert = collisionOn && (s.collisionRisk || collisionAlert),
                ),
            )
            when (s.warning) {
                AssistWarning.LANE_LEFT, AssistWarning.LANE_RIGHT -> {
                    runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 200) }
                    laneGlow = s.warning
                    laneGlowAt = now
                }
                AssistWarning.HEADWAY -> {
                    runCatching { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 200) }
                    voice.speak("Mesafeyi açın")
                    headwayAlert = true
                }
                // ≈ çarpışma zamanı kısa (deneysel, tahmini): yalnız ton + kısa TTS + kırmızı üst şerit.
                AssistWarning.COLLISION -> {
                    runCatching { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 400) }
                    voice.speak("Dikkat, öndeki araç")
                    collisionAlert = true
                    collisionAlertAt = now
                }
                AssistWarning.LEAD_DEPARTED -> {
                    runCatching { tone?.startTone(ToneGenerator.TONE_PROP_ACK, 150) }
                    voice.speak("Öndeki araç kalktı")
                    departNoticeAt = now
                }
                null -> Unit
            }
        }
    }
    DisposableEffect(vision) { onDispose { com.bivaydi.premium.core.vehicle.hud.AssistLive.publish(null) } }
    LaunchedEffect(laneGlow, laneGlowAt) { if (laneGlow != null) { delay(1_500); laneGlow = null } }
    // Çarpışma vurgusu: en az 2,5 sn; koşul sürdükçe (en fazla 8 sn) korunur.
    LaunchedEffect(collisionAlertAt) {
        if (collisionAlert) {
            delay(2_500)
            var held = 0L
            while (assistState.collisionRisk && held < 5_500L) { delay(200); held += 200 }
            collisionAlert = false
        }
    }
    LaunchedEffect(departNoticeAt) { if (departNoticeAt != 0L) { delay(3_000); departNoticeAt = 0L } }
    LaunchedEffect(headwayAlert) {
        if (headwayAlert) {
            delay(3_000)
            // Aralık hâlâ < 1 sn ise vurguyu koru; açılınca söndür.
            while ((assistState.gapSeconds ?: 99f) < 1f) delay(250)
            headwayAlert = false
        }
    }

    val camInfo = camList.getOrNull(camIndex % maxOf(1, camList.size))
    val camId = camInfo?.id
    val rotStore = remember { CameraRotationStore(context.applicationContext) }
    var rotation by remember(camId) { mutableIntStateOf(camInfo?.let { rotStore.get(it.id, it.sensorOrientation) } ?: 0) }

    // Otomatik ufuk/sapma kalibrasyonu: düz yolda şerit çizgilerinin kaybolma noktasından öğrenilir,
    // kamera başına saklanır. ▲▼ o kamera için elle moda geçirir.
    val horizonStore = remember { HorizonCalibrationStore(context.applicationContext) }
    val horizonAi = remember(camId) {
        HorizonEstimator().also { est -> camId?.let { horizonStore.learned(it) }?.let { est.seed(it.horizonFraction, it.yawOffsetFraction) } }
    }
    var horizonAuto by remember(camId) { mutableStateOf(camId?.let { !horizonStore.isManual(it) } ?: true) }
    var aiHorizon by remember(camId) { mutableStateOf(horizonAi.horizonFraction) }
    var aiYaw by remember(camId) { mutableStateOf(horizonAi.yawOffsetFraction) }
    LaunchedEffect(camId) { camId?.let { horizonStore.manualHorizon(it) }?.let { horizonManual = it } }
    LaunchedEffect(horizonAi) {
        vision.result.collect { r ->
            if (!r.running || !horizonAi.offer(r, speedNow)) return@collect
            aiHorizon = horizonAi.horizonFraction
            aiYaw = horizonAi.yawOffsetFraction
            val h = aiHorizon
            if (camId != null && h != null && horizonAi.acceptedCount % 20 == 0) {
                horizonStore.saveLearned(camId, h, aiYaw ?: 0f)
            }
        }
    }
    val horizonTarget = if (horizonAuto) (aiHorizon ?: horizonManual) else horizonManual
    val horizon by animateFloatAsState(horizonTarget, tween(if (horizonAuto) 900 else 150), label = "horizon")
    val yawOffset by animateFloatAsState(if (horizonAuto) (aiYaw ?: 0f) else 0f, tween(900), label = "yaw")
    LaunchedEffect(horizon) { vision.horizonFraction = horizon }
    var textureView by remember { mutableStateOf<TextureView?>(null) }
    val bufferSize = (camState as? DashcamState.Recording)?.size ?: (camState as? DashcamState.Previewing)?.size
    fun applyTransform() {
        val tv = textureView ?: return
        val bw = bufferSize?.width ?: 1920
        val bh = bufferSize?.height ?: 1080
        tv.setTransform(CameraTransform.matrix(tv.width.toFloat(), tv.height.toFloat(), bw, bh, rotation))
    }
    LaunchedEffect(textureView, rotation, bufferSize) { applyTransform() }
    // Kamera sahipliği (DashcamLoopController): bu ekran kamerayı kendi jetonuyla açar ve yalnız kendi oturumunu kapatır.
    // Bölünmüş ekranda kamera öbür bölmeye geçerken (ya da başka sahip devraldığında) geç gelen kapanış onu düşürmez.
    val camOwner = remember { Any() }
    LaunchedEffect(texture, camId, recording) {
        val t = texture
        dashcam.orientationOverride = rotation
        if (t != null && camId != null) dashcam.start(camId, t, recording, preferHevc = false, by = camOwner)
    }
    DisposableEffect(Unit) { onDispose { dashcam.stopIfOwner(camOwner) } }
    LaunchedEffect(voiceOn) { voice.enabled = voiceOn }
    // Ekran modu (kalıcı): 0 Kamera, 1 3D Harita, 2 Hibrit. 3D'de kamera/kayıt sürer, yalnız çizilmez.
    val arPrefs = remember { context.getSharedPreferences("bivaydi_ar", android.content.Context.MODE_PRIVATE) }
    // 3 = Otomatik (varsayılan): harita, manevraya yaklaşınca kamera + AR. AR demo da Otomatik'te çalışır.
    var arMode by remember { mutableIntStateOf(arPrefs.getInt("ar_mode", 3).coerceIn(0, 3)) }
    val autoMode = arMode == 3 || arAuto.demoOn
    val demoFrame = arAuto.demoFrame
    val mapDay = !LocalApplePalette.current.dark

    val ins = demoFrame?.instruction ?: c.liveInstruction
    val g = state.gps
    val maneuverSign = ins?.maneuver?.sign() ?: 0
    val targetBend = ins?.let {
        (ArProjector.bendFor(maneuverSign, it.distanceMeters.toDouble()) * it.maneuver.bendScale()).toFloat()
    } ?: 0f
    val bend by animateFloatAsState(targetBend, tween(700), label = "bend")
    val turnAt by animateFloatAsState(
        (ins?.distanceMeters?.toFloat() ?: 400f).coerceIn(8f, 140f), tween(700), label = "turnAt",
    )
    val flow = rememberInfiniteTransition(label = "flow")
    val phase by flow.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "phase")

    BoxWithConstraints(modifier.clip(RoundedCornerShape(28.dp)).background(Color.Black)) {
        val wide = maxWidth > maxHeight

        // 1) Canlı kamera
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).apply {
                    textureView = this
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { texture = st; applyTransform() }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = applyTransform()
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            texture = null
                            dashcam.stopIfOwner(camOwner)
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                            if (!gotFrames) gotFrames = true
                            arAuto.frames.onFrame()
                        }
                    }
                }
            },
        )
        // Kamera yoksa / Camera2'ye kapalıysa / kare gelmiyorsa: 3D perspektif yol simülasyonu.
        val simulated = camId == null || camState is DashcamState.Error || !gotFrames
        // YZ döngüsü yalnız gerçek kamera karesi varken ve bu ekran görünürken; çıkınca yorumlayıcı kapanır.
        LaunchedEffect(vision, simulated, arMode == 1) {
            vision.prepare()
            // 3D Harita modunda kamera görünmez: YZ döngüsü çalışmaz (kamera/kayıt sürer).
            if (!simulated && arMode != 1) vision.runWhileVisible { textureView }
        }
        // Şerit güveni yeterliyse kurdeleyi algılanan şerit ortasına yanal kaydır; değilse eski davranış (0 m).
        val laneYNorm = horizon + (1f - horizon) * 0.75f
        val laneShiftTarget = if (!simulated && visionResult.laneConfidence >= 0.5f) {
            visionResult.laneCenterOffsetAt(laneYNorm)?.let { dx ->
                // Kamera sapması (yaw) kurdeleye ayrıca piksel kaydırma olarak uygulanıyor: burada çıkar, iki kez sayılmasın.
                LaneGeometry.lateralMeters(dx - yawOffset, laneYNorm, horizon, maxWidth.value, maxHeight.value, ArCamera().heightM)
            }?.toFloat()?.coerceIn(-1.8f, 1.8f) ?: 0f
        } else 0f
        val laneShiftM by animateFloatAsState(laneShiftTarget, tween(400), label = "laneShift")
        val roadPhase by flow.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "road")
        if (simulated) {
            Canvas(Modifier.fillMaxSize()) {
                drawSimulatedRoad(ArCamera(horizonFraction = horizon.toDouble()), if (state.displaySpeedKmh > 1f) roadPhase else 0f)
            }
        }

        // 1a) 3D Harita modu: kameranın yerine tam ekran MapLibre 3D harita (kamera arkada çalışmaya devam eder)
        if (arMode == 1 && !autoMode) Map3DPanel(g, c.route?.coordinates, mapDay, Modifier.fillMaxSize())

        // 1a') Otomatik: 3D harita ↔ canlı kamera + AR katmanı (ArAutoView.kt), demo, AR düğmesi
        if (autoMode) ArAutoLayer(
            auto = arAuto, state = state, controller = c, textureView = { textureView },
            hasCamera = camId != null, cameraError = camState is DashcamState.Error, cameraKey = camId to recording,
            horizon = horizon, yawFraction = if (simulated) 0f else yawOffset, laneShiftM = laneShiftM,
            vision = visionResult, day = mapDay, wide = wide, modifier = Modifier.fillMaxSize(),
        )

        // 1b) Görüntü YZ katmanı (kameranın üstünde, manevra kartının altında)
        if (!simulated && arMode != 1 && !autoMode) VisionOverlay(visionResult, Modifier.fillMaxSize(), leadAlert = headwayAlert)
        if (arMode != 1) VisionStatusChip(
            visionModel, visionResult, cameraLive = !simulated, status = visionStatus,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 104.dp),
        )

        // 2) AR katmanı (yalnız kamera görünürken)
        if (arMode != 1 && !autoMode) Canvas(Modifier.fillMaxSize()) {
            val cam = ArCamera(horizonFraction = horizon.toDouble(), lateralOffsetM = -laneShiftM.toDouble())
            val r = c.route
            val real = if (r != null && g != null && g.speedKmh > 4f && g.accuracyM in 0f..35f) {
                ArProjector.pathAhead(r.coordinates, c.nearestIndex, g.latitude, g.longitude, g.bearing.toDouble())
            } else emptyList()
            val path = if (real.size >= 3) real else ArProjector.syntheticPath(bend.toDouble(), turnAt.toDouble())
            // Öğrenilen kamera sapması: sonsuzdaki noktalar için sabit yatay piksel kayması.
            val yawPx = if (simulated) 0f else yawOffset * size.width
            drawContext.transform.translate(yawPx, 0f)
            drawRibbon(path, cam, phase)
            drawContext.transform.translate(-yawPx, 0f)
            // ufuk çizgisi ipucu
            val hy = size.height * horizon
            drawLine(
                Brush.horizontalGradient(listOf(Color.Transparent, Ribbon.copy(alpha = 0.18f), Color.Transparent)),
                Offset(0f, hy), Offset(size.width, hy), strokeWidth = 1.dp.toPx(),
            )
        }

        // 2b) Şerit uyarısı: ilgili kenarda 1,5 sn turuncu parlama
        laneGlow?.let { side ->
            Canvas(Modifier.fillMaxSize()) {
                val bw = 36.dp.toPx()
                val left = side == AssistWarning.LANE_LEFT
                val x0 = if (left) 0f else size.width - bw
                val glow = DiLinkColors.Orange.copy(alpha = 0.85f)
                drawRect(
                    Brush.horizontalGradient(
                        if (left) listOf(glow, Color.Transparent) else listOf(Color.Transparent, glow),
                        startX = x0, endX = x0 + bw,
                    ),
                    topLeft = Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(bw, size.height),
                )
            }
        }

        // 3) Üst: dev manevra kartı
        Row(
            Modifier.align(Alignment.TopStart).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (!autoMode || arAuto.view == ArView.MAP) ManeuverCard(
                ins, hasRoute = c.route != null || demoFrame != null, status = c.status, gpsReady = g != null || demoFrame != null,
                onOpenMap = onOpenMap, lanes = demoFrame?.lanes ?: c.liveLanes,
            )
        }

        // Sağ üst: hız sınırı + şarj önerisi
        Column(
            Modifier.align(Alignment.TopEnd).padding(16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Görünüm: Kamera · 3D · Hibrit (kalıcı)
            CupertinoSegmented(
                options = listOf("Kamera", "3D", "Hibrit", if (wide) "Otomatik" else "Oto"),
                selected = arMode,
                onSelect = { m -> arMode = m; arPrefs.edit().putInt("ar_mode", m).apply() },
                modifier = Modifier.liquidGlass(16.dp),
                large = wide, // dikeyde dar: manevra kartıyla çakışmasın
            )
            c.speedLimitKmh?.let { SpeedLimitSign(it, over = state.displaySpeedKmh > it * 1.05f) }
            if (!state.isDemo && c.route != null) {
                ChargePlanner.advise(c.remainingM / 1000.0, state.snapshot.rangeKm?.toDouble())?.let { a ->
                    val (txt, col) = when (a) {
                        ChargePlanner.Advice.OK -> "Menzil yeterli" to DiLinkColors.Green
                        ChargePlanner.Advice.TIGHT -> "Menzil sınırda" to DiLinkColors.Orange
                        ChargePlanner.Advice.CHARGE_NEEDED -> "Şarj gerekli" to DiLinkColors.Red
                    }
                    Text(
                        txt, color = col, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.liquidGlass(14.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            val rec = camState
            val recText = if (simulated && camId != null && rec !is DashcamState.Recording) "Kamera görüntüsü yok · simülasyon" else when (rec) {
                is DashcamState.Recording -> "● KAYIT · seg ${rec.segments}"
                is DashcamState.Error -> rec.message
                is DashcamState.Previewing -> "Önizleme"
                else -> if (camId == null) "Kamera bulunamadı" else "Kamera açılıyor…"
            }
            Text(
                recText, fontSize = 12.sp, maxLines = 2,
                color = if (rec is DashcamState.Recording) DiLinkColors.Red else DiLinkColors.TextSecondary,
                modifier = Modifier.widthIn(max = 260.dp).liquidGlass(12.dp).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }

        // 4) Alt: ETA · kalan km · GPS hızı + kontroller
        Row(
            Modifier.align(Alignment.BottomStart).padding(16.dp).liquidGlass(26.dp).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            val eta = c.etaMs()?.let { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it)) } ?: "--:--"
            Metric(eta, "varış")
            Metric(if (c.route != null) "%.1f".format(c.remainingM / 1000) else "—", "km")
            Metric(if (c.route != null) "${(c.remainingS / 60).toInt()}" else "—", "dk")
            Metric("${state.displaySpeedKmh.toInt()}", "km/s", big = true)
            if (headwayAlert) assistState.gapSeconds?.let { gap ->
                Text(
                    "≈ " + "%.1f".format(Locale("tr", "TR"), gap) + " sn",
                    style = TabularDigits, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.Black,
                    modifier = Modifier.background(DiLinkColors.Orange, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            if (wide) Metric(g?.let { "%.0f".format(it.bearing) + "°" } ?: "—", "yön")
            RoundIcon(if (voiceOn) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, if (voiceOn) DiLinkColors.TextPrimary else DiLinkColors.TextSecondary) {
                voiceOn = !voiceOn
            }
            RoundIcon(Icons.Rounded.FiberManualRecord, if (recording) DiLinkColors.Red else DiLinkColors.TextSecondary) {
                recording = !recording
            }
            if (camList.size > 1) RoundIcon(Icons.Rounded.Cameraswitch, DiLinkColors.TextPrimary) {
                camIndex = (camIndex + 1) % camList.size
                camList.getOrNull(camIndex)?.let { arPrefs.edit().putString(ArAutoController.KEY_CAMERA, it.id).apply() }
            }
            // Kamera yan/ters görünüyorsa: her dokunuş 90° döndürür, kamera başına kaydedilir (kayıt da aynı yönde olur).
            if (camId != null) RoundIcon(Icons.Rounded.ScreenRotation, DiLinkColors.TextPrimary) {
                rotation = CameraRotationStore.normalize(rotation + 90)
                rotStore.set(camId, rotation)
                dashcam.orientationOverride = rotation
            }
            RoundIcon(Icons.Rounded.Map, DiLinkColors.TextPrimary, onClick = onOpenMap)
        }

        // Ufuk kalibrasyonu (kamera montaj yüksekliğine göre) — 3D Harita modunda gizli
        if (arMode != 1 && (!autoMode || arAuto.view == ArView.AR)) Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            val chipText = when {
                !horizonAuto -> "Ufuk: elle · otomatiğe dön"
                aiHorizon != null -> "Ufuk: otomatik"
                else -> "Ufuk: öğreniliyor…"
            }
            Text(
                chipText, fontSize = 11.sp, maxLines = 1,
                color = if (horizonAuto) DiLinkColors.TextSecondary else DiLinkColors.TextPrimary,
                modifier = Modifier.liquidGlass(12.dp)
                    .clickable(enabled = !horizonAuto) {
                        horizonAuto = true
                        camId?.let { horizonStore.setManual(it, false) }
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            // ▲▼: o kamera için elle moda geç (o anki etkin ufuktan başlayarak) ve kaydet.
            fun nudge(delta: Float) {
                horizonManual = ((if (horizonAuto) horizon else horizonManual) + delta).coerceIn(0.2f, 0.7f)
                horizonAuto = false
                camId?.let { horizonStore.setManual(it, true, horizonManual) }
            }
            RoundIcon(null, DiLinkColors.TextPrimary, label = "▲") { nudge(-0.02f) }
            RoundIcon(null, DiLinkColors.TextPrimary, label = "▼") { nudge(0.02f) }
        }

        // 4b) ≈ çarpışma uyarısı (kırmızı üst şerit, tahmini) / "öndeki araç kalktı" bildirimi — yalnız uyarı
        if (collisionAlert) com.bivaydi.premium.core.ui.CollisionAlertBar(Modifier.align(Alignment.TopCenter))
        else if (departNoticeAt != 0L) Text(
            "Öndeki araç kalktı", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp).liquidGlass(14.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        )

        // 5) Sağ alt: Kamera modunda etkileşimli mini harita (dokun: yakınlaştır, basılı tut: tam harita);
        //    Hibrit modda büyük yuvarlak 3D harita; 3D modda harita zaten tam ekran.
        if (arMode == 0 && !autoMode) MiniMap(
            state = state, controller = c, onOpenMap = onOpenMap,
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (wide) 16.dp else 132.dp)
                .size(if (wide) 220.dp else 180.dp),
        )
        if (arMode == 2 && !autoMode) Map3DPanel(
            g, c.route?.coordinates, mapDay,
            Modifier.align(Alignment.BottomEnd)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (wide) 16.dp else 132.dp)
                // ~%38 × %40: sağ ortadaki ufuk ▲▼ düğmeleriyle çakışmasın
                .fillMaxWidth(0.38f).fillMaxHeight(0.40f)
                .clip(RoundedCornerShape(28.dp)),
        )
    }
}

/** Kamerasız mod: gökyüzü/ufuk, perspektif yol yüzeyi, akan şerit çizgileri ve zemin ızgarası. */
internal fun DrawScope.drawSimulatedRoad(cam: ArCamera, phase: Float) {
    val w = size.width
    val h = size.height
    val hy = (h * cam.horizonFraction).toFloat()
    drawRect(Brush.verticalGradient(listOf(Color(0xFF02040A), Color(0xFF0B1A33), Color(0xFF1B3A66)), startY = 0f, endY = hy), size = androidx.compose.ui.geometry.Size(w, hy))
    drawRect(
        Brush.verticalGradient(listOf(Color(0xFF0E1522), Color(0xFF05080E)), startY = hy, endY = h),
        topLeft = Offset(0f, hy), size = androidx.compose.ui.geometry.Size(w, h - hy),
    )
    // ufuk parlaması
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Ribbon.copy(alpha = 0.22f), Color.Transparent), startY = hy - 40f, endY = hy + 40f),
        topLeft = Offset(0f, hy - 40f), size = androidx.compose.ui.geometry.Size(w, 80f),
    )
    fun pt(x: Double, z: Double) = ArProjector.project(LocalPoint(x, z), w, h, cam)
    // yol yüzeyi (±5.4 m)
    val far = 400.0
    val a = pt(-5.4, 2.0); val b = pt(5.4, 2.0); val c = pt(5.4, far); val d = pt(-5.4, far)
    if (a != null && b != null && c != null && d != null) {
        val road = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(d.x, d.y); close() }
        drawPath(road, Brush.verticalGradient(listOf(Color(0xFF1A2232), Color(0xFF0D1119)), startY = hy, endY = h))
    }
    // kenar çizgileri
    for (x in listOf(-5.2, 5.2)) {
        val p0 = pt(x, 2.0); val p1 = pt(x, far)
        if (p0 != null && p1 != null) drawLine(Color.White.copy(alpha = 0.55f), Offset(p0.x, p0.y), Offset(p1.x, p1.y), 3.dp.toPx())
    }
    // kesik şerit çizgileri (akış = hız)
    for (x in listOf(-1.75, 1.75)) {
        var z = 3.0 + (1.0 - phase) * 12.0
        while (z < 160.0) {
            val p0 = pt(x, z); val p1 = pt(x, z + 6.0)
            if (p0 != null && p1 != null) {
                val alpha = (1.0 - z / 160.0).toFloat().coerceIn(0.1f, 0.8f)
                drawLine(Color.White.copy(alpha = alpha), Offset(p0.x, p0.y), Offset(p1.x, p1.y), (2.5f + 6f * alpha).dp.toPx() / 2f)
            }
            z += 12.0
        }
    }
    // zemin ızgarası (derinlik hissi)
    var gz = 4.0 + (1.0 - phase) * 10.0
    while (gz < 120.0) {
        val l = pt(-30.0, gz); val r = pt(30.0, gz)
        if (l != null && r != null) drawLine(Ribbon.copy(alpha = (0.10 * (1 - gz / 120.0)).toFloat()), Offset(l.x, l.y), Offset(r.x, r.y), 1.dp.toPx())
        gz += 10.0
    }
}

private fun DrawScope.drawRibbon(path: List<LocalPoint>, cam: ArCamera, phase: Float) {
    if (path.size < 2) return
    val w = size.width
    val h = size.height
    val halfLane = 1.7
    val left = path.mapNotNull { ArProjector.project(it, w, h, cam, -halfLane) }
    val right = path.mapNotNull { ArProjector.project(it, w, h, cam, halfLane) }
    val center = path.mapNotNull { ArProjector.project(it, w, h, cam) }
    if (left.size < 2 || right.size < 2) return

    val ribbon = Path().apply {
        smoothThrough(left.map { Offset(it.x, it.y) }, move = true)
        val rev = right.asReversed().map { Offset(it.x, it.y) }
        lineTo(rev.first().x, rev.first().y)
        smoothThrough(rev, move = false)
        close()
    }
    val farY = center.minOf { it.y }
    drawPath(
        ribbon,
        Brush.verticalGradient(
            0f to RibbonDeep.copy(alpha = 0.0f),
            0.25f to RibbonDeep.copy(alpha = 0.22f),
            1f to Ribbon.copy(alpha = 0.50f),
            startY = farY, endY = h,
        ),
    )
    val spine = Path().apply { smoothThrough(center.map { Offset(it.x, it.y) }, move = true) }
    // neon dış parlama + iç çekirdek
    drawPath(spine, Ribbon.copy(alpha = 0.18f), style = Stroke(26.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(spine, Ribbon.copy(alpha = 0.35f), style = Stroke(12.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(spine, Color.White.copy(alpha = 0.9f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

    // Akan ok başları (chevron) — dünya koordinatında çizilip izdüşürülür → doğru perspektif.
    val cum = DoubleArray(path.size)
    for (i in 1 until path.size) {
        val dx = path[i].right - path[i - 1].right
        val dz = path[i].forward - path[i - 1].forward
        cum[i] = cum[i - 1] + sqrt(dx * dx + dz * dz)
    }
    val total = cum.last()
    val spacing = 9.0
    var s = 4.0 + phase * spacing
    while (s < total - 2.0) {
        var i = 1
        while (i < path.lastIndex && cum[i] < s) i++
        val a = path[i - 1]
        val b = path[i]
        val seg = (cum[i] - cum[i - 1]).coerceAtLeast(1e-6)
        val t = ((s - cum[i - 1]) / seg).coerceIn(0.0, 1.0)
        val px = a.right + (b.right - a.right) * t
        val pz = a.forward + (b.forward - a.forward) * t
        val ang = atan2(b.right - a.right, b.forward - a.forward)
        val fx = sin(ang); val fz = cos(ang)          // ileri birim vektör
        val rx = cos(ang); val rz = -sin(ang)         // sağ birim vektör
        fun pt(along: Double, side: Double) =
            ArProjector.project(LocalPoint(px + fx * along + rx * side, pz + fz * along + rz * side), w, h, cam)
        val tip = pt(1.1, 0.0); val l = pt(-0.6, -0.9); val m = pt(-0.1, 0.0); val r = pt(-0.6, 0.9)
        if (tip != null && l != null && m != null && r != null) {
            val fade = (1.0 - s / total).toFloat().coerceIn(0.15f, 1f)
            val chev = Path().apply {
                moveTo(tip.x, tip.y); lineTo(r.x, r.y); lineTo(m.x, m.y); lineTo(l.x, l.y); close()
            }
            drawPath(chev, Color.White.copy(alpha = 0.85f * fade))
        }
        s += spacing
    }
}

/** Noktalardan orta noktalar üzerinden ikinci derece Bezier ile yumuşak eğri. */
private fun Path.smoothThrough(pts: List<Offset>, move: Boolean) {
    if (pts.isEmpty()) return
    if (move) moveTo(pts[0].x, pts[0].y) else lineTo(pts[0].x, pts[0].y)
    if (pts.size == 2) { lineTo(pts[1].x, pts[1].y); return }
    for (i in 1 until pts.lastIndex) {
        val mid = Offset((pts[i].x + pts[i + 1].x) / 2f, (pts[i].y + pts[i + 1].y) / 2f)
        quadraticBezierTo(pts[i].x, pts[i].y, mid.x, mid.y)
    }
    lineTo(pts.last().x, pts.last().y)
}

@Composable
private fun ManeuverCard(
    ins: HudInstruction?, hasRoute: Boolean, status: String?, gpsReady: Boolean, onOpenMap: () -> Unit,
    lanes: List<Lane> = emptyList(),
) {
    Row(
        Modifier.widthIn(max = 520.dp).liquidGlass(28.dp).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (ins != null) {
            Box(
                Modifier.size(84.dp).clip(RoundedCornerShape(24.dp))
                    .background(Brush.verticalGradient(listOf(DiLinkColors.Blue, DiLinkColors.Indigo))),
                contentAlignment = Alignment.Center,
            ) { ManeuverArrow(ins.maneuver, Modifier.size(60.dp)) }
            Column {
                Text(formatDistance(ins.distanceMeters), style = TabularDigits, fontSize = 40.sp, color = DiLinkColors.TextPrimary)
                Text(
                    buildString {
                        append(ins.street.ifBlank { "İsimsiz yol" })
                        ins.roundaboutExit?.let { append(" · $it. çıkış") }
                    },
                    fontSize = 18.sp, maxLines = 1, color = DiLinkColors.TextSecondary,
                )
                if (lanes.isNotEmpty()) {
                    LaneRow(lanes, Modifier.padding(top = 6.dp), color = DiLinkColors.TextPrimary)
                }
            }
        } else {
            Column(Modifier.clickable(onClick = onOpenMap)) {
                Text(
                    if (!gpsReady) "GPS bekleniyor…" else if (hasRoute) "Rota hazırlanıyor" else "Rota yok",
                    fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary,
                )
                Text(status ?: "Hedef seçmek için haritaya dokunun", fontSize = 15.sp, color = DiLinkColors.TextSecondary)
            }
        }
    }
}

/** Vektörel manevra oku (glyph değil): gövde + ok başı, manevra açısına göre bükülür. */
@Composable
fun ManeuverArrow(m: Maneuver, modifier: Modifier = Modifier, color: Color = Color.White) {
    Canvas(modifier) {
        val sw = size.minDimension * 0.13f
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cx = size.width / 2f
        val bottom = size.height * 0.92f
        if (m == Maneuver.ARRIVE) {
            drawCircle(color, size.minDimension * 0.30f, center, style = stroke)
            drawCircle(color, size.minDimension * 0.10f, center)
            return@Canvas
        }
        if (m == Maneuver.UTURN) {
            val p = Path().apply {
                moveTo(cx + size.width * 0.18f, bottom)
                lineTo(cx + size.width * 0.18f, size.height * 0.38f)
                cubicTo(cx + size.width * 0.18f, size.height * 0.05f, cx - size.width * 0.22f, size.height * 0.05f, cx - size.width * 0.22f, size.height * 0.38f)
                lineTo(cx - size.width * 0.22f, size.height * 0.62f)
            }
            drawPath(p, color, style = stroke)
            arrowHead(Offset(cx - size.width * 0.22f, size.height * 0.70f), Math.PI.toFloat(), sw, color)
            return@Canvas
        }
        val deg = when (m) {
            Maneuver.STRAIGHT -> 0f
            Maneuver.SLIGHT_LEFT -> -45f
            Maneuver.SLIGHT_RIGHT -> 45f
            Maneuver.LEFT -> -90f
            Maneuver.RIGHT -> 90f
            Maneuver.SHARP_LEFT -> -135f
            Maneuver.SHARP_RIGHT -> 135f
            Maneuver.ROUNDABOUT -> 90f
            else -> 0f
        }
        val bendY = size.height * 0.45f
        if (m == Maneuver.ROUNDABOUT) {
            drawCircle(color.copy(alpha = 0.55f), size.minDimension * 0.17f, Offset(cx, bendY), style = Stroke(sw * 0.6f))
        }
        val rad = Math.toRadians(deg.toDouble())
        val len = size.minDimension * 0.34f
        val end = Offset(cx + (sin(rad) * len).toFloat(), bendY - (cos(rad) * len).toFloat())
        val p = Path().apply {
            moveTo(cx, bottom)
            lineTo(cx, bendY + sw * 0.2f)
            quadraticBezierTo(cx, bendY - sw * 0.6f, end.x - (sin(rad) * len * 0.35f).toFloat(), end.y + (cos(rad) * len * 0.35f).toFloat())
            lineTo(end.x, end.y)
        }
        drawPath(p, color, style = stroke)
        arrowHead(end, rad.toFloat(), sw, color)
    }
}

/** [angle]: 0 = yukarı, saat yönünde radyan. */
private fun DrawScope.arrowHead(tip: Offset, angle: Float, sw: Float, color: Color) {
    rotate(Math.toDegrees(angle.toDouble()).toFloat(), pivot = tip) {
        val head = Path().apply {
            moveTo(tip.x, tip.y - sw * 1.6f)
            lineTo(tip.x + sw * 1.7f, tip.y + sw * 0.6f)
            lineTo(tip.x - sw * 1.7f, tip.y + sw * 0.6f)
            close()
        }
        drawPath(head, color)
    }
}

@Composable
private fun SpeedLimitSign(limit: Int, over: Boolean) {
    Box(
        Modifier.size(78.dp).clip(CircleShape).background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0xFFE5242B), size.minDimension / 2f - 5.dp.toPx(), style = Stroke(9.dp.toPx()))
            if (over) drawCircle(Color(0xFFE5242B).copy(alpha = 0.18f), size.minDimension / 2f - 10.dp.toPx())
        }
        Text("$limit", style = TabularDigits, fontSize = 28.sp, color = Color.Black)
    }
}

@Composable
private fun Metric(value: String, unit: String, big: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = TabularDigits, fontSize = if (big) 34.sp else 24.sp, color = DiLinkColors.TextPrimary)
        Text(unit, fontSize = 12.sp, color = DiLinkColors.TextSecondary)
    }
}

@Composable
private fun RoundIcon(icon: ImageVector?, tint: Color, label: String? = null, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).liquidGlass(16.dp, Color(0xFF1C2433), 0.9f).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, contentDescription = label, tint = tint)
        else Text(label.orEmpty(), color = tint, fontSize = 16.sp)
    }
}

/** Yön-yukarı mini harita. Dokun: 150 m → 400 m → 1 km ölçek; basılı tut: tam harita. */
@Composable
private fun MiniMap(state: VehicleState, controller: NavigationController, onOpenMap: () -> Unit, modifier: Modifier) {
    val scales = listOf(150.0, 400.0, 1000.0)
    var zoom by rememberSaveable { mutableStateOf(1) }
    val g = state.gps
    Box(
        modifier.liquidGlass(28.dp, Color(0xFF0B111C), 0.88f)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { zoom = (zoom + 1) % scales.size },
                    onLongPress = { onOpenMap() },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val radiusM = scales[zoom]
            val car = Offset(size.width / 2f, size.height * 0.66f)
            val pxPerM = (size.minDimension * 0.55f) / radiusM.toFloat()
            // ızgara halkaları
            for (k in 1..2) drawCircle(Color.White.copy(alpha = 0.06f), pxPerM * radiusM.toFloat() * k / 2f, car, style = Stroke(1.dp.toPx()))
            val r = controller.route
            if (g != null && r != null && r.coordinates.size > 1) {
                val heading = g.bearing.toDouble()
                val from = (controller.nearestIndex - 30).coerceAtLeast(0)
                val pts = mutableListOf<Offset>()
                var i = from
                while (i < r.coordinates.size) {
                    val (la, lo) = r.coordinates[i]
                    val p = ArProjector.toLocal(g.latitude, g.longitude, heading, la, lo)
                    if (kotlin.math.abs(p.right) < radiusM * 2.2 && kotlin.math.abs(p.forward) < radiusM * 2.2) {
                        pts += Offset(car.x + (p.right * pxPerM).toFloat(), car.y - (p.forward * pxPerM).toFloat())
                    } else if (pts.isNotEmpty() && p.forward > radiusM * 2.2) break
                    i++
                }
                if (pts.size >= 2) {
                    val line = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                    drawPath(line, RibbonDeep.copy(alpha = 0.45f), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(line, Ribbon, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                r.steps.getOrNull(controller.stepIndex)?.let { st ->
                    val p = ArProjector.toLocal(g.latitude, g.longitude, heading, st.latitude, st.longitude)
                    drawCircle(Color.White, 5.dp.toPx(), Offset(car.x + (p.right * pxPerM).toFloat(), car.y - (p.forward * pxPerM).toFloat()))
                }
            }
            // araç işareti
            drawCircle(RibbonDeep.copy(alpha = 0.25f), 16.dp.toPx(), car)
            val tri = Path().apply {
                moveTo(car.x, car.y - 11.dp.toPx())
                lineTo(car.x + 8.dp.toPx(), car.y + 8.dp.toPx())
                lineTo(car.x, car.y + 4.dp.toPx())
                lineTo(car.x - 8.dp.toPx(), car.y + 8.dp.toPx())
                close()
            }
            drawPath(tri, Color.White)
        }
        Text(
            if (scales[zoom] >= 1000) "1 km" else "${scales[zoom].toInt()} m",
            fontSize = 11.sp, color = DiLinkColors.TextSecondary,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
        )
        if (g == null) Text("GPS yok", fontSize = 12.sp, color = DiLinkColors.TextSecondary, modifier = Modifier.align(Alignment.Center))
    }
}
