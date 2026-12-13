package com.bivaydi.premium.feature.navigation.vision

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.os.SystemClock
import com.bivaydi.premium.core.vehicle.camera.FrameAnalyzer
import com.bivaydi.premium.core.vehicle.dashcam.NormBox
import com.bivaydi.premium.core.vehicle.dashcam.SentryDetection
import com.bivaydi.premium.core.vehicle.dashcam.SentryDetectorPort
import com.bivaydi.premium.core.vehicle.dashcam.SentryLabel
import com.bivaydi.premium.core.vehicle.dashcam.YuvFrameConverter
import java.io.ByteArrayOutputStream

/** COCO sınıfı → nöbetçi etiketi (saf, birim testli). */
object SentryLabels {
    fun of(cls: VehicleClass): SentryLabel = when (cls) {
        VehicleClass.PERSON -> SentryLabel.PERSON
        VehicleClass.ANIMAL -> SentryLabel.ANIMAL
        VehicleClass.BICYCLE, VehicleClass.CAR, VehicleClass.MOTORCYCLE, VehicleClass.BUS, VehicleClass.TRUCK -> SentryLabel.VEHICLE
    }

    fun map(dets: List<Detection>): List<SentryDetection> = dets.map { d ->
        SentryDetection(of(d.cls), d.score, NormBox(d.box.left, d.box.top, d.box.right, d.box.bottom))
    }
}

/**
 * Nöbetçi için cihaz üstü algılama: paylaşılan [LocalAiEngine] (aynı EfficientDet-Lite0 modeli, aynı hızlandırıcı
 * defteri, aynı [AiEventLog]) ayrı bir kaynak ([SOURCE]) olarak kullanılır. Ekransız dashcam oturumunun YUV karesi
 * AR ile aynı kuralla (saat yönü dönüş + center-crop) DİK 480×270'e çevrilir ([YuvFrameConverter]).
 *
 * Güç: park hâlinde en çok [MAX_FPS] kare/sn gönderilir (RateGovernor ısıda daha da düşürür). Sonuçlar yalnız
 * kayıt/uyarı içindir; araca hiçbir komut gitmez.
 */
class SentryVision(context: Context) : SentryDetectorPort {
    private val appContext = context.applicationContext
    /** Motor yalnız nöbetçi gerçekten izlemeye başlayınca oluşturulur (uygulama açılışında değil). */
    private val engine by lazy { LocalAiEngine.get(appContext) }

    private val snapLock = Any()
    private var snapPixels: IntArray? = null
    private var snapW = 0
    private var snapH = 0
    @Volatile private var snapAtMs = 0L

    override fun attach(): AutoCloseable = engine.attach(SOURCE)

    override fun analyzer(
        rotationFor: (String) -> Int,
        onResult: (cameraId: String, timeMs: Long, detections: List<SentryDetection>) -> Unit,
    ): FrameAnalyzer = object : FrameAnalyzer {
        override val maxWidth: Int = 960
        private var lastOfferMs = 0L
        private var lastResult: VisionResult? = null

        override fun onImage(image: Image, cameraId: String) {
            val now = SystemClock.elapsedRealtime()
            // Önce önceki karenin sonucunu ilet (sonuç akışı eşzamansız; ≤ 1 kare gecikme).
            val r = engine.resultFor(SOURCE).value
            if (r.running && r !== lastResult) {
                lastResult = r
                onResult(cameraId, now, SentryLabels.map(r.detections))
            }
            if (now - lastOfferMs < 1000L / MAX_FPS) return
            if (!engine.wantsFrame(SOURCE, now)) return
            val pl = image.planes
            if (pl.size < 3) return
            val planes = YuvFrameConverter.Planes(
                pl[0].buffer, pl[0].rowStride, pl[0].pixelStride,
                pl[1].buffer, pl[2].buffer, pl[1].rowStride, pl[1].pixelStride,
            )
            val rot = rotationFor(cameraId)
            val w = image.width
            val h = image.height
            val ok = engine.offer(object : AiImage {
                override val width: Int = w
                override val height: Int = h
                override fun readArgb(dst: IntArray, dstWidth: Int, dstHeight: Int): Boolean =
                    YuvFrameConverter.convert(planes, w, h, rot, dst, dstWidth, dstHeight)
            }, image.timestamp, SOURCE, FrameOptions.SENTRY)
            if (ok) lastOfferMs = now
            // Anlık görüntü için ~1 sn'de bir dik kopya (olay anında JPEG buradan).
            if (now - snapAtMs >= 1_000L) captureSnapshot(planes, w, h, rot, now)
        }
    }

    private fun captureSnapshot(p: YuvFrameConverter.Planes, w: Int, h: Int, rot: Int, now: Long) {
        val upW = if (rot % 180 == 0) w else h
        val upH = if (rot % 180 == 0) h else w
        val sw = minOf(SNAP_MAX_W, upW)
        val sh = (sw.toLong() * upH / upW).toInt().coerceAtLeast(1)
        synchronized(snapLock) {
            val buf = snapPixels?.takeIf { it.size == sw * sh } ?: IntArray(sw * sh)
            if (YuvFrameConverter.convert(p, w, h, rot, buf, sw, sh)) {
                snapPixels = buf; snapW = sw; snapH = sh; snapAtMs = now
            }
        }
    }

    override fun latestJpeg(maxWidth: Int, quality: Int): ByteArray? {
        val (px, w, h) = synchronized(snapLock) {
            val p = snapPixels ?: return null
            Triple(p.copyOf(), snapW, snapH)
        }
        if (SystemClock.elapsedRealtime() - snapAtMs > 10_000L) return null
        return runCatching {
            val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            val out = if (w > maxWidth) Bitmap.createScaledBitmap(bmp, maxWidth, (h.toLong() * maxWidth / w).toInt().coerceAtLeast(1), true) else bmp
            try {
                ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 95), it) }.toByteArray()
            } finally {
                if (out !== bmp) out.recycle()
                bmp.recycle()
            }
        }.getOrNull()
    }

    override fun statusText(): String {
        val s = engine.status.value
        return when (val m = engine.modelState.value) {
            is ModelState.Downloading -> "YZ: model indiriliyor"
            ModelState.Missing, is ModelState.Failed -> "YZ: model yok (yalnız kayıt + darbe)"
            is ModelState.Ready -> when (s.phase) {
                AiPhase.RUNNING -> "YZ: izliyor · ${s.accelerator?.label ?: "CPU"} · ${s.lastInferenceMs} ms"
                AiPhase.PAUSED_THERMAL -> "YZ: ısı koruması · duraklatıldı"
                AiPhase.PAUSED_MEMORY -> "YZ: bellek az · duraklatıldı"
                AiPhase.DISABLED -> "YZ: geçici olarak kapalı (hata) · kendiliğinden yeniden denenecek"
                else -> "YZ: başlatılıyor (${m.source.label} model)"
            }
        }
    }

    companion object {
        const val SOURCE = "sentry"
        const val MAX_FPS = 2
        private const val SNAP_MAX_W = 960
    }
}
