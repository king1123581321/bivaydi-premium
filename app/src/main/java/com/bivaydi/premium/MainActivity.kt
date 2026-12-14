package com.bivaydi.premium

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bivaydi.premium.core.ui.FullScreen
import kotlinx.coroutines.launch
import com.bivaydi.premium.core.ui.DiLinkTheme
import com.bivaydi.premium.core.ui.ThemeConfigLoader
import com.bivaydi.premium.feature.launcher.ClusterPresentationManager
import com.bivaydi.premium.feature.navigation.RouteInbox
import com.bivaydi.premium.feature.navigation.RouteParser

/**
 * `configChanges` (manifest) sayesinde 16:9 ↔ 9:16 döner ekran geçişlerinde aktivite yeniden
 * oluşturulmaz; Compose yalnızca yeniden düzenlenir, durum kaybolmaz.
 */
class MainActivity : ComponentActivity() {

    private companion object {
        /** Tam ekran uygulandıktan sonra denetime kadar beklenen süre (sistem yerleşimi otursun). */
        const val FULLSCREEN_CHECK_MS = 900L
        /** Kaydırınca görünen çubuğun kendiliğinden kapanmadığı durumda yeniden gizleme gecikmesi. */
        const val REHIDE_MS = 3_000L
    }

    private val container get() = (application as BivaydiApp).container
    private lateinit var cluster: ClusterPresentationManager
    private var clusterWindowProvider: (() -> android.view.Window?)? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            container.onPermissionsChanged()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        cluster = ClusterPresentationManager(this)
        handleIntent(intent)
        requestMissingPermissions()
        // Göstergedeki pencere: Uzaktan Tanılama "screenshot cluster" isteği için (yalnız okuma).
        clusterWindowProvider = { cluster.window() }
        container.carLink.clusterWindowProvider = clusterWindowProvider
        setContent {
            // Uzaktan görünüm değişikliği (ui_override) ya da "Varsayılana dön" → tema yeniden yüklenir.
            val themeVersion by container.carLink.themeVersion.collectAsState()
            val theme = remember(themeVersion) { ThemeConfigLoader.load(this) }
            DiLinkTheme(theme) {
                BivaydiRoot(container = container, cluster = cluster, themeConfig = theme)
            }
        }
        // "Tam ekran" ayarı değişince hemen uygula (ilk değer de uygulanır).
        lifecycleScope.launch { container.settings.immersive.collect { applyFullScreen() } }
        installFirstFrameMark()
        installRehideWatcher()
    }

    /** Açılış ölçümü: ilk çizimden hemen önce (bkz. StartupTimeline, docs/performance.md). */
    private fun installFirstFrameMark() {
        val vto = window.decorView.viewTreeObserver
        vto.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                runCatching { window.decorView.viewTreeObserver.removeOnPreDrawListener(this) }
                StartupTimeline.firstFrame()
                return true
            }
        })
    }

    // ---- Kaydırınca görünen çubuk geri kapanmazsa yeniden gizle ----
    private val rehide = Runnable {
        if (!isFinishing && !isDestroyed && hasWindowFocus() && !FullScreen.probing) applyFullScreen()
    }

    /**
     * BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE ile çubuklar kaydırınca geçici görünür ve sistem kendisi kapatır; bazı
     * DiLink yazılımlarında kalıcı görünür kalabiliyor. Yerleşim değiştiğinde çubuk görünürse [REHIDE_MS] sonra
     * yeniden gizle (WebView tam ekran çıkışı, sheet/diyalog kapanışı dahil). Araç çubuğu gizlenemiyorsa (Blocked)
     * döngüye girmemek için uğraşmaz.
     */
    private fun installRehideWatcher() {
        val decor = window.decorView
        decor.viewTreeObserver.addOnGlobalLayoutListener {
            if (!container.settings.immersive.value || FullScreen.probing) return@addOnGlobalLayoutListener
            if (FullScreen.status.value == com.bivaydi.premium.core.ui.FullScreenStatus.Blocked) return@addOnGlobalLayoutListener
            val insets = androidx.core.view.ViewCompat.getRootWindowInsets(decor) ?: return@addOnGlobalLayoutListener
            val shown = insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.navigationBars()) ||
                insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            if (shown) {
                decor.removeCallbacks(rehide)
                decor.postDelayed(rehide, REHIDE_MS)
            }
        }
    }

    // ---- Tam ekran (yalnız kendi penceremiz; araca komut yok) ----
    private val evaluateFullScreen = Runnable { if (!isFinishing && !isDestroyed) FullScreen.evaluate(this) }

    /** Uygula + ~1 sn sonra gerçekten gizlendi mi denetle (BYD çubukları gizlenemeyebilir → Ayarlar'da gösterilir). */
    private fun applyFullScreen() {
        val on = container.settings.immersive.value
        runCatching { FullScreen.apply(window, on) }
        val decor = window.decorView
        decor.removeCallbacks(evaluateFullScreen)
        if (on) decor.postDelayed(evaluateFullScreen, FULLSCREEN_CHECK_MS)
    }

    override fun onResume() {
        super.onResume()
        applyFullScreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Diyalog / sistem penceresi / bildirim perdesi sonrası çubuklar geri gelebilir.
        if (hasFocus && !FullScreen.probing) applyFullScreen()
    }

    /** Otomasyonlar: direksiyon medya tuşu (yalnız bu tuşu dinleyen etkin akış varsa tüketilir). */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        container.automation.onKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        if (container.carLink.clusterWindowProvider === clusterWindowProvider) container.carLink.clusterWindowProvider = null
        cluster.dismiss()
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?) {
        // Başlatıcı kısayolu (uzun bas menüsü): otomasyon akışını çalıştır.
        intent?.getStringExtra(com.bivaydi.premium.automation.AutomationRunner.EXTRA_RUN)?.let { id ->
            intent.removeExtra(com.bivaydi.premium.automation.AutomationRunner.EXTRA_RUN)
            container.automation.press(id)
        }
        if (intent?.action == "android.hardware.usb.action.USB_DEVICE_ATTACHED") {
            TabRequests.pending.value = "bridge"
            return
        }
        RouteParser.parseDeepLink(intent?.dataString)?.let(RouteInbox::submit)
        // Ekran/tasarım seçimi (kısayollar ve otomatik ekran görüntüsü testleri için)
        intent?.let { i ->
            val st = container.settings
            if (i.hasExtra("appearance")) st.setAppearance(i.getIntExtra("appearance", 0))
            if (i.hasExtra("cluster_design")) st.setClusterDesign(i.getIntExtra("cluster_design", 0))
            if (i.hasExtra("hud_design")) st.setHudDesign(i.getIntExtra("hud_design", 0))
            if (i.hasExtra("hud_mirror")) st.setHudMirror(i.getBooleanExtra("hud_mirror", true))
            if (i.hasExtra("layout_park")) st.setLayout(0, i.getIntExtra("layout_park", 0))
            if (i.hasExtra("home_cockpit")) st.setHomeCockpit(i.getBooleanExtra("home_cockpit", false))
            // Tam ekran ve araç kontrol çubuğu (ekran görüntüsü testleri): --ez immersive false ; --es car_bar on|off
            if (i.hasExtra("immersive")) st.setImmersive(i.getBooleanExtra("immersive", true))
            when (i.getStringExtra("car_bar")?.lowercase()) {
                "on", "1", "true" -> com.bivaydi.premium.core.ui.CarBarStore.get(this).setEnabled(true)
                "off", "0", "false" -> com.bivaydi.premium.core.ui.CarBarStore.get(this).setEnabled(false)
            }
            // Klasik dock konumu: --es dock left | right | top | bottom
            when (i.getStringExtra("dock")?.lowercase()) {
                "bottom", "alt" -> st.setDockPosition(com.bivaydi.premium.core.ui.DockPosition.Bottom.index)
                "left", "sol", "side" -> st.setDockPosition(com.bivaydi.premium.core.ui.DockPosition.Left.index)
                "top", "ust", "üst" -> st.setDockPosition(com.bivaydi.premium.core.ui.DockPosition.Top.index)
                "right", "sag", "sağ" -> st.setDockPosition(com.bivaydi.premium.core.ui.DockPosition.Right.index)
            }
            // Uygulamaların üstünde göster: --es floating off | bubble | dock | pill
            when (i.getStringExtra("floating")?.lowercase()) {
                "off", "kapali" -> com.bivaydi.premium.floating.FloatingMode.Off
                "bubble", "balon" -> com.bivaydi.premium.floating.FloatingMode.Bubble
                "dock", "minidock" -> com.bivaydi.premium.floating.FloatingMode.MiniDock
                "pill", "hap" -> com.bivaydi.premium.floating.FloatingMode.InfoPill
                else -> null
            }?.let { m ->
                st.setFloatingMode(m.index)
                com.bivaydi.premium.floating.FloatingOverlay.sync(this)
            }
            // Duvar kâğıdı: --es wallpaper wp03 | none ; --ez wallpaper_auto false
            i.getStringExtra("wallpaper")?.let { com.bivaydi.premium.core.ui.WallpaperStore.get(this).select(it) }
            if (i.hasExtra("wallpaper_auto")) {
                com.bivaydi.premium.core.ui.WallpaperStore.get(this).setAutoDayNight(i.getBooleanExtra("wallpaper_auto", true))
            }
            i.getStringExtra("climate_pkg")?.let { st.setClimatePackage(it) }
            if (i.hasExtra("center_map")) st.setRingsCenterMap(i.getBooleanExtra("center_map", false))
            if (i.hasExtra("debug_visual")) com.bivaydi.premium.core.ui.VisualDebug.enabled = i.getBooleanExtra("debug_visual", false)
            // AR ekran modu (0 Kamera, 1 3D Harita, 2 Hibrit, 3 Otomatik) — ArNavigationScreen'in kalıcı tercihi; ekran açılırken okunur.
            if (i.hasExtra("ar_mode")) {
                getSharedPreferences("bivaydi_ar", MODE_PRIVATE).edit()
                    .putInt("ar_mode", i.getIntExtra("ar_mode", 3).coerceIn(0, 3)).apply()
            }
            // AR demo (simülasyon): ar_demo=true; ar_demo_hold_m=120 → dönüşe 120 m kala dondur (ekran görüntüsü), <0 → akan senaryo.
            if (i.hasExtra("ar_demo") || i.hasExtra("ar_demo_hold_m")) {
                val e = getSharedPreferences("bivaydi_ar", MODE_PRIVATE).edit()
                if (i.hasExtra("ar_demo")) e.putBoolean("ar_demo", i.getBooleanExtra("ar_demo", false))
                if (i.hasExtra("ar_demo_hold_m")) e.putInt("ar_demo_hold_m", i.getIntExtra("ar_demo_hold_m", -1))
                e.apply()
            }
            // IPTV görünümü (0 Tam ekran, 1 Orta) — ekran görüntüsü testleri için
            if (i.hasExtra("iptv_mode")) {
                val modes = com.bivaydi.premium.feature.media.iptv.IptvViewMode.entries
                container.iptv.setMode(modes[i.getIntExtra("iptv_mode", 0).coerceIn(0, modes.size - 1)])
            }
            if (i.getBooleanExtra("iptv_stop", false)) container.tv.stopAll()
            // Kokpit yuvaları (ekran görüntüsü testleri): --es cockpit_left drive|map|browser|… --es cockpit_right map|iptv|…
            // (geçersiz değer → varsayılan; biçim CockpitSlot) ; --es cockpit_pick left|right → yuva seçicisini açar.
            i.getStringExtra("cockpit_left")?.let { st.setCockpitLeftSlot(it.trim()) }
            i.getStringExtra("cockpit_right")?.let { st.setCockpitRightSlot(it.trim()) }
            when (i.getStringExtra("cockpit_pick")?.lowercase()) {
                "left", "sol" -> com.bivaydi.premium.feature.launcher.cockpit.CockpitSlotRequests.pick(
                    com.bivaydi.premium.feature.launcher.cockpit.CockpitSlotPosition.LEFT,
                )
                "right", "sag", "sağ" -> com.bivaydi.premium.feature.launcher.cockpit.CockpitSlotRequests.pick(
                    com.bivaydi.premium.feature.launcher.cockpit.CockpitSlotPosition.RIGHT,
                )
            }
            // Tarayıcı (ekran görüntüsü testleri): --es browser_url https://… (yeni sekme) ; --es browser_panel tabs|downloads|menu
            i.getStringExtra("browser_url")?.let { com.bivaydi.premium.feature.media.web.BrowserRequests.open(it) }
            i.getStringExtra("browser_panel")?.let { com.bivaydi.premium.feature.media.web.BrowserRequests.openPanel(it) }
            // Medya alt sekmesi (bildirim / ekran görüntüsü testleri): --es media_tab musicapp | now | youtube | music
            i.getStringExtra("media_tab")?.let { com.bivaydi.premium.feature.media.web.MediaWeb.request(it) }
            // Film & Dizi ayrıntı sayfası (ekran görüntüsü testleri): --es vod_detail curated:sintel
            i.getStringExtra("vod_detail")?.let { container.tv.openDetail(it) }
            // Bölünmüş ekran (kısayol / ekran görüntüsü testleri): --es split ar,iptv --ef split_ratio 0.6
            // [--es split_axis side|stack] (o anki ekran yönü için) ; --es split off → kapat.
            com.bivaydi.premium.split.SplitRequests.parse(
                i.getStringExtra("split"),
                if (i.hasExtra("split_ratio")) i.getFloatExtra("split_ratio", 0.5f) else null,
                i.getStringExtra("split_axis"),
            )?.let { com.bivaydi.premium.split.SplitRequests.pending.value = it }
            i.getStringExtra("tab")?.let { tab ->
                // 360° Görüş ayrı etkinliktir (kendi kamera yaşam döngüsü); sekme isteği onu açar.
                if (tab == com.bivaydi.premium.surround.SurroundViewActivity.TAB_ID) {
                    com.bivaydi.premium.surround.SurroundViewActivity.start(this)
                } else {
                    TabRequests.pending.value = tab
                }
            }
        }
    }

    private fun requestMissingPermissions() {
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            // AAOS'ta CAR_SPEED çalışma anı iznidir (yalnız hız OKUMA). İzin bu cihazda tanımlı değilse istenmez.
            val carSpeed = "android.car.permission.CAR_SPEED"
            if (runCatching { packageManager.getPermissionInfo(carSpeed, 0) }.isSuccess) add(carSpeed)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
    }
}
