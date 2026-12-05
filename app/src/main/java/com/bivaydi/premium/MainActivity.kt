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
import androidx.core.content.ContextCompat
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

    private val container get() = (application as BivaydiApp).container
    private lateinit var cluster: ClusterPresentationManager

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
        val theme = ThemeConfigLoader.load(this)
        setContent {
            DiLinkTheme(theme) {
                BivaydiRoot(container = container, cluster = cluster, themeConfig = theme)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        cluster.dismiss()
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?) {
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
            i.getStringExtra("climate_pkg")?.let { st.setClimatePackage(it) }
            if (i.hasExtra("center_map")) st.setRingsCenterMap(i.getBooleanExtra("center_map", false))
            if (i.hasExtra("debug_visual")) com.bivaydi.premium.core.ui.VisualDebug.enabled = i.getBooleanExtra("debug_visual", false)
            // AR ekran modu (0 Kamera, 1 3D Harita, 2 Hibrit) — ArNavigationScreen'in kalıcı tercihi; ekran açılırken okunur.
            if (i.hasExtra("ar_mode")) {
                getSharedPreferences("bivaydi_ar", MODE_PRIVATE).edit()
                    .putInt("ar_mode", i.getIntExtra("ar_mode", 0).coerceIn(0, 2)).apply()
            }
            i.getStringExtra("tab")?.let { TabRequests.pending.value = it }
        }
    }

    private fun requestMissingPermissions() {
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
    }
}
