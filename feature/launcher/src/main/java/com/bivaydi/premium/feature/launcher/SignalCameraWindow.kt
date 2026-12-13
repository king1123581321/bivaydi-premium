package com.bivaydi.premium.feature.launcher

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.vehicle.camera.BlindSpotSide
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.CameraTransform
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.SignalBlink
import com.bivaydi.premium.core.vehicle.camera.SignalCameraGeometry
import com.bivaydi.premium.core.vehicle.camera.SignalCameraRouting
import com.bivaydi.premium.core.vehicle.camera.SignalCameraShape
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.core.vehicle.settings.SignalCameraSettings
import kotlinx.coroutines.delay

/*
 * Sinyal kamerası pencereleri (bivaydi'nin kendi tasarım dili: ApplePalette yeşil/turuncu, cam etiket, sürekli köşe).
 * Güvenlik önizlemesidir (kayıt yok, eğlence videosu değil); "video yalnız P'de" kuralının konusu değildir.
 */

/** Hub'a kayıt + güncel araç durumunu besleme (her pencere çağırır). */
@Composable
private fun BindSignalCameraHub(state: VehicleState, settings: AppSettings, dashcam: DashcamLoopController?) {
    val context = LocalContext.current
    SideEffect { SignalCameraHub.latest = state }
    DisposableEffect(Unit) {
        SignalCameraHub.latest = state
        SignalCameraHub.acquire(context, settings, dashcam)
        onDispose { SignalCameraHub.release() }
    }
}

/** Orta ekranda yüzen pencere (tüm sekmelerin üstünde). Kör nokta penceresi yerine çağrılır. */
@Composable
fun SignalCameraCenterOverlay(state: VehicleState, settings: AppSettings, dashcam: DashcamLoopController? = null) {
    BindSignalCameraHub(state, settings, dashcam)
    val ui by SignalCameraHub.ui.collectAsState()
    val u = ui
    val show = u != null && SignalCameraRouting.onCenter(u.config.target, u.clusterLive)
    val l = rememberLingering(u, show) ?: return
    val conf = LocalConfiguration.current
    val ext = SignalCameraGeometry.center(l.config.size, l.config.shape, conf.screenWidthDp.toFloat(), conf.screenHeightDp.toFloat())
    val onLeft = l.config.placement.resolve(l.frame.side) == BlindSpotSide.LEFT
    Popup(alignment = if (onLeft) Alignment.TopStart else Alignment.TopEnd) {
        Box(Modifier.padding(32.dp)) {
            SignalCameraAnimated(show) {
                SignalCameraBubble(l, ext.widthDp.dp, ext.heightDp.dp, "signal-center")
            }
        }
    }
}

/**
 * Gösterge katmanı: kadran içeriğinin ÜSTÜNE, sol/sağ kenarda ortalı. Presentation (`projected`) ve
 * "bivaydi Gösterge" (ClusterCastActivity) içeriğinin son çocuğu olarak çağrılır.
 */
@Composable
fun SignalCameraClusterLayer(state: VehicleState, settings: AppSettings, dashcam: DashcamLoopController? = null) {
    val context = LocalContext.current
    val on by remember { SignalCameraSettings.get(context.applicationContext) }.enabled.collectAsState()
    if (!on) return
    BindSignalCameraHub(state, settings, dashcam)
    val ui by SignalCameraHub.ui.collectAsState()
    val u = ui
    val show = u != null && SignalCameraRouting.onCluster(u.config.target, clusterLive = true)
    val l = rememberLingering(u, show) ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val ext = SignalCameraGeometry.cluster(l.config.size, l.config.shape, maxWidth.value, maxHeight.value)
        val onLeft = l.config.placement.resolve(l.frame.side) == BlindSpotSide.LEFT
        Box(Modifier.align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 24.dp)) {
            SignalCameraAnimated(show) {
                SignalCameraBubble(l, ext.widthDp.dp, ext.heightDp.dp, "signal-cluster")
            }
        }
    }
}

/**
 * Kapanış animasyonu bitene kadar son görüntüyü tutar, sonra null: boş Popup köşede dokunuşları yutmasın,
 * TextureView kompozisyondan çıksın.
 */
@Composable
private fun rememberLingering(ui: SignalCameraUi?, show: Boolean): SignalCameraUi? {
    var last by remember { mutableStateOf<SignalCameraUi?>(null) }
    var lingering by remember { mutableStateOf(false) }
    SideEffect { if (ui != null) last = ui }
    LaunchedEffect(show) {
        if (show) lingering = true else { delay(EXIT_MS + 60L); lingering = false; last = null }
    }
    val l = ui ?: last
    return if (l != null && (show || lingering)) l else null
}

private const val EXIT_MS = 200

