package com.bivaydi.premium.feature.launcher

import android.app.ActivityOptions
import android.app.Presentation
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bivaydi.premium.core.ui.DiLinkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * DiPlay `BYD_NAVIGATION.md` (DiLink 5.1, 1920×720 gösterge):
 *  - `com.byd.containerservice` gösterge projeksiyon alanını public presentation ekranları olarak yayınlar.
 *  - `fission_bg_XDJAScreenProjection` gizli stok harita ekranıdır; `shared_…_0` kardeşi üstüne bindirilir.
 *  - Harita profili: paylaşımlı `_0`, y=144'te 1920×480 görünüm alanı.
 *  - Sade profil: paylaşımlı `_1`, x=1320'de 600×720 görünüm alanı.
 */
enum class ClusterLayout(val label: String, val suffix: String) {
    MAP("Harita · _0", "_0"),
    SIMPLE("Sade · _1", "_1"),
}

/**
 * Boyut profilleri DiPlay'in Standart/Büyük/En büyük (%100/%83/%67) ölçeklerine eşlenmiştir.
 * 12.3"/10.25"/8.8" etiketleri gösterge fiziksel boyutuna göre bir başlangıç önerisidir;
 * tam eşleme araçta doğrulanmalıdır.
 */
enum class ClusterSizeProfile(val label: String, val scale: Float) {
    INCH_12_3("12.3\" · %100", 1f),
    INCH_10_25("10.25\" · %83", 0.83f),
    INCH_8_8("8.8\" · %67", 0.67f),
}

data class ClusterDisplayInfo(
    val displayId: Int,
    val name: String,
    val width: Int,
    val height: Int,
    val isPresentation: Boolean,
    val rank: Int,
    /** Display.STATE_ON mu (BYD görünmeyen pencerenin ekranını kapatıyorsa ayırt etmeye yarar). */
    val isOn: Boolean = true,
)

sealed interface ShowResult {
    data class ViaPresentation(val displayId: Int) : ShowResult
    data class ViaActivity(val displayId: Int) : ShowResult
    data class Failed(val message: String) : ShowResult
}

object ClusterDisplayRanking {
    private const val SHARED = "shared_fission_bg_XDJAScreenProjection"
    private const val STOCK = "fission_bg_XDJAScreenProjection"

    /**
     * Küçük = daha uygun. Saf fonksiyon (test edilebilir). Paylaşımlı ekranlar 0–3 arası: seçili yerleşimin
     * eki önce, kapalı (STATE_OFF) ekran açık olanın arkasına düşer (ör. sade pencere açıkken gizli `_0`).
     */
    fun rank(name: String, isPresentation: Boolean, layout: ClusterLayout, isOn: Boolean = true): Int = when {
        name.contains(SHARED + layout.suffix) -> if (isOn) 0 else 2
        name.contains(SHARED) -> if (isOn) 1 else 3
        isPresentation && !name.contains(STOCK) -> 3
        name.contains(STOCK) -> 6 // gizli stok harita: üzerine çizmek yerine paylaşımlı kardeşi tercih et
        else -> 9
    }

    /**
     * Ekranın kendi adından yerleşim: `shared_…_0` her zaman harita alanı, `shared_…_1` her zaman sağdaki sade pencere.
     * Adından anlaşılmıyorsa kullanıcının seçimi ([fallback]). Yanlış yerleşim içeriği görünmeyen bölgeye koyardı.
     */
    fun layoutFor(name: String, fallback: ClusterLayout): ClusterLayout = when {
        name.contains(SHARED + ClusterLayout.MAP.suffix) -> ClusterLayout.MAP
        name.contains(SHARED + ClusterLayout.SIMPLE.suffix) -> ClusterLayout.SIMPLE
        else -> fallback
    }
}

object ClusterContentRegistry {
    @Volatile var content: (@Composable () -> Unit)? = null
    @Volatile var layout: ClusterLayout = ClusterLayout.MAP
    @Volatile var profile: ClusterSizeProfile = ClusterSizeProfile.INCH_10_25
    @Volatile var label: String = ""
    @Volatile var activity: WeakReference<ClusterMirrorActivity>? = null
    /** Yedek etkinlik kapanınca yöneticiye haber (durum "bağlı" sanılmasın). */
    @Volatile var onActivityGone: (() -> Unit)? = null
}

/**
 * Presentation'ın kendi yaşam döngüsü: ana etkinlik arka plana geçince (CarPlay/BYD uygulaması öndeyken)
 * gösterge kompozisyonu durmasın, `collectAsStateWithLifecycle` akışları kesilmesin. Gösterildiği sürece RESUMED.
 */
