package com.bivaydi.premium.feature.launcher

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.TextureView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.camera.BlindSpotDisplay
import com.bivaydi.premium.core.vehicle.camera.BlindSpotHold
import com.bivaydi.premium.core.vehicle.camera.BlindSpotPreviewController
import com.bivaydi.premium.core.vehicle.camera.BlindSpotSide
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.CameraTransform
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.camera.PreviewState
import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.delay

/**
 * Kör nokta kamerası penceresi: aracın KENDİ kör nokta radarı (OverDrive `blindSpot`, salt okunur)
 * bir tarafta taşıt bildirince o tarafa seçilen kameranın canlı görüntüsü köşede yuvarlak pencerede açılır;
 * uyarı bitince 2 sn sonra kapanır. Ayar açıksa GERÇEK sinyal okuması da (CarPropertyManager) o tarafın kamerasını
 * açar (yeşil kenar; radar uyarısı turuncu ve önceliklidir). Güvenlik önizlemesidir (kayıt yok, eğlence videosu değil);
 * araca hiçbir komut gönderilmez. Kamera eşlemesi doğrulanmadığı için kimlik seçilmeden açılmaz.
 */
@Composable
fun BlindSpotCameraOverlay(
    state: VehicleState,
    settings: AppSettings,
    cameras: CameraRepository,
    /** Verilirse: AR/dashcam/Nöbetçi bir kamerayı tutarken açmayı denemeyiz (onların kaydını düşürmemek için). */
    dashcam: DashcamLoopController? = null,
) {
    // Sinyal kamerası açıksa bu köşe penceresinin yerini o alır (radar uyarısını da o gösterir; aynı kamera
    // iki pencerede ayrı ayrı açılmaz). Bkz. SignalCameraWindow.kt.
    val signalCamCtx = LocalContext.current
    val signalCamOn by remember { com.bivaydi.premium.core.vehicle.settings.SignalCameraSettings.get(signalCamCtx.applicationContext) }
        .enabled.collectAsState()
    if (signalCamOn) {
        SignalCameraCenterOverlay(state, settings, dashcam)
        return
    }
    val dashState = dashcam?.state?.collectAsState()?.value
    val dashBusy = dashState is DashcamState.Previewing || dashState is DashcamState.Recording
    val enabled by settings.blindSpotCameraEnabled.collectAsState()
    val leftId by settings.blindSpotLeftCameraId.collectAsState()
    val rightId by settings.blindSpotRightCameraId.collectAsState()
    val position by settings.blindSpotPosition.collectAsState()
    val onSignal by settings.blindSpotOnSignal.collectAsState()
    val demo = state.isDemo
    val latestState by rememberUpdatedState(state)

    val hold = remember { BlindSpotHold() }
    var display by remember { mutableStateOf<BlindSpotDisplay?>(null) }
    LaunchedEffect(enabled, leftId, rightId, demo, onSignal) {
        hold.reset()
        display = null
        if (!enabled || (leftId.isBlank() && rightId.isBlank())) return@LaunchedEffect
        // Demo kaynakta radar verisi sahte olduğundan kullanılmaz; gerçek sinyal okuması (turnSignal) yine kullanılabilir.
        if (demo && !onSignal) return@LaunchedEffect
        // 4 Hz yeterli: OverDrive özeti ~2 sn'de bir, CarProperty ~4 Hz gelir; döngü bayatlığı ve 2 sn kapanmayı da yakalar.
        while (true) {
            val st = latestState
            val s = st.snapshot
            val now = System.currentTimeMillis()
            val radar = if (st.isDemo) null else hold.alertingSide(
                s.blindSpotLeft, s.blindSpotRight, leftId.isNotBlank(), rightId.isNotBlank(), s.timestampMs, now,
            )
            val signal = if (!onSignal) null else BlindSpotHold.signalSide(
                st.turnSignal, leftId.isNotBlank(), rightId.isNotBlank(),
                if (CarPropertyField.TURN_SIGNAL in s.carPropertyFields) s.carPropertyAtMs else s.timestampMs, now,
            )
            display = hold.update(SystemClock.elapsedRealtime(), radar ?: signal, alerting = radar != null)
            delay(250)
        }
    }

    val d = display ?: return
    val cameraId = if (d.side == BlindSpotSide.LEFT) leftId else rightId
    if (cameraId.isBlank()) return
    val sensor = remember(cameraId) { cameras.cameras().firstOrNull { it.id == cameraId }?.sensorOrientation ?: 0 }
    val context = LocalContext.current
    val rotation = remember(cameraId) { CameraRotationStore(context.applicationContext).get(cameraId, sensor) }

    Popup(alignment = if (position == 1) Alignment.TopStart else Alignment.TopEnd) {
        Box(Modifier.padding(32.dp)) {
            BlindSpotBubble(cameraId, rotation, d.side, d.alerting, cameraHeldElsewhere = dashBusy)
        }
    }
}

