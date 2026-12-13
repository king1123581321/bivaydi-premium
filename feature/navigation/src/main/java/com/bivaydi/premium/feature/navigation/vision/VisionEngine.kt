package com.bivaydi.premium.feature.navigation.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import android.view.TextureView
import android.view.View
import com.bivaydi.premium.core.vehicle.camera.PreviewFit
import com.bivaydi.premium.core.vehicle.camera.ProducerTransform
import com.bivaydi.premium.core.vehicle.camera.FrameStats
import com.bivaydi.premium.core.vehicle.camera.PreviewCorruptionMetric
import com.bivaydi.premium.core.vehicle.camera.PreviewHealthTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Önizleme sağlığı olayı: bu kameranın bu boyutu bozuk göründü / temiz çalıştığı doğrulandı. */
data class PreviewHealthEvent(val cameraId: String, val width: Int, val height: Int, val event: PreviewHealthTracker.Event)

/**
 * AR ön kamerası için [LocalAiEngine] kaynağı (geriye uyumlu API). Yalnız [runWhileVisible] etkinken
 * (AR ekranı görünür, gerçek kamera karesi var) TextureView'dan küçük kare ana iş parçacığında alınır.
 *
 * - **Dik görüntü**: `TextureView.getBitmap` görünümün dönüşüm matrisini UYGULAMAZ (ham tampon, gerilmiş). Model
 *   ters/yan görüntüde işe yaramaz; bu yüzden kare, ekrandakiyle AYNI dönüşümle ([PreviewFit.values]: dönüş +
 *   center-crop) 480×270'e çizilir. Böylece kutular/şeritler doğrudan görünüm koordinatlarına oturur.
 * - **Önizleme sağlığı**: YZ durumundan bağımsız ~2/sn ham kare örneklenir ([PreviewCorruptionMetric]); bozukluk
 *   2 sn sürerse [previewEvents] üzerinden bildirilir (AR ekranı boyutu düşürür), 20 sn temizse "doğrulandı".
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

    @Volatile private var cameraId: String? = null
    @Volatile private var bufferW = 0
    @Volatile private var bufferH = 0
    @Volatile private var rotationDeg = 0
    @Volatile private var producer = ProducerTransform.IDENTITY
    private val coverage = CoverageTracker()
    private val health = PreviewHealthTracker()
    private val _previewEvents = MutableSharedFlow<PreviewHealthEvent>(extraBufferCapacity = 4)
    val previewEvents: SharedFlow<PreviewHealthEvent> = _previewEvents.asSharedFlow()

    /** Son önizleme ölçümü (tanılama sayfası). */
    @Volatile var lastFrameStats: FrameStats? = null
        private set

    /**
     * Ekrandaki kamera: kimlik, tampon boyutu (setDefaultBufferSize) ve kullanıcı dönüşü (saat yönü, 90'ın katı).
     * Kamera ya da boyut değişince önizleme sağlık izleyicisi sıfırlanır.
     */
    fun setCamera(
        cameraId: String?,
        bufferWidth: Int,
        bufferHeight: Int,
        rotationDegrees: Int,
        producerTransform: ProducerTransform = ProducerTransform.IDENTITY,
    ) {
        if (cameraId != this.cameraId || bufferWidth != bufferW || bufferHeight != bufferH) { health.reset(); coverage.reset() }
        this.cameraId = cameraId
        bufferW = bufferWidth
        bufferH = bufferHeight
        rotationDeg = rotationDegrees
        producer = producerTransform
    }

    /** Son kapsama ölçümü (tanılama): ham karenin kenarında boş/tek renk bant oranı. */
    @Volatile var lastCoverage: PreviewCoverage.Result? = null
        private set

    /** Model yoksa arka planda indirmeyi başlatır / haftalık güncellemeyi denetler (engellemez). */
    fun prepare() = engine.prepare()

    /**
     * İptal edilene kadar çalışır (Compose'da LaunchedEffect içinden). [view] her karede çağrılır;
     * görünür ve hazır bir TextureView döndürmüyorsa o kare atlanır. Çıkınca kaynak ayrılır; son kaynaksa
     * yorumlayıcı kapanır.
     */
    suspend fun runWhileVisible(view: () -> TextureView?) = withContext(Dispatchers.Main.immediate) {
        val handle = engine.attach(sourceId)
        val fw = LocalAiEngine.FRAME_W
        val fh = LocalAiEngine.FRAME_H
        // Ham kare: 0/180°'de 480×270, 90/270°'de 270×480 (dönünce ekran genişliği tamponun 480 örneğini kullanır).
        val rawLand = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
        var rawPort: Bitmap? = null
        val upright = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(upright)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val matrix = Matrix()
        val sample = IntArray(fw * fh)
        var nextHealthAt = 0L
        try {
            while (coroutineContext.isActive) {
                val now = SystemClock.elapsedRealtime()
                val wantAi = engine.wantsFrame(sourceId, now)
                val wantHealth = now >= nextHealthAt
                if (!wantAi && !wantHealth) {
                    delay(minOf(engine.suggestedDelayMs(), nextHealthAt - now, 250L).coerceAtLeast(16L))
                    continue
                }
                val tv = view()
                if (!ready(tv)) { delay(IDLE_MS); continue }
                tv!!
                val rot = rotationDeg
                // Ham kare görünüm oranında gerilir; dönüşte (90/270) görünen genişlik tamponun yüksekliğidir.
                val raw = if (rot % 180 == 0) rawLand else rawPort ?: Bitmap.createBitmap(fh, fw, Bitmap.Config.ARGB_8888).also { rawPort = it }
                if (!grab(tv, raw)) { delay(IDLE_MS); continue }
                if (wantHealth) {
                    nextHealthAt = now + HEALTH_PERIOD_MS
                    checkHealth(raw, sample, now)
                }
                var ok = false
                if (wantAi) {
                    uprightInto(raw, tv.width.toFloat(), tv.height.toFloat(), rot, canvas, matrix, paint)
                    ok = engine.offer(upright, SystemClock.elapsedRealtimeNanos(), sourceId, FrameOptions(horizonFraction = horizonFraction))
                }
                delay(if (ok) engine.suggestedDelayMs().coerceAtMost(HEALTH_PERIOD_MS) else 250L)
            }
        } finally {
            handle.close()
            rawLand.recycle()
            rawPort?.recycle()
            upright.recycle()
        }
    }

    /**
     * Ham (gerilmiş, dönmemiş) kareyi ekrandaki görüntüyle aynı biçimde çizer: ham → görünüm-gerilmiş koordinat →
     * [PreviewFit] (germeyi geri al, üretici dönüşümü, döndür, center-crop) → 480×270. Sonuç: görünümün gösterdiği bölge, dik.
     */
    private fun uprightInto(raw: Bitmap, viewW: Float, viewH: Float, rot: Int, canvas: Canvas, m: Matrix, paint: Paint) {
        val bw = if (bufferW > 0) bufferW else 1920
        val bh = if (bufferH > 0) bufferH else 1080
        // Ekrandaki TextureView matrisiyle aynı saf fonksiyon (ArNavigationScreen → CameraTransform.matrix).
        val v = PreviewFit.values(viewW, viewH, bw, bh, rot, 0, producer)
        val fit = Matrix().apply { setValues(floatArrayOf(v[0], v[1], v[2], v[3], v[4], v[5], 0f, 0f, 1f)) }
        m.reset()
        m.setScale(viewW / raw.width, viewH / raw.height)
        m.postConcat(fit)
        m.postScale(LocalAiEngine.FRAME_W / viewW, LocalAiEngine.FRAME_H / viewH)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(raw, m, paint)
    }

    /** Ham kareden her 3. pikseli alıp bozulma ölçütünü arka planda hesaplar; olay varsa yayınlar. */
    private suspend fun checkHealth(raw: Bitmap, buf: IntArray, nowMs: Long) {
        val cam = cameraId ?: return
        val w = raw.width
        val h = raw.height
        try {
            raw.getPixels(buf, 0, w, 0, 0, w, h)
        } catch (t: Throwable) {
            return
        }
        val sw = w / 3
        val sh = h / 3
        var measured: PreviewCoverage.Result? = null
        val stats = withContext(Dispatchers.Default) {
            val small = IntArray(sw * sh)
            for (y in 0 until sh) for (x in 0 until sw) small[y * sw + x] = buf[(y * 3) * w + x * 3]
            // Kapsama: HAL karenin yalnız bir kısmını dolduruyorsa (kenarda tek renk boş bant) ekranda "yarım/kayık" görünür.
            measured = runCatching { PreviewCoverage.analyze(small, sw, sh, rowStep = 1) }.getOrNull()
            runCatching { PreviewCorruptionMetric.analyze(small, sw, sh) }.getOrNull()
        } ?: return
        lastFrameStats = stats
        val cov = measured ?: PreviewCoverage.Result(0f, 0f, false)
        lastCoverage = cov
        val bw = bufferW
        val bh = bufferH
        if (coverage.onSample(nowMs, cov.partial) && bw > 0 && bh > 0) {
            Log.w(TAG, "Önizleme kareyi doldurmuyor ($cam ${bw}x$bh): $cov")
            engine.noteCamera("Kamera $cam ${bw}×$bh görüntüsü karenin yalnız bir kısmını dolduruyor (${cov.describe()}); daha küçük boyuta geçiliyor")
            _previewEvents.tryEmit(PreviewHealthEvent(cam, bw, bh, PreviewHealthTracker.Event.CORRUPT))
            return
        }
        val ev = health.onSample(nowMs, stats.verdict) ?: return
        if (bw <= 0 || bh <= 0) return
        if (ev == PreviewHealthTracker.Event.CORRUPT) {
            Log.w(TAG, "Önizleme bozuk görünüyor ($cam ${bw}x$bh): $stats")
            engine.noteCamera("Kamera $cam ${bw}×$bh önizlemesi bozuk (şerit/sürtünme, anizotropi %.1f); daha küçük boyuta geçiliyor".format(stats.anisotropy))
        }
        _previewEvents.tryEmit(PreviewHealthEvent(cam, bw, bh, ev))
    }

    private fun ready(tv: TextureView?): Boolean {
        if (tv == null || !tv.isAttachedToWindow || !tv.isAvailable || !tv.isShown) return false
        return tv.windowVisibility == View.VISIBLE && tv.width > 0 && tv.height > 0
    }

    /** Ana iş parçacığında: görünür ve hazır TextureView'dan ham kareyi [into] içine kopyalar. */
    private fun grab(tv: TextureView, into: Bitmap): Boolean = try {
        tv.getBitmap(into)
        true
    } catch (t: Throwable) {
        Log.w(TAG, "Kare alınamadı", t)
        false
    }

    companion object {
        private const val TAG = "BivaydiVision"
        const val FRAME_W = LocalAiEngine.FRAME_W
        const val FRAME_H = LocalAiEngine.FRAME_H
        private const val IDLE_MS = 500L
        private const val HEALTH_PERIOD_MS = 500L
    }
}