private class ClusterWindowOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    fun resume() {
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        when (registry.currentState) {
            Lifecycle.State.DESTROYED -> return
            // INITIALIZED → DESTROYED geçişine LifecycleRegistry izin vermez; hiç başlamadıysa yalnız temizle.
            Lifecycle.State.INITIALIZED -> Unit
            else -> registry.currentState = Lifecycle.State.DESTROYED
        }
        store.clear()
    }
}

class ClusterPresentationManager(private val activity: ComponentActivity) {
    private val dm: DisplayManager? = activity.getSystemService(DisplayManager::class.java)
    private var presentation: Presentation? = null
    private var owner: ClusterWindowOwner? = null
    /** Yedek etkinliğin başlatıldığı an: etkinlik henüz oluşmadıysa durum bayat sayılmasın. */
    private var activityLaunchedAtMs = 0L

    private val _active = MutableStateFlow<ShowResult?>(null)
    val active: StateFlow<ShowResult?> = _active.asStateFlow()

    init {
        ClusterContentRegistry.onActivityGone = {
            if (_active.value is ShowResult.ViaActivity) {
                _active.value = null
                ClusterDiagnostics.detached()
            }
        }
        // "bivaydi Gösterge" (OverDrive vb. yansıtma) bu ekrana geldiyse aynı ekrandaki penceremizi hemen kapat.
        ClusterCastState.onOccupiedChanged = { occupied ->
            if (occupied != null && currentDisplayId() == occupied) {
                Log.i(TAG, "Ekran #$occupied 'bivaydi Gösterge' etkinliğinde; Presentation bırakıldı")
                dismiss()
            }
        }
    }

    private fun currentDisplayId(): Int? = when (val a = _active.value) {
        is ShowResult.ViaPresentation -> a.displayId
        is ShowResult.ViaActivity -> a.displayId
        else -> null
    }

