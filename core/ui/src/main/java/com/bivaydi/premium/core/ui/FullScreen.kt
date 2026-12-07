package com.bivaydi.premium.core.ui

import android.app.Activity
import android.util.DisplayMetrics
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** "Tam ekran" sonucunun durumu (Ayarlar'da gösterilir). */
enum class FullScreenStatus(val text: String) {
    Off("Kapalı · aracın üst ve alt çubukları görünür"),
    Checking("Denetleniyor…"),
    Hidden("Açık · sistem çubukları gizli (kenardan kaydırınca kısa süre görünür)"),
    Blocked("Araç kendi çubuklarını gizlemeye izin vermiyor"),
    MultiWindow("Uygulama bölünmüş pencerede; tam ekran yalnız tek pencerede uygulanır"),
}

/**
 * Sürükleyici tam ekran (Ayarlar → "Tam ekran", varsayılan AÇIK). Yalnız kendi penceremizi etkiler; araca komut yok.
 *  - Sistem çubukları gizlenir, kenardan kaydırınca geçici görünür ([WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE]);
 *    kesik (çentik) alanına da çizilir (SHORT_EDGES).
 *  - İçerik tüm alanı kullanır: çubuklar gizliyken inset'leri sıfırdır, pencere tam ekranı kaplar. decorFitsSystemWindows
 *    BİLİNÇLİ OLARAK true kalır: uygulama klavye için manifestteki `adjustResize`'a dayanır (imePadding yok); false yapmak
 *    arama/mesaj alanlarını klavyenin altında bırakırdı. Geçici (kaydırınca görünen) çubuklar Android 11+'da içeriğin
 *    üstüne biner, yerleşimi oynatmaz. Gizlenemeyen çubuk inset olarak kalırsa içerik yine onların arasında çizilir.
 *  - Odak / devam etme anında yeniden uygulanır (diyalog, sistem penceresi sonrası çubuklar geri gelebilir).
 *  - DiLink'te BYD'nin üst/alt çubukları uygulamaların gizleyemediği ayrı bir sistem penceresi olabilir: uygulamadan sonra
 *    pencere boyu ekranın gerçek boyuyla ve çubuk görünürlüğüyle karşılaştırılır ([classify]); gizlenemediyse
 *    [FullScreenStatus.Blocked] yayınlanır (Ayarlar'da gösterilir).
 */
object FullScreen {
    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _status = MutableStateFlow(FullScreenStatus.Checking)
    val status: StateFlow<FullScreenStatus> = _status.asStateFlow()

    /** Gerçek ekran ile pencere arasında yok sayılan fark (px; yuvarlama). */
    const val TOLERANCE_PX = 4

    /** Saf karar (birim testli). Boyutlar px; 0/negatif = henüz yerleşmedi. */
    fun classify(
        enabled: Boolean,
        multiWindow: Boolean,
        statusBarVisible: Boolean,
        navigationBarVisible: Boolean,
        windowWidth: Int,
        windowHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
        tolerancePx: Int = TOLERANCE_PX,
    ): FullScreenStatus = when {
        !enabled -> FullScreenStatus.Off
        multiWindow -> FullScreenStatus.MultiWindow
        windowWidth <= 0 || windowHeight <= 0 || displayWidth <= 0 || displayHeight <= 0 -> FullScreenStatus.Checking
        statusBarVisible || navigationBarVisible -> FullScreenStatus.Blocked
        windowWidth < displayWidth - tolerancePx || windowHeight < displayHeight - tolerancePx -> FullScreenStatus.Blocked
        else -> FullScreenStatus.Hidden
    }

    /** Pencereye uygula (MainActivity: onCreate / onResume / odak / ayar değişince). Hızlı ve tekrar çağrılabilir. */
    fun apply(window: Window, on: Boolean) {
        _enabled.value = on
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            if (_status.value == FullScreenStatus.Off) _status.value = FullScreenStatus.Checking
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            _status.value = FullScreenStatus.Off
        }
        val mode = if (on) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        val attrs = window.attributes
        if (attrs.layoutInDisplayCutoutMode != mode) {
            attrs.layoutInDisplayCutoutMode = mode
            window.attributes = attrs
        }
    }

    /** Uygulamadan ~1 sn sonra: gerçekten gizlendi mi? (Ana iş parçacığı; pencere yerleşmiş olmalı.) */
    fun evaluate(activity: Activity) {
        if (!_enabled.value) { _status.value = FullScreenStatus.Off; return }
        val window = activity.window ?: return
        val decor = window.decorView
        val insets = ViewCompat.getRootWindowInsets(decor)
        val statusVisible = insets?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: false
        val navVisible = insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: false
        val dm = DisplayMetrics()
        runCatching {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay.getRealMetrics(dm)
        }
        val s = classify(
            enabled = true, multiWindow = activity.isInMultiWindowMode,
            statusBarVisible = statusVisible, navigationBarVisible = navVisible,
            windowWidth = decor.width, windowHeight = decor.height,
            displayWidth = dm.widthPixels, displayHeight = dm.heightPixels,
        )
        _status.value = s
    }

    /** Diyalog pencereleri kendi çubuk durumunu taşır: tam ekran açıksa onlarda da gizle. */
    fun hideBarsIn(window: Window) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** Compose diyaloğunun içinde çağrılır: tam ekran açıksa diyalog penceresinde de sistem çubukları gizlenir. */
@Composable
fun FullScreenDialogEffect() {
    val view = LocalView.current
    val on by FullScreen.enabled.collectAsState()
    LaunchedEffect(on, view) {
        if (on) (view.parent as? DialogWindowProvider)?.window?.let { runCatching { FullScreen.hideBarsIn(it) } }
    }
}
