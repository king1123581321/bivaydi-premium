package com.bivaydi.premium.core.vehicle.camera.surround

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Emülatör / test kaynağı: araç kamerası yokken aynı GL hattını (SurfaceTexture → OES doku → kâse) besler.
 *
 * Her "kamera", [rig] kalibrasyonuyla (varsayılan) ters izdüşümle üretilmiş balıkgözü görüntüsü verir:
 * 1 m'lik gri dama zemin, beyaz park çizgileri, sarı dur çizgisi, önde yaya geçidi. Üstüne aracın çevresinde
 * dolaşan turuncu bir işaret çizilir (hareket + eşleme gösterimi). Kameralar bilerek farklı pozlamadadır
 * (pozlama eşitlemesini göstermek için). Kalibrasyon kaydırıcıları varsayılandan uzaklaştıkça dikişlerin
 * kaydığı görülür: bu, izdüşüm matematiğinin kendi kendine sınamasıdır.
 *
 * Kare zaman damgaları: Canvas ile gönderilen kareler otomatik monoton zaman damgası alır.
 */
class SimulatedSurroundSource(
    private val rig: SurroundCalibration = SurroundCalibration.defaults(),
    private val width: Int = 640,
    private val height: Int = 400,
    private val fps: Int = 30,
) : SurroundCameraSource {
    override val kind = SurroundSourceKind.SIMULATION
    override val timestampsComparable: Boolean = true

    private val thread = HandlerThread("surround-sim").apply { start() }
    private val handler = Handler(thread.looper)

    private val _feeds = MutableStateFlow(SurroundPosition.entries.associateWith { FeedStatus(FeedHealth.OPENING, "Simülasyon") })
    override val feeds: StateFlow<Map<SurroundPosition, FeedStatus>> = _feeds.asStateFlow()

    /** Kopma testi: bu konumun kareleri gönderilmez (o çeyrek düz zemine solmalı). */
    @Volatile var droppedPosition: SurroundPosition? = null

    private val surfaces = HashMap<SurroundPosition, Surface>()
    private val bases = HashMap<SurroundPosition, Bitmap>()
    private var generation = 0
    @Volatile private var released = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 149, 0) }
    private val dst = Rect()

    override fun start(targets: Map<SurroundPosition, SurfaceTexture>) {
        if (released) return
        handler.post {
            closeSurfaces()
            val gen = ++generation
            dst.set(0, 0, width, height)
            targets.forEach { (p, st) ->
                try {
                    st.setDefaultBufferSize(width, height)
                    surfaces[p] = Surface(st)
                    if (bases[p] == null) bases[p] = renderBase(p)
                    _feeds.value = _feeds.value.toMutableMap().also { it[p] = FeedStatus(FeedHealth.STREAMING, "Simülasyon", width, height) }
                } catch (e: Exception) {
                    _feeds.value = _feeds.value.toMutableMap().also { it[p] = FeedStatus(FeedHealth.FAILED, "Simülasyon yüzeyi: ${e.message}") }
                }
            }
            val period = 1000L / fps.coerceIn(1, 60)
            // Kameralar arası küçük faz farkı: gerçek, serbest çalışan kameralar gibi.
            SurroundPosition.entries.forEachIndexed { i, p ->
                handler.postDelayed(object : Runnable {
                    override fun run() {
                        if (gen != generation || released) return
                        drawFrame(p)
                        handler.postDelayed(this, period)
                    }
                }, i * 4L)
            }
        }
    }

    private fun drawFrame(p: SurroundPosition) {
        if (droppedPosition == p) return
        val s = surfaces[p] ?: return
        val base = bases[p] ?: return
        var canvas: Canvas? = null
        try {
            val cv = s.lockCanvas(null)
            canvas = cv
            cv.drawBitmap(base, null, dst, paint)
            // Araç çevresinde elips üzerinde dolaşan işaret (12 sn'de bir tur).
            val t = (SystemClock.uptimeMillis() % 12_000L) / 12_000.0 * 2 * PI
            val wx = (4.2 * cos(t)).toFloat(); val wy = (2.7 * sin(t)).toFloat()
            val cal = rig.camera(p)
            val b = SurroundProjection.basis(cal)
            val uv = SurroundProjection.project(cal, b, width.toFloat() / height, wx, wy, 0.3f)
            if (uv != null) {
                val dx = wx - cal.xM; val dy = wy - cal.yM; val dz = 0.3f - cal.heightM
                val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.5f)
                val r = (0.35f / dist * cal.effectiveFocal * width).coerceIn(4f, 60f)
                cv.drawCircle(uv[0] * width, uv[1] * height, r, markerPaint)
            }
        } catch (_: Exception) {
            // Yüzey bırakılmış olabilir (yeniden başlatma sırasında): sessizce geç.
        } finally {
            val c = canvas
            if (c != null) runCatching { s.unlockCanvasAndPost(c) }
        }
    }

    /** Ters izdüşümle statik balıkgözü görüntüsü (küçük çözünürlük; ekranda büyütülür). */
    private fun renderBase(p: SurroundPosition): Bitmap {
        val w = 320; val h = 200
        val cal = rig.camera(p)
        val b = SurroundProjection.basis(cal)
        val aspect = w.toFloat() / h
        val exposure = when (p) { SurroundPosition.FRONT -> 1.0f; SurroundPosition.REAR -> 0.8f; SurroundPosition.LEFT -> 1.15f; SurroundPosition.RIGHT -> 0.9f }
        val px = IntArray(w * h)
        val maxTheta = Math.toRadians(cal.maxThetaDeg.toDouble()).toFloat()
        for (j in 0 until h) for (i in 0 until w) {
            val u = (i + 0.5f) / w; val v = (j + 0.5f) / h
            val ray = SurroundProjection.unproject(cal, b, aspect, u, v)
            // Görüntü dairesi dışı: siyah (gerçek balıkgözü gibi)
            val uu = if (cal.flipX) 1f - u else u
            val xd = (uu - cal.cx) / cal.effectiveFocal; val yd = (v - cal.cy) / (cal.effectiveFocal * aspect)
            if (sqrt(xd * xd + yd * yd) > maxTheta) { px[j * w + i] = Color.BLACK; continue }
            var rC: Float; var gC: Float; var bC: Float
            if (ray[2] < -0.02f) {
                val tHit = -cal.heightM / ray[2]
                val gx = cal.xM + ray[0] * tHit; val gy = cal.yM + ray[1] * tHit
                if (tHit > 40f) { rC = 0.55f; gC = 0.62f; bC = 0.70f } else {
                    val checker = ((floor(gx) + floor(gy)).toInt() and 1) == 0
                    val g = if (checker) 0.44f else 0.36f
                    rC = g; gC = g; bC = g * 1.04f
                    val parking = abs(abs(gy) - 1.35f) < 0.06f && abs(gx) < 6f
                    val stop = abs(gx + 4.2f) < 0.08f && abs(gy) < 2.5f
                    val cross = gx in 4.0f..5.0f && abs(gy) < 3f && (gy * 1.25f - floor(gy * 1.25f)) < 0.5f
                    if (parking || cross) { rC = 0.92f; gC = 0.92f; bC = 0.90f }
                    if (stop) { rC = 0.95f; gC = 0.78f; bC = 0.15f }
                }
            } else {
                val k = (ray[2] * 2f).coerceIn(0f, 1f)
                rC = 0.60f - 0.25f * k; gC = 0.68f - 0.2f * k; bC = 0.78f - 0.1f * k
            }
            // Basit vinyet (balıkgözü kenar kararması)
            val th = sqrt(xd * xd + yd * yd) / maxTheta
            val vig = 1f - 0.35f * th * th
            val e = exposure * vig
            px[j * w + i] = Color.rgb(
                (rC * e * 255f).toInt().coerceIn(0, 255),
                (gC * e * 255f).toInt().coerceIn(0, 255),
                (bC * e * 255f).toInt().coerceIn(0, 255),
            )
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun closeSurfaces() {
        surfaces.values.forEach { runCatching { it.release() } }
        surfaces.clear()
    }

    override fun stop() {
        handler.post {
            generation++
            closeSurfaces()
        }
    }

    override fun release() {
        if (released) return
        released = true
        handler.post {
            generation++
            closeSurfaces()
            bases.values.forEach { runCatching { it.recycle() } }
            bases.clear()
            thread.quitSafely()
        }
    }
}