    fun listDisplays(layout: ClusterLayout): List<ClusterDisplayInfo> {
        val m = dm ?: return emptyList()
        val presentationIds = m.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).map { it.displayId }.toSet()
        // Yansıtma etkinliğinin ("bivaydi Gösterge") görünür olduğu ekran listelenmez: aynı ekrana ikinci kez çizilmez.
        return m.displays.filter { it.displayId != Display.DEFAULT_DISPLAY && !ClusterCastState.blocks(it.displayId) }.map { d ->
            val mode = d.mode
            val isP = d.displayId in presentationIds
            val on = d.state == Display.STATE_ON
            ClusterDisplayInfo(d.displayId, d.name ?: "?", mode.physicalWidth, mode.physicalHeight, isP,
                ClusterDisplayRanking.rank(d.name ?: "", isP, layout, on), on)
        }.sortedBy { it.rank }
    }

    /**
     * Göstergede GERÇEKTEN görünen pencerenin ekranı; yoksa null. Presentation ekran boyutu değişince ya da ekran
     * kaldırılınca kendini kapatır (Android): durum bayatsa burada temizlenir, otomatik bağlanma yeniden dener.
     */
    fun liveDisplayId(): Int? {
        val act = _active.value
        val live = when (act) {
            is ShowResult.ViaPresentation -> presentation?.takeIf { it.isShowing }?.let { act.displayId }
            is ShowResult.ViaActivity -> {
                val a = ClusterContentRegistry.activity?.get()
                val starting = a == null && SystemClock.elapsedRealtime() - activityLaunchedAtMs < 5_000
                if (starting || (a != null && !a.isFinishing && !a.isDestroyed)) act.displayId else null
            }
            else -> null
        }
        if (live != null && ClusterCastState.blocks(live)) {
            Log.i(TAG, "Ekran #$live 'bivaydi Gösterge' etkinliğinde; Presentation bırakıldı")
            dismiss()
            return null
        }
        if (live == null && (act is ShowResult.ViaPresentation || act is ShowResult.ViaActivity)) {
            Log.i(TAG, "Gösterge penceresi kapanmış (${act}); durum temizlendi")
            presentation = null
            owner?.destroy(); owner = null
            _active.value = null
            ClusterDiagnostics.detached()
        }
        return live
    }

    fun show(
        displayId: Int,
        layout: ClusterLayout,
        profile: ClusterSizeProfile,
        fps: Int,
        content: @Composable () -> Unit,
    ): ShowResult {
        if (ClusterCastState.blocks(displayId)) {
            dismiss()
            return ShowResult.Failed("Ekran #$displayId şu an 'bivaydi Gösterge' (OverDrive yansıtma) ile kullanılıyor")
                .also { _active.value = it }
        }
        val display = dm?.getDisplay(displayId) ?: return ShowResult.Failed("Ekran #$displayId bulunamadı").also { _active.value = it }
        dismiss()
        val name = display.name ?: "?"
        val effLayout = ClusterDisplayRanking.layoutFor(name, layout)
        val w = display.mode.physicalWidth
        val h = display.mode.physicalHeight
        val label = "Ekran #$displayId · $name · ${w}×$h · ${effLayout.suffix}"
        val o = ClusterWindowOwner()
        val result = try {
            val p = Presentation(activity, display)
            val view = ComposeView(p.context).apply {
                setContent {
                    DiLinkTheme {
                        androidx.compose.runtime.CompositionLocalProvider(com.bivaydi.premium.core.ui.LocalOnCluster provides true) {
                            ClusterSurface(effLayout, profile, label) { content() }
                        }
                    }
                }
            }
            p.setContentView(view)
            p.window?.let { win ->
                // Kendi yaşam döngüsü: etkinlik dursa da gösterge çizmeye devam eder.
                o.resume()
                win.decorView.setViewTreeLifecycleOwner(o)
                win.decorView.setViewTreeSavedStateRegistryOwner(o)
                win.decorView.setViewTreeViewModelStoreOwner(o)
                // WebView (Leaflet) ve DiPlay SurfaceView ikincil ekranda donanım hızlandırma ister.
                win.setFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                win.attributes = win.attributes.apply { preferredRefreshRate = fps.toFloat() }
            }
            p.setOnDismissListener {
                // Ekran kaldırıldı / boyutu değişti (BYD tam ↔ küçük navi geçişi): durum "bağlı" kalmasın.
                if (presentation === p) {
                    Log.i(TAG, "Presentation kapandı: $label")
                    presentation = null
                    owner?.destroy(); owner = null
                    _active.value = null
                    ClusterDiagnostics.detached()
                } else {
                    o.destroy()
                }
            }
            p.show()
            presentation = p
            owner = o
            ClusterDiagnostics.attached(displayId, name, w, h, effLayout, "Presentation")
            Log.i(TAG, "Göstergeye bağlandı (Presentation): $label")
            ShowResult.ViaPresentation(displayId)
        } catch (e: RuntimeException) {
            // InvalidDisplayException / SecurityException: DiAuto'nun yaptığı gibi activity fallback'i.
            Log.w(TAG, "Presentation açılamadı ($label), etkinlik deneniyor", e)
            presentation = null
            owner = null
            o.destroy()
            launchOnDisplay(displayId, effLayout, profile, content, e.message, label).also {
                if (it is ShowResult.ViaActivity) ClusterDiagnostics.attached(displayId, name, w, h, effLayout, "Etkinlik")
            }
        }
        _active.value = result
        return result
    }

    private fun launchOnDisplay(
        displayId: Int, layout: ClusterLayout, profile: ClusterSizeProfile,
        content: @Composable () -> Unit, reason: String?, label: String,
    ): ShowResult = try {
        ClusterContentRegistry.content = content
        ClusterContentRegistry.layout = layout
        ClusterContentRegistry.profile = profile
        ClusterContentRegistry.label = label
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
        activityLaunchedAtMs = SystemClock.elapsedRealtime()
        activity.startActivity(
            Intent(activity, ClusterMirrorActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
            options.toBundle(),
        )
        ShowResult.ViaActivity(displayId)
    } catch (e: Exception) {
        ShowResult.Failed("Presentation: ${reason ?: "?"} · Activity: ${e.message}")
    }

    /** Göstergede şu an görünen pencere (Presentation ya da yedek etkinlik); yoksa null. Yalnız okuma (ekran görüntüsü). */
    fun window(): android.view.Window? =
        presentation?.takeIf { it.isShowing }?.window ?: ClusterContentRegistry.activity?.get()?.window

    fun dismiss() {
        val p = presentation
        presentation = null
        runCatching { p?.dismiss() }
        owner?.destroy()
        owner = null
        ClusterContentRegistry.activity?.get()?.finish()
        ClusterContentRegistry.activity = null
        _active.value = null
        ClusterDiagnostics.detached()
    }

    private companion object {
        const val TAG = "BivaydiCluster"
    }
}

/** Gösterge penceresinin tamamı: yerleşim görünüm alanı + (istenince) tüm ekranı kaplayan test deseni. */
@Composable
fun ClusterSurface(layout: ClusterLayout, profile: ClusterSizeProfile, label: String, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        ClusterViewport(layout, profile) { content() }
        ClusterTestPatternOverlay(label)
    }
}

