package com.bivaydi.premium.cluster

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.BivaydiApp
import com.bivaydi.premium.core.ui.ClusterTheme
import com.bivaydi.premium.core.ui.DiLinkTheme
import com.bivaydi.premium.core.ui.LocalOnCluster
import com.bivaydi.premium.core.ui.paletteFor
import com.bivaydi.premium.core.ui.rememberHour
import com.bivaydi.premium.core.ui.rememberWallpaper
import com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub
import com.bivaydi.premium.feature.launcher.BydClusterWindow
import com.bivaydi.premium.feature.launcher.ClusterCastBridge
import com.bivaydi.premium.feature.launcher.ClusterCastCycle
import com.bivaydi.premium.feature.launcher.ClusterCastState
import com.bivaydi.premium.feature.launcher.ClusterContentMode
import com.bivaydi.premium.feature.launcher.ClusterDesign
import com.bivaydi.premium.feature.launcher.ClusterDesignView
import com.bivaydi.premium.feature.launcher.ClusterDiagnostics
import com.bivaydi.premium.feature.launcher.ClusterTestPatternOverlay
import com.bivaydi.premium.feature.launcher.MapSlot
import com.bivaydi.premium.feature.launcher.NavSummary
import com.bivaydi.premium.feature.navigation.DiPlayLiveMap
import com.bivaydi.premium.feature.navigation.MapPanel
import kotlinx.coroutines.delay

/**
 * "bivaydi Gösterge": OverDrive'ın "Gösterge paneline aktar" (ya da başka bir yansıtıcı) için ayrı görevli
 * gösterge etkinliği. Ayrı taskAffinity sayesinde yansıtıcı bu görevi göstergeye taşır; ana uygulama
 * (MainActivity) orta ekranda kalır.
 *
 * İçerik ana uygulamanın Presentation'ı ile aynıdır: seçili kadran tasarımı ya da BYD harita penceresi kipi
 * (harita 3 sn'de kare üretmezse vektör yedek). Rota özeti ve harita yuvası ana ekrandan ([ClusterCastBridge]) gelir;
 * ana ekran hiç açılmadıysa CarPlay yönlendirmesi + rotasız harita kullanılır. Araca hiçbir komut gönderilmez.
 *
 * Dokunma yok; yalnız gizli uzun basış tasarımı değiştirir (harita → tasarımlar → harita). Varsayılan olmayan bir
 * ekranda görünürken [ClusterCastState] üzerinden yöneticiye haber verilir: Presentation aynı ekrana açılmaz.
 */
class ClusterCastActivity : ComponentActivity() {