/** Yay ile açılış (250 ms civarı), kısa sönerek kapanış; sürüşte dikkat dağıtmayacak kadar sade. */
@Composable
private fun SignalCameraAnimated(visible: Boolean, content: @Composable () -> Unit) {
    // İlk kompozisyonda da açılış animasyonu oynasın (görünür başlayan AnimatedVisibility animasyonsuz açılır).
    val vis = remember { MutableTransitionState(false) }
    vis.targetState = visible
    AnimatedVisibility(
        visibleState = vis,
        enter = fadeIn(tween(180)) + scaleIn(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), initialScale = 0.88f),
        exit = fadeOut(tween(EXIT_MS)) + scaleOut(tween(EXIT_MS), targetScale = 0.94f),
    ) { content() }
}

/**
 * Pencere: canlı görüntü (ya da kamera yoksa yön oku) + sinyal ritmiyle yanıp sönen çerçeve + "SOL"/"SAĞ" cam etiketi.
 * Yeşil = sinyal; turuncu = aracın kör nokta radarı uyarıyor (öncelikli, sürekli parlak).
 */
@Composable
private fun SignalCameraBubble(ui: SignalCameraUi, width: Dp, height: Dp, surfaceKey: String) {
    val p = LocalApplePalette.current
    val frame = ui.frame
    val rimColor = if (frame.alerting) p.orange else p.green
    val shape: Shape = if (ui.config.shape == SignalCameraShape.CIRCLE) CircleShape else ContinuousRoundedShape(36.dp)
    val rimWidth = if (width < 200.dp) 6.dp else 8.dp

    // Ritim: sinyal başlangıcından üretilir, yalnız kenar değişiminde yeniden çizilir.
    var target by remember { mutableFloatStateOf(SignalBlink.HOLD_ALPHA) }
    val frameNow by rememberUpdatedState(frame)
    LaunchedEffect(frame.signalSinceMs, frame.alerting, frame.signalActive) {
        while (true) {
            val now = SystemClock.elapsedRealtime()
            target = SignalBlink.rimAlpha(frameNow, now)
            val since = frameNow.signalSinceMs
            if (!frameNow.signalActive || since == null || frameNow.alerting) break
            delay(SignalBlink.msToNextEdge(now, since).coerceAtLeast(16L))
        }
    }
    val rimAlpha by animateFloatAsState(target, tween(90), label = "signalRim")

    Box(Modifier.size(width, height), contentAlignment = Alignment.Center) {
        val inner = Modifier.fillMaxSize().clip(shape).background(Color.Black)
        Box(inner, contentAlignment = Alignment.Center) {
            if (ui.feed == SignalCameraFeed.UNAVAILABLE || ui.feed == SignalCameraFeed.BUSY) {
                // Sessiz düşüş: hata metni yok, yalnız yön; neden tanılama satırında.
                Icon(
                    if (frame.side == BlindSpotSide.LEFT) Icons.AutoMirrored.Rounded.ArrowBack else Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null, tint = rimColor.copy(alpha = 0.9f), modifier = Modifier.size(minOf(width, height) * 0.36f),
                )
            } else {
                SignalCameraSurface(frame.cameraId, ui.bufferWidth, ui.bufferHeight, surfaceKey, Modifier.fillMaxSize())
            }
        }
        Box(Modifier.fillMaxSize().border(rimWidth, rimColor.copy(alpha = rimAlpha), shape))
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = height * 0.08f)
                .appleMaterial(p, 14.dp).padding(horizontal = 14.dp, vertical = 4.dp),
        ) {
            Text(if (frame.side == BlindSpotSide.LEFT) "SOL" else "SAĞ", style = eyebrow(14.sp, rimColor))
        }
    }
}

/** Hub'ın paylaşılan kamera oturumuna bağlanan TextureView (kendi Camera2 açılışı yok). */
@Composable
private fun SignalCameraSurface(cameraId: String, bufferW: Int, bufferH: Int, keyName: String, modifier: Modifier) {
    val context = LocalContext.current
    val sensor = remember(cameraId) { CameraRepository(context.applicationContext).cameras().firstOrNull { it.id == cameraId }?.sensorOrientation ?: 0 }
    val rotation = remember(cameraId, sensor) { CameraRotationStore(context.applicationContext).get(cameraId, sensor) }
    val key = remember(keyName) { Any() }
    var view by remember { mutableStateOf<TextureView?>(null) }
    val bw by rememberUpdatedState(bufferW)
    val bh by rememberUpdatedState(bufferH)
    val rot by rememberUpdatedState(rotation)

    fun applyTransform() {
        val tv = view ?: return
        tv.setTransform(CameraTransform.matrix(tv.width.toFloat(), tv.height.toFloat(), bw, bh, rot))
    }
    LaunchedEffect(view, bufferW, bufferH, rotation) { applyTransform() }
    DisposableEffect(key) { onDispose { SignalCameraHub.detachSurface(key, null) } }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                view = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                        SignalCameraHub.attachSurface(key, t)
                        applyTransform()
                    }
                    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = applyTransform()
                    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                        // Doku oturumdan ayrıldıktan SONRA bırakılır (kamera serbest tampona yazmasın).
                        SignalCameraHub.detachSurface(key, t)
                        return false
                    }
                    override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
                }
            }
        },
    )
}
