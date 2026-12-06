package com.bivaydi.premium.feature.navigation.vision

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.view.TextureView
import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * AR ön kamerası için [LocalAiEngine] kaynağı (geriye uyumlu API). Yalnız [runWhileVisible] etkinken
 * (AR ekranı görünür, gerçek kamera karesi var) TextureView'dan küçük kare (480×270) ana iş parçacığında alınır
 * ve motora verilir; motor istemiyorsa (hız tavanı, ısı/bellek duraklatması, hata) kare hiç alınmaz.
 * Çıkarım motorun özel düşük öncelikli iş parçacığında yapılır. Araca hiçbir komut göndermez.
 */
class VisionEngine(context: Context, val sourceId: String = LocalAiEngine.SOURCE_AR_FRONT) {
    val engine: LocalAiEngine = LocalAiEngine.get(context)
    val modelState: StateFlow<ModelState> get() = engine.modelState

    /** Bu kaynağın sonuçları: araç kutuları, ≈ mesafe (TAHMİN), şerit uydurması. */
    val result: StateFlow<VisionResult> = engine.resultFor(sourceId)

    /** Motor durumu (ısı koruması, hızlandırıcı, devre dışı…). */
    val status: StateFlow<AiStatus> get() = engine.status

    /** AR ekranındaki ufuk kalibrasyonu (0.2..0.7). */
    @Volatile var horizonFraction: Float = 0.42f

    /** Model yoksa arka planda indirmeyi başlatır / haftalık güncellemeyi denetler (engellemez). */
    fun prepare() = engine.prepare()

    /**
     * İptal edilene kadar çalışır (Compose'da LaunchedEffect içinden). [view] her karede çağrılır;
     * görünür ve hazır bir TextureView döndürmüyorsa o kare atlanır. Çıkınca kaynak ayrılır; son kaynaksa
     * yorumlayıcı kapanır.
     */
    suspend fun runWhileVisible(view: () -> TextureView?) = withContext(Dispatchers.Main.immediate) {
        val handle = engine.attach(sourceId)
        val grab = Bitmap.createBitmap(LocalAiEngine.FRAME_W, LocalAiEngine.FRAME_H, Bitmap.Config.ARGB_8888)
        try {
            while (coroutineContext.isActive) {
                if (!engine.wantsFrame(sourceId)) {
                    delay(engine.suggestedDelayMs().coerceAtMost(250L))
                    continue
                }
                val ok = grab(view(), grab) &&
                    engine.offer(grab, SystemClock.elapsedRealtimeNanos(), sourceId, FrameOptions(horizonFraction = horizonFraction))
                delay(if (ok) engine.suggestedDelayMs() else IDLE_MS)
            }
        } finally {
            handle.close()
            grab.recycle()
        }
    }

    /** Ana iş parçacığında: görünür ve hazır TextureView'dan kareyi [into] içine kopyalar. */
    private fun grab(tv: TextureView?, into: Bitmap): Boolean {
        if (tv == null || !tv.isAttachedToWindow || !tv.isAvailable || !tv.isShown) return false
        if (tv.windowVisibility != View.VISIBLE || tv.width == 0 || tv.height == 0) return false
        return try {
            tv.getBitmap(into)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Kare alınamadı", t)
            false
        }
    }

    companion object {
        private const val TAG = "BivaydiVision"
        const val FRAME_W = LocalAiEngine.FRAME_W
        const val FRAME_H = LocalAiEngine.FRAME_H
        private const val IDLE_MS = 500L
    }
}
