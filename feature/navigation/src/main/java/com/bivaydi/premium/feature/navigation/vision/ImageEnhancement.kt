package com.bivaydi.premium.feature.navigation.vision

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.PowerManager
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.bivaydi.premium.core.vehicle.camera.EnhanceSmoother
import com.bivaydi.premium.core.vehicle.camera.ImageEnhanceMode
import com.bivaydi.premium.core.vehicle.camera.ImageEnhanceStore
import com.bivaydi.premium.core.vehicle.camera.ImageEnhancer
import com.bivaydi.premium.core.vehicle.camera.LumaStats
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * AR kamera görüntüsüne hafif iyileştirme uygular (Ayarlar → AR kamera → "Görüntü iyileştirme": Kapalı / Otomatik /
 * Güçlü). Yapay zekâ ile netleştirme DEĞİLDİR: ~0,7 sn'de bir 64×36 küçük kareden parlaklık yüzdelikleri ölçülür,
 * [ImageEnhancer] renk matrisi hesaplar, TextureView'ın katman boyasına verilir (GPU bileşiminde uygulanır; kamera
 * kare hızını düşürmez). Isı SEVERE ve üstünde kendini kapatır, MODERATE'te Güçlü → Otomatik.
 * Model girdisini bilerek değiştirmez: getBitmap katman boyasını içerse bile değişiklik yalnız parlaklık/kontrasttır.
 *
 * @return etkin mod (tanılama/rozet için).
 */
@Composable
fun ImageEnhancementEffect(enabled: Boolean, textureView: () -> TextureView?): ImageEnhanceMode {
    val ctx = LocalContext.current
    val store = remember { ImageEnhanceStore.get(ctx.applicationContext) }
    val mode by store.mode.collectAsState()
    var thermal by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val pm = ctx.getSystemService(PowerManager::class.java)
        val l = PowerManager.OnThermalStatusChangedListener { thermal = it }
        runCatching {
            thermal = pm?.currentThermalStatus ?: 0
            pm?.addThermalStatusListener(ctx.mainExecutor, l)
        }
        onDispose { runCatching { pm?.removeThermalStatusListener(l) } }
    }
    val effective = ImageEnhancer.effectiveMode(mode, thermal)
    val viewNow by rememberUpdatedState(textureView)
    LaunchedEffect(enabled, effective) {
        val smoother = EnhanceSmoother()
        if (!enabled || effective == ImageEnhanceMode.OFF) {
            runCatching { viewNow()?.setLayerPaint(null) }
            return@LaunchedEffect
        }
        val bmp = Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888)
        val px = IntArray(SAMPLE_W * SAMPLE_H)
        var applied: TextureView? = null
        var lastMatrix: FloatArray? = null
        try {
            while (isActive) {
                val tv = viewNow()
                if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
                    val stats = runCatching {
                        tv.getBitmap(bmp)
                        bmp.getPixels(px, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H)
                        LumaStats.of(px)
                    }.getOrNull()
                    // Kare okunamazsa (karanlık/kapalı) hedef özdeş: filtre yavaşça söner.
                    val p = smoother.update(ImageEnhancer.target(effective, stats))
                    val m = if (p.isIdentity) null else p.colorMatrix()
                    // Yalnız anlamlı değişimde boyayı yenile (gereksiz geçersiz kılma yok).
                    if (tv !== applied || changed(lastMatrix, m)) {
                        tv.setLayerPaint(m?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
                        applied = tv
                        lastMatrix = m
                    }
                }
                delay(PERIOD_MS)
            }
        } finally {
            runCatching { applied?.setLayerPaint(null) }
            bmp.recycle()
        }
    }
    return if (enabled) effective else ImageEnhanceMode.OFF
}

private fun changed(a: FloatArray?, b: FloatArray?): Boolean {
    if (a == null || b == null) return a !== b
    for (i in a.indices) if (kotlin.math.abs(a[i] - b[i]) > (if (i % 5 == 4) 1.5f else 0.015f)) return true
    return false
}

private const val SAMPLE_W = 64
private const val SAMPLE_H = 36
private const val PERIOD_MS = 700L
