package com.bivaydi.premium.feature.navigation.assist

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.scene.SceneColors
import com.bivaydi.premium.core.ui.scene.SurroundScene
import com.bivaydi.premium.core.ui.scene.SurroundSceneView
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.feature.navigation.vision.LocalAiEngine
import com.bivaydi.premium.feature.navigation.vision.VisionResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Sahne verisi 10 Hz'de yeniden kurulur; çizim ayrıca ≤ 30 kare/sn ([SurroundSceneView]). */
private const val SCENE_TICK_MS = 100L

/** Ayarlardaki sahne anahtarları → [SceneToggles]. */
@Composable
fun rememberSceneToggles(settings: AppSettings): SceneToggles {
    val lead by settings.driveSceneLead.collectAsState()
    val ped by settings.driveScenePedestrian.collectAsState()
    val lane by settings.driveSceneLane.collectAsState()
    val bs by settings.driveSceneBlindSpot.collectAsState()
    val wx by settings.driveSceneWeather.collectAsState()
    return SceneToggles(lead = lead, pedestrian = ped, lane = lane, blindSpot = bs, weather = wx)
}

/**
 * Canlı [SurroundScene]: AR ön kameranın YAYINLANAN tespitlerini (yalnız okur; kamerayı/modeli açmaz) + GPS hızı +
 * sinyal + kör nokta + hava. Kamera akmıyorsa sahne yalnız yol + hız olur.
 */
@Composable
fun rememberSurroundScene(state: VehicleState, weatherCode: Int?, toggles: SceneToggles): SurroundScene {
    val context = LocalContext.current
    val engine = remember { LocalAiEngine.get(context.applicationContext) }
    val results = remember(engine) { engine.resultFor(LocalAiEngine.SOURCE_AR_FRONT) }
    val builder = remember { SurroundSceneBuilder() }
    val latestState by rememberUpdatedState(state)
    val latestWeather by rememberUpdatedState(weatherCode)
    val latestToggles by rememberUpdatedState(toggles)
    var scene by remember { mutableStateOf(SurroundScene.EMPTY) }

    LaunchedEffect(results) {
        var last: VisionResult = VisionResult.EMPTY
        var lastAtMs: Long? = null
        launch {
            results.collect { r ->
                if (r !== last) { last = r; lastAtMs = SystemClock.elapsedRealtime() }
            }
        }
        while (isActive) {
            val now = SystemClock.elapsedRealtime()
            val s = latestState
            val trusted = !s.isDemo
            scene = builder.build(
                SceneInput(
                    timestampMs = now,
                    speedKmh = s.displaySpeedKmh,
                    turnSignal = s.snapshot.turnSignal,
                    vision = last,
                    visionAgeMs = lastAtMs?.let { now - it },
                    // Kör nokta: demo verisinde yalnız "Demo" etiketli sahnede görünür (gerçek gibi sunulmaz).
                    blindSpotLeft = s.snapshot.blindSpotLeft,
                    blindSpotRight = s.snapshot.blindSpotRight,
                    weatherCode = latestWeather,
                    isDemo = !trusted,
                ),
                latestToggles,
            )
            delay(com.bivaydi.premium.core.vehicle.perf.RuntimePace.thermalScaled(SCENE_TICK_MS)) // ısınmada 5 / 3,3 Hz
        }
    }
    return scene
}

/** Görüntü YZ'nin ısı durumuna göre sahne çizim hızı (≤ 30; kritikte durağan). */
@Composable
fun rememberSceneFps(): Int {
    val context = LocalContext.current
    val engine = remember { LocalAiEngine.get(context.applicationContext) }
    val status by engine.status.collectAsState()
    return SceneFps.forThermal(status.thermal)
}

/** Orta ekran: tam alan Sürüş sahnesi (vites D'de otomatik geçiş ayarı varsayılan KAPALI). */
@Composable
fun DriveSceneScreen(
    state: VehicleState,
    weatherCode: Int?,
    settings: AppSettings,
    night: Boolean,
    modifier: Modifier = Modifier,
) {
    val scene = rememberSurroundScene(state, weatherCode, rememberSceneToggles(settings))
    val fps = rememberSceneFps()
    Box(modifier.clip(RoundedCornerShape(24.dp))) {
        SurroundSceneView(scene, night, Modifier.fillMaxSize(), compact = false, maxFps = fps)
        // Uyarı satırı alttayken not gizlenir (dar bölmede üst üste binmesin).
        if (com.bivaydi.premium.core.ui.scene.SceneTexts.alertCaption(scene) == null) Text(
            "Tahmine dayalı görsel uyarılar · mesafeler ≈",
            style = textStyle(14.sp, FontWeight.Medium, SceneColors.of(night).secondaryText),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 20.dp),
        )
    }
}

/**
 * Gösterge (kadran) katman yuvasına takılan sahne. Hız BYD göstergesinde zaten varsa [showSpeed] = false verilebilir.
 * Yalnız görsel; ses çalmaz.
 */
@Composable
fun DriveSceneClusterLayer(
    state: VehicleState,
    weatherCode: Int?,
    settings: AppSettings,
    night: Boolean,
    modifier: Modifier = Modifier,
    showSpeed: Boolean = true,
) {
    val scene = rememberSurroundScene(state, weatherCode, rememberSceneToggles(settings))
    val fps = rememberSceneFps()
    SurroundSceneView(scene, night, modifier, compact = true, maxFps = fps, showSpeed = showSpeed)
}
