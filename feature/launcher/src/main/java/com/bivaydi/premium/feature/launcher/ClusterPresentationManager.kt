package com.bivaydi.premium.feature.launcher

import android.app.ActivityOptions
import android.app.Presentation
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bivaydi.premium.core.ui.DiLinkTheme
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
)

sealed interface ShowResult {
    data class ViaPresentation(val displayId: Int) : ShowResult
    data class ViaActivity(val displayId: Int) : ShowResult
    data class Failed(val message: String) : ShowResult
}

object ClusterDisplayRanking {
    private const val SHARED = "shared_fission_bg_XDJAScreenProjection"
    private const val STOCK = "fission_bg_XDJAScreenProjection"

    /** Küçük = daha uygun. Saf fonksiyon (test edilebilir). */
    fun rank(name: String, isPresentation: Boolean, layout: ClusterLayout): Int = when {
        name.contains(SHARED + layout.suffix) -> 0
        name.contains(SHARED) -> 1
        isPresentation && !name.contains(STOCK) -> 3
        name.contains(STOCK) -> 6 // gizli stok harita: üzerine çizmek yerine paylaşımlı kardeşi tercih et
        else -> 9
    }
}

object ClusterContentRegistry {
    @Volatile var content: (@Composable () -> Unit)? = null
    @Volatile var layout: ClusterLayout = ClusterLayout.MAP
    @Volatile var profile: ClusterSizeProfile = ClusterSizeProfile.INCH_10_25
    @Volatile var activity: WeakReference<ClusterMirrorActivity>? = null
}

class ClusterPresentationManager(private val activity: ComponentActivity) {
    private val dm: DisplayManager? = activity.getSystemService(DisplayManager::class.java)
    private var presentation: Presentation? = null

    private val _active = MutableStateFlow<ShowResult?>(null)
    val active: StateFlow<ShowResult?> = _active.asStateFlow()

    fun listDisplays(layout: ClusterLayout): List<ClusterDisplayInfo> {
        val m = dm ?: return emptyList()
        val presentationIds = m.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).map { it.displayId }.toSet()
        return m.displays.filter { it.displayId != Display.DEFAULT_DISPLAY }.map { d ->
            val mode = d.mode
            val isP = d.displayId in presentationIds
            ClusterDisplayInfo(d.displayId, d.name ?: "?", mode.physicalWidth, mode.physicalHeight, isP,
                ClusterDisplayRanking.rank(d.name ?: "", isP, layout))
        }.sortedBy { it.rank }
    }

    fun show(
        displayId: Int,
        layout: ClusterLayout,
        profile: ClusterSizeProfile,
        fps: Int,
        content: @Composable () -> Unit,
    ): ShowResult {
        val display = dm?.getDisplay(displayId) ?: return ShowResult.Failed("Ekran #$displayId bulunamadı").also { _active.value = it }
        dismiss()
        val result = try {
            val p = Presentation(activity, display)
            val view = ComposeView(p.context).apply {
                setContent { DiLinkTheme { androidx.compose.runtime.CompositionLocalProvider(com.bivaydi.premium.core.ui.LocalOnCluster provides true) { ClusterViewport(layout, profile) { content() } } } }
            }
            p.setContentView(view)
            p.window?.let { w ->
                w.decorView.setViewTreeLifecycleOwner(activity)
                w.decorView.setViewTreeSavedStateRegistryOwner(activity)
                w.decorView.setViewTreeViewModelStoreOwner(activity)
                w.attributes = w.attributes.apply { preferredRefreshRate = fps.toFloat() }
            }
            p.show()
            presentation = p
            ShowResult.ViaPresentation(displayId)
        } catch (e: RuntimeException) {
            // InvalidDisplayException / SecurityException: DiAuto'nun yaptığı gibi activity fallback'i.
            presentation = null
            launchOnDisplay(displayId, layout, profile, content, e.message)
        }
        _active.value = result
        return result
    }

    private fun launchOnDisplay(
        displayId: Int, layout: ClusterLayout, profile: ClusterSizeProfile,
        content: @Composable () -> Unit, reason: String?,
    ): ShowResult = try {
        ClusterContentRegistry.content = content
        ClusterContentRegistry.layout = layout
        ClusterContentRegistry.profile = profile
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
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
        runCatching { presentation?.dismiss() }
        presentation = null
        ClusterContentRegistry.activity?.get()?.finish()
        ClusterContentRegistry.activity = null
        _active.value = null
    }
}

@Composable
fun ClusterViewport(layout: ClusterLayout, profile: ClusterSizeProfile, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        when (layout) {
            ClusterLayout.MAP -> {
                val areaH = maxHeight * (480f / 720f)
                val w = maxWidth * profile.scale
                val h = areaH * profile.scale
                val top = maxHeight * (144f / 720f) + (areaH - h) / 2
                Box(Modifier.align(Alignment.TopCenter).padding(top = top).size(w, h)) { content() }
            }
            ClusterLayout.SIMPLE -> {
                val areaW = maxWidth * (600f / 1920f)
                val w = areaW * profile.scale
                val h = maxHeight * profile.scale
                Box(Modifier.align(Alignment.CenterEnd).padding(end = (areaW - w) / 2).size(w, h)) { content() }
            }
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
                        ClusterViewport(ClusterContentRegistry.layout, ClusterContentRegistry.profile) { c() }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (ClusterContentRegistry.activity?.get() === this) ClusterContentRegistry.activity = null
        super.onDestroy()
    }
}
