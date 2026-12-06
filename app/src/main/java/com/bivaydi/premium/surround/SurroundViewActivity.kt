package com.bivaydi.premium.surround

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.BivaydiApp
import com.bivaydi.premium.core.ui.DiLinkTheme
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.ThemeConfigLoader
import com.bivaydi.premium.core.ui.paletteFor
import com.bivaydi.premium.core.ui.rememberHour
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundController

/**
 * 360° Görüş ayrı bir etkinlikte açılır: kendi yaşam döngüsü kameraları kesin olarak bırakır
 * (arka plana geçince ya da kapatılınca), ana ekranın sekme yapısına dokunmaz.
 */
class SurroundViewActivity : ComponentActivity() {
    private lateinit var controller: SurroundController

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { controller.runProbe(false); controller.retryCameras() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        controller = SurroundController(this)
        val container = (application as BivaydiApp).container
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
        val theme = ThemeConfigLoader.load(this)
        setContent {
            DiLinkTheme(theme) {
                val appearance by container.settings.appearance.collectAsStateWithLifecycle()
                val state by container.vehicle.state.collectAsStateWithLifecycle()
                val palette = paletteFor(appearance, rememberHour())
                CompositionLocalProvider(LocalApplePalette provides palette) {
                    Box(Modifier.fillMaxSize().background(palette.background).padding(horizontal = 32.dp, vertical = 24.dp)) {
                        SurroundScreen(controller, state, onBack = { finish() }, modifier = Modifier.fillMaxSize())
                    }
                    // Uzaktan Tanılama açıkken bu ekranda da kalıcı çip.
                    com.bivaydi.premium.carlink.CarLinkChip(container.carLink) { }
                }
            }
        }
    }

    override fun onDestroy() {
        controller.release()
        super.onDestroy()
    }

    companion object {
        /** Sekme kimliği: `adb shell am start ... --es tab surround` bu ekranı açar (MainActivity yönlendirir). */
        const val TAB_ID = "surround"

        fun start(context: Context) {
            val i = Intent(context, SurroundViewActivity::class.java)
            if (context !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        }
    }
}