/** 300 dp yuvarlak canlı görüntü + nabız atan kenar (yeşil; araç uyarırken turuncu) + "SOL"/"SAĞ". */
@Composable
private fun BlindSpotBubble(cameraId: String, rotation: Int, side: BlindSpotSide, alerting: Boolean, cameraHeldElsewhere: Boolean) {
    val p = LocalApplePalette.current
    val rim = if (alerting) p.orange else p.green
    val pulse = rememberInfiniteTransition(label = "bsPulse")
    val a by pulse.animateFloat(
        initialValue = 0.55f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600, easing = LinearEasing), RepeatMode.Reverse), label = "bsRim",
    )
    val fallback: @Composable (String) -> Unit = { msg ->
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (side == BlindSpotSide.LEFT) Icons.AutoMirrored.Rounded.ArrowBack else Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null, tint = rim, modifier = Modifier.size(96.dp),
            )
            Text(msg, style = textStyle(17.sp, FontWeight.SemiBold, Color.White), textAlign = TextAlign.Center)
        }
    }
    Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
        val circle = Modifier.fillMaxSize().padding(8.dp).clip(CircleShape).background(Color.Black)
        if (cameraHeldElsewhere) {
            // AR/dashcam/Nöbetçi kamerayı tutuyor: açmayı denemeyiz (Camera2 onların oturumunu düşürebilir).
            Box(circle, contentAlignment = Alignment.Center) { fallback("Kamera meşgul") }
        } else {
            BlindSpotCameraView(cameraId = cameraId, rotation = rotation, threadName = "blindspot-overlay", modifier = circle) { st ->
                if (st is PreviewState.Failed) fallback(if (st.busy) "Kamera meşgul" else "Kamera açılamadı")
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = 8.dp.toPx()
            drawCircle(rim.copy(alpha = a), radius = size.minDimension / 2f - w / 2f, style = Stroke(width = w))
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).appleMaterial(p, 16.dp).padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(if (side == BlindSpotSide.LEFT) "SOL" else "SAĞ", style = eyebrow(15.sp, rim))
        }
    }
}

/**
 * Seçilen Camera2 kimliğinin canlı önizlemesi (kendi [BlindSpotPreviewController]'ı; dashcam'den bağımsız,
 * kayıt yok). Görünüm ayrılınca kamera bırakılır. [overlay] önizleme durumuna göre üstte çizilir.
 */
@Composable
fun BlindSpotCameraView(
    cameraId: String,
    rotation: Int,
    modifier: Modifier = Modifier,
    threadName: String = "blindspot-cam",
    overlay: @Composable BoxScope.(PreviewState) -> Unit = {},
) {
    key(cameraId) {
        val context = LocalContext.current
        val controller = remember { BlindSpotPreviewController(context, threadName) }
        DisposableEffect(controller) { onDispose { controller.release() } }
        val st by controller.state.collectAsState()
        var view by remember { mutableStateOf<TextureView?>(null) }
        val rot by rememberUpdatedState(rotation)
        val size = (st as? PreviewState.Streaming)?.size
        // TextureView dinleyicisi ilk kompozisyonda yakalanır; güncel boyut/dönüş State üzerinden okunur.
        val sizeNow by rememberUpdatedState(size)

        fun applyTransform() {
            val tv = view ?: return
            val s = sizeNow
            tv.setTransform(
                CameraTransform.matrix(tv.width.toFloat(), tv.height.toFloat(), s?.width ?: 1280, s?.height ?: 720, rot),
            )
        }
        LaunchedEffect(view, size, rotation) { applyTransform() }

        Box(modifier, contentAlignment = Alignment.Center) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        view = this
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                                controller.open(cameraId, t)
                                applyTransform()
                            }
                            override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = applyTransform()
                            override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                                controller.close()
                                return true
                            }
                            override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
                        }
                    }
                },
            )
            overlay(st)
        }
    }
}