    private val container get() = (application as BivaydiApp).container
    private val token = Any()
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        // WebView (Leaflet) ve DiPlay SurfaceView ikincil ekranda donanım hızlandırma ister.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        )
        applyImmersive()
        setContent {
            DiLinkTheme {
                CompositionLocalProvider(LocalOnCluster provides true) {
                    CastContent()
                }
            }
        }
    }

    @Composable
    private fun CastContent() {
        val st = container.settings
        val s by container.vehicle.state.collectAsStateWithLifecycle()
        val appearance by st.appearance.collectAsStateWithLifecycle()
        val designIdx by st.clusterDesign.collectAsStateWithLifecycle()
        val showDesign by st.clusterShowDesign.collectAsStateWithLifecycle()
        val followWp by st.clusterFollowWallpaper.collectAsStateWithLifecycle()
        val paint by st.carPaint.collectAsStateWithLifecycle()
        val centerMap by st.ringsCenterMap.collectAsStateWithLifecycle()
        val carPlay by CarPlayGuidanceHub.guidance.collectAsStateWithLifecycle()

        val h = rememberHour()
        val basePalette = paletteFor(appearance, h)
        val wallpaper = rememberWallpaper(basePalette)
        // "Kadran temayı izlesin": temanın renkleri; tema değişimi 1200 ms yumuşak geçişle.
        val palette = com.bivaydi.premium.core.ui.animatePalette(ClusterTheme.palette(basePalette, wallpaper, followWp))
        val design = ClusterDesign.entries.getOrElse(designIdx) { ClusterDesign.RINGS }

        // Ana ekranın canlı özeti; yoksa CarPlay bildiriminden (ikincil kaynak) yedek özet.
        val nav: NavSummary = ClusterCastBridge.nav ?: carPlay?.let { g ->
            NavSummary(
                instruction = g.toHudInstruction(),
                remainingKm = g.remainingKm,
                remainingMin = g.remainingMin,
                eta = g.eta,
                source = NavSummary.SOURCE_CARPLAY,
                sourceText = g.instruction ?: g.street,
            )
        } ?: NavSummary()
        val liveSlot = ClusterCastBridge.mapSlot
        val fallbackSlot: MapSlot = { mod, day ->
            val gs by container.vehicle.state.collectAsStateWithLifecycle()
            DiPlayLiveMap(mod) { m -> MapPanel(gs.gps, null, day, m) }
        }
        val mapSlot: MapSlot = liveSlot ?: fallbackSlot

        // Uzun basış: tasarım döngüsü + kısa etiket (başka dokunma yok).
        var hint by remember { mutableStateOf<String?>(null) }
        var hintSeq by remember { mutableIntStateOf(0) }
        LaunchedEffect(hintSeq) {
            if (hint != null) { delay(1_800); hint = null }
        }

        Box(
            Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
                detectTapGestures(onLongPress = {
                    val (nextShow, nextIdx) = ClusterCastCycle.next(st.clusterShowDesign.value, st.clusterDesign.value)
                    if (nextShow) st.setClusterDesign(nextIdx)
                    st.setClusterShowDesign(nextShow)
                    hint = if (nextShow) ClusterDesign.entries.getOrElse(nextIdx) { ClusterDesign.RINGS }.title else "Harita"
                    hintSeq++
                })
            },
        ) {
            if (showDesign) {
                LaunchedEffect(Unit) { ClusterDiagnostics.content(ClusterContentMode.DESIGN, mapReady = false) }
                // Kadran katmanı yuvası: Atölye tasarımlarındaki "scene" öğesine sürüş sahnesi (ayar açıksa).
                val sceneOnCluster by st.driveSceneOnCluster.collectAsStateWithLifecycle()
                val sceneSlot: @Composable (Modifier, Boolean) -> Unit = remember {
                    { m, night ->
                        val ss by container.vehicle.state.collectAsStateWithLifecycle()
                        com.bivaydi.premium.feature.navigation.assist.DriveSceneClusterLayer(ss, null, st, night, m, showSpeed = false)
                    }
                }
                val layers = remember(sceneOnCluster) {
                    com.bivaydi.premium.feature.launcher.ClusterLayerSlots(scene = sceneSlot.takeIf { sceneOnCluster })
                }
                CompositionLocalProvider(com.bivaydi.premium.feature.launcher.LocalClusterLayers provides layers) {
                    ClusterDesignView(design, palette, s, nav, paint, centerMap, mapSlot, Modifier.fillMaxSize())
                }
            } else {
                // Harita kare üretmezse pencere kendi vektör yedeğini çizer (asla boş kalmaz); hız her zaman görünür.
                // Harita araçla döner (ayar); CarPlay haritası akarken yön verilmez.
                val diplayLive by com.bivaydi.premium.feature.navigation.DiPlayStream.active.collectAsStateWithLifecycle()
                BydClusterWindow(
                    palette, nav, mapSlot, Modifier.fillMaxSize(), speedKmh = s.displaySpeedKmh,
                    headingDeg = s.gps?.takeIf { it.hasBearing && !diplayLive }?.bearing,
                )
            }
            // Sinyal kamerası: kadranın üstünde sol/sağ kenarda yuvarlak pencere (yalnız görüntü; araca komut yok).
            com.bivaydi.premium.feature.launcher.SignalCameraClusterLayer(s, st, container.dashcam)
            ClusterTestPatternOverlay("bivaydi Gösterge · ekran #${currentDisplayId()}")
            AnimatedVisibility(hint != null, Modifier.align(Alignment.TopCenter).padding(top = 24.dp), enter = fadeIn(), exit = fadeOut()) {
                Text(
                    hint.orEmpty(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xCC000000))
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
    }

    // ---- Görünürlük → yöneticiye bildirim (aynı ekrana Presentation açılmasın) ----

    @Suppress("DEPRECATION")
    private fun currentDisplayId(): Int = runCatching {
        // API 29'da etkinliğin WindowManager'ı etkinliğin kendi ekranını döndürür.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display?.displayId else windowManager.defaultDisplay.displayId
    }.getOrNull() ?: 0

    private fun report() {
        if (started) ClusterCastState.visible(token, currentDisplayId())
    }

    override fun onStart() {
        super.onStart()
        started = true
        report()
    }

    override fun onResume() {
        super.onResume()
        report()
        applyImmersive()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Yansıtıcı görevi göstergeye / geri orta ekrana taşıyınca (configChanges sayesinde yeniden oluşturulmaz).
        report()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        report()
        if (hasFocus) applyImmersive()
    }

    override fun onStop() {
        started = false
        ClusterCastState.hidden(token)
        super.onStop()
    }

    override fun onDestroy() {
        ClusterCastState.hidden(token)
        super.onDestroy()
    }

    /** Yalnız bu pencere: sistem çubukları gizli (FullScreen nesnesinin genel durumuna dokunulmaz). */
    private fun applyImmersive() {
        runCatching {
            val c = WindowCompat.getInsetsController(window, window.decorView)
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
            val attrs = window.attributes
            if (attrs.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = attrs
            }
        }
    }
}
