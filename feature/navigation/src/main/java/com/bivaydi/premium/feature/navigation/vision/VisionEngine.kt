package com.bivaydi.premium.feature.navigation.vision

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.view.TextureView
import android.view.View
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * AR kamerası için cihaz üstü görüntü YZ döngüsü: en fazla 5 kare/sn, TextureView'dan küçük kare
 * (480×270) ana iş parçacığında hızlıca alınır, algılama + şerit uydurma Dispatchers.Default'ta yapılır.
 * Yalnızca [runWhileVisible] çağrısı etkinken (AR ekranı görünürken) ve model hazırken çalışır; durunca yorumlayıcı
 * serbest bırakılır. Araca hiçbir komut göndermez; sonuçlar yalnız görsel ipucudur.
 */
class VisionEngine(context: Context) {
    private val store = ModelStore.get(context)
    val modelState: StateFlow<ModelState> get() = store.state

    private val _result = MutableStateFlow(VisionResult.EMPTY)
    val result: StateFlow<VisionResult> = _result.asStateFlow()

    /** AR ekranındaki ufuk kalibrasyonu (0.2..0.7). */
    @Volatile var horizonFraction: Float = 0.42f

    /** Model yoksa arka planda indirmeyi başlatır / haftalık güncellemeyi denetler (engellemez). */
    fun prepare() = store.ensure()

    /**
     * İptal edilene kadar çalışır (Compose'da LaunchedEffect içinden). [view] her karede çağrılır;
     * görünür ve hazır bir TextureView döndürmüyorsa o kare atlanır.
     */
    suspend fun runWhileVisible(view: () -> TextureView?) {
        store.ensure()
        try {
            store.state.collectLatest { st ->
                when (st) {
                    is ModelState.Ready -> loop(st, view)
                    else -> _result.value = VisionResult.EMPTY
                }
            }
        } finally {
            _result.value = VisionResult.EMPTY
        }
    }

    private suspend fun loop(model: ModelState.Ready, view: () -> TextureView?) {
        val detector = try {
            withContext(Dispatchers.Default) { VehicleDetector.open(model.file) }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Log.w(TAG, "Yorumlayıcı açılamadı", t)
            _result.value = VisionResult.EMPTY
            return
        }
        val frame = Bitmap.createBitmap(FRAME_W, FRAME_H, Bitmap.Config.ARGB_8888)
        val lanes = LaneDetector()
        val smoother = LaneSmoother()
        val px = IntArray(FRAME_W * FRAME_H)
        val lum = IntArray(FRAME_W * FRAME_H)
        try {
            while (coroutineContext.isActive) {
                val t0 = SystemClock.elapsedRealtime()
                val grabbed = withContext(Dispatchers.Main.immediate) { grab(view(), frame) }
                if (!grabbed) {
                    delay(IDLE_MS)
                    continue
                }
                val horizon = horizonFraction
                val res = withContext(Dispatchers.Default) {
                    val ti = SystemClock.elapsedRealtime()
                    val dets = detector.detect(frame, horizon)
                    val inferMs = SystemClock.elapsedRealtime() - ti
                    frame.getPixels(px, 0, FRAME_W, 0, 0, FRAME_W, FRAME_H)
                    for (i in px.indices) {
                        val p = px[i]
                        // Rec.601 yaklaşık parlaklık
                        lum[i] = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
                    }
                    val lane = smoother.update(lanes.detect(lum, FRAME_W, FRAME_H, horizon))
                    VisionResult(
                        detections = dets,
                        laneLeft = lane.left?.polyline().orEmpty(),
                        laneRight = lane.right?.polyline().orEmpty(),
                        laneConfidence = lane.confidence,
                        inferenceMs = inferMs,
                        leftFit = lane.left,
                        rightFit = lane.right,
                        running = true,
                    )
                }
                _result.value = res
                val spent = SystemClock.elapsedRealtime() - t0
                delay((MIN_PERIOD_MS - spent).coerceAtLeast(20L))
            }
        } finally {
            detector.close()
            frame.recycle()
            _result.value = VisionResult.EMPTY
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
        const val FRAME_W = 480
        const val FRAME_H = 270
        /** ≤ 5 kare/sn (ısınma/pil). */
        private const val MIN_PERIOD_MS = 200L
        private const val IDLE_MS = 500L
    }
}
