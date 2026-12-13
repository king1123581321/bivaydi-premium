package com.bivaydi.premium.feature.navigation

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.bivaydi.premium.core.ui.CockpitSlotTokens
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.CameraTransform
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.camera.isBackground
import kotlinx.coroutines.delay

/**
 * Kokpit yuvasında ön kamera (AR kamerası seçimi; yalnız görüntü, kayıt yok). Tek kamera sahibi kuralı [ArCockpitMapSlot] ile
 * aynı: paylaşılan dashcam yalnız boştaysa önizleme olarak açılır, yalnız kendi oturumu kapatılır; [yieldCamera] (ör. kör nokta
 * uyarısı) gelince hemen bırakılır. Kamera başka yerde kullanılıyorsa sakin bir kart + "Kamerayı aç" ([onOpenCamera]).
 */
@Composable
fun CockpitCameraSlot(
    dashcam: DashcamLoopController,
    cameras: CameraRepository,
    yieldCamera: Boolean,
    onOpenCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val owner = remember { Any() }
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val started = life.isAtLeast(Lifecycle.State.STARTED)
    val camInfo = remember {
        val list = cameras.cameras()
        val saved = ctx.getSharedPreferences(ArAutoController.PREFS, Context.MODE_PRIVATE).getString(ArAutoController.KEY_CAMERA, null)
        list.firstOrNull { it.id == saved } ?: list.firstOrNull()
    }
    val camId = camInfo?.id
    val rotation = remember(camId) { camInfo?.let { CameraRotationStore(ctx.applicationContext).get(it.id, it.sensorOrientation) } ?: 0 }
    val camState by dashcam.state.collectAsState()
    var texture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var textureView by remember { mutableStateOf<TextureView?>(null) }
    val dashFree = camState is DashcamState.Idle || camState is DashcamState.Error || camState.isBackground
    val owned = dashcam.isOwnedBy(owner)
    val want = started && !yieldCamera && camId != null

    LaunchedEffect(want, texture, dashFree) {
        val t = texture
        if (!want) { dashcam.stopIfOwner(owner); return@LaunchedEffect }
        if (t != null && camId != null && dashFree && !dashcam.isOwnedBy(owner)) {
            delay(300L) // öteki sahibin kapanışı bitsin
            val s = dashcam.state.value
            if (s is DashcamState.Idle || s is DashcamState.Error || s.isBackground) {
                dashcam.start(camId, t, record = false, preferHevc = false, by = owner)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { dashcam.stopIfOwner(owner) } }

    val bufferSize = (camState as? DashcamState.Recording)?.size ?: (camState as? DashcamState.Previewing)?.size
    val bufferNow by rememberUpdatedState(bufferSize)
    val rotationNow by rememberUpdatedState(rotation)
    fun applyTransform() {
        val tv = textureView ?: return
        if (tv.width <= 0 || tv.height <= 0) return
        val b = bufferNow
        tv.setTransform(CameraTransform.matrix(tv.width.toFloat(), tv.height.toFloat(), b?.width ?: 1920, b?.height ?: 1080, rotationNow))
    }
    LaunchedEffect(textureView, bufferSize, rotation) { applyTransform() }

    val busyElsewhere = !owned && (camState is DashcamState.Previewing || camState is DashcamState.Recording) && !camState.isBackground
    Box(modifier.background(Color.Black)) {
        if (want) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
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
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                    }
                },
                onRelease = { tv -> if (textureView === tv) textureView = null },
            )
        }
        val reason = when {
            camId == null -> "Bu ünitede kamera bulunamadı"
            yieldCamera -> "Kamera kör nokta görüntüsüne verildi"
            busyElsewhere -> "Kamera şu an başka bir ekranda kullanılıyor"
            else -> null
        }
        if (reason != null) {
            Column(
                Modifier.fillMaxSize().background(p.surface).padding(m.cardPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(m.gutter, Alignment.CenterVertically),
            ) {
                StatusGlyph(Icons.Rounded.Videocam, p.blue, CockpitSlotTokens.CardIcon)
                Text("Kamera", style = textStyle(CockpitSlotTokens.HeadlineText, FontWeight.SemiBold, p.label), maxLines = 1)
                Text(reason, style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), textAlign = TextAlign.Center, maxLines = 2)
                if (camId != null) PillButton("Kamerayı aç", onOpenCamera, primary = true, modifier = Modifier.height(TouchTarget))
            }
        } else if (owned) {
            Box(Modifier.align(Alignment.TopStart).padding(12.dp)) { StatusBadge("Canlı · kayıt yok", p.green) }
        }
    }
}