@Composable
fun ClusterViewport(layout: ClusterLayout, profile: ClusterSizeProfile, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val full = ClusterGeometry.isFullClusterCanvas(maxWidth.value, maxHeight.value)
        when {
            // Ekranın kendisi BYD penceresi (ör. 600×720): kırpmadan tamamını doldur.
            !full -> Box(Modifier.fillMaxSize()) { content() }
            layout == ClusterLayout.MAP -> {
                val areaH = maxHeight * (480f / 720f)
                val w = maxWidth * profile.scale
                val h = areaH * profile.scale
                val top = maxHeight * (144f / 720f) + (areaH - h) / 2
                Box(Modifier.align(Alignment.TopCenter).padding(top = top).size(w, h)) { content() }
            }
            else -> {
                val areaW = maxWidth * (600f / 1920f)
                val w = areaW * profile.scale
                val h = maxHeight * profile.scale
                Box(Modifier.align(Alignment.CenterEnd).padding(end = (areaW - w) / 2).size(w, h)) { content() }
            }
        }
    }
}

/**
 * Parlak test deseni (renk çubukları, harita `_0` ve sade `_1` alanlarının çerçevesi, köşe numaraları, ekran bilgisi).
 * Sahibi göstergenin hangi kısmının görünür olduğunu söyleyebilsin diye tüm ekranı kaplar.
 */
@Composable
fun ClusterTestPatternOverlay(label: String) {
    val until by ClusterTestPattern.until.collectAsState()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(until) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            if (!ClusterTestPattern.isActive(until, now)) break
            delay(250)
        }
    }
    if (!ClusterTestPattern.isActive(until, now)) return
    val bars = listOf(
        Color.White, Color(0xFFFFEB3B), Color(0xFF00E5FF), Color(0xFF00E676),
        Color(0xFFFF00FF), Color(0xFFFF1744), Color(0xFF2979FF), Color(0xFFFF9100),
    )
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = ClusterGeometry.isFullClusterCanvas(maxWidth.value, maxHeight.value)
        Canvas(Modifier.fillMaxSize()) {
            val bw = size.width / bars.size
            bars.forEachIndexed { i, c -> drawRect(c, Offset(bw * i, 0f), Size(bw + 1f, size.height)) }
            val s = 8.dp.toPx()
            if (full) {
                // Harita alanı (_0): y=144…624 · Sade pencere (_1): x=1320…1920
                drawRect(Color.Black, Offset(s / 2, size.height * 144f / 720f), Size(size.width - s, size.height * 480f / 720f), style = Stroke(s))
                drawRect(Color.White, Offset(size.width * 1320f / 1920f, s / 2), Size(size.width * 600f / 1920f - s / 2, size.height - s), style = Stroke(s))
            } else {
                drawRect(Color.Black, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), style = Stroke(s))
            }
        }
        val secs = ClusterTestPattern.secondsLeft(until, now)
        listOf(Alignment.TopStart to "1", Alignment.TopEnd to "2", Alignment.BottomStart to "3", Alignment.BottomEnd to "4").forEach { (a, n) ->
            Text(
                n, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(a).padding(16.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)
                    .padding(horizontal = 18.dp, vertical = 4.dp),
            )
        }
        val card: @Composable (Modifier, String) -> Unit = { m, title ->
            Column(
                m.clip(RoundedCornerShape(20.dp)).background(Color.Black).padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("bivaydi · TEST", color = Color(0xFFFFEB3B), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text(label, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                Text("$secs sn", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (full) {
            card(Modifier.align(Alignment.Center).offset(x = -maxWidth * 0.12f), "HARİTA ALANI (_0)")
            card(Modifier.align(Alignment.CenterEnd).padding(end = 24.dp), "SAĞ PENCERE (_1)")
        } else {
            card(Modifier.align(Alignment.Center), "BU EKRAN")
        }
    }
}

class ClusterMirrorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClusterContentRegistry.activity = WeakReference(this)
        setContent {
            DiLinkTheme {
                val c = ClusterContentRegistry.content
                if (c == null) {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        Text("İçerik yok", color = Color.White)
                    }
                } else {
                    androidx.compose.runtime.CompositionLocalProvider(com.bivaydi.premium.core.ui.LocalOnCluster provides true) {
                        ClusterSurface(ClusterContentRegistry.layout, ClusterContentRegistry.profile, ClusterContentRegistry.label) { c() }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (ClusterContentRegistry.activity?.get() === this) {
            ClusterContentRegistry.activity = null
            ClusterContentRegistry.onActivityGone?.invoke()
        }
        super.onDestroy()
    }
}
