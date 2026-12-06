package com.bivaydi.premium.carlink

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.Window
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.feature.navigation.ArAutoController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Yakalama sonucu: başarılıysa [bytes], değilse [error] (Türkçe). */
data class Capture(val bytes: ByteArray?, val error: String?, val note: String? = null)

/**
 * Uzaktan Tanılama yakalamaları — YALNIZ bu uygulamanın kendi penceresi, kendi kamera karesi ve kendi süreç günlüğü.
 * Başka uygulamanın ekranı/verisi okunmaz (PixelCopy yalnız verilen Window'u kopyalar; logcat `--pid` ile süzülür).
 */
object CarLinkCaptures {
    const val MAX_WIDTH = 1280
    const val QUALITY = 70
    const val LOG_LINES = 2000
    private const val MAX_LOG_BYTES = 1_500_000

    // ---------------------------------------------------------------- ekran görüntüsü

    /** Pencerenin PixelCopy kopyası (API 26+), en çok 1280 px genişlik, WebP q70. Ana iş parçacığında başlatılır. */
    suspend fun screenshot(window: Window?): Capture {
        val w = window ?: return Capture(null, "Pencere yok (uygulama ön planda değil ya da gösterge bağlı değil)")
        val bmp = withContext(Dispatchers.Main) {
            val decor = w.peekDecorView() ?: return@withContext null
            val srcW = decor.width
            val srcH = decor.height
            if (srcW <= 0 || srcH <= 0 || !decor.isAttachedToWindow) return@withContext null
            val scale = if (srcW > MAX_WIDTH) MAX_WIDTH.toFloat() / srcW else 1f
            val dst = Bitmap.createBitmap((srcW * scale).toInt().coerceAtLeast(1), (srcH * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            withTimeoutOrNull(4_000L) {
                suspendCancellableCoroutine<Bitmap?> { cont ->
                    try {
                        // PixelCopy hedef bitmap boyutuna kendisi ölçekler.
                        PixelCopy.request(w, dst, { result ->
                            if (cont.isActive) cont.resume(if (result == PixelCopy.SUCCESS) dst else null)
                        }, Handler(Looper.getMainLooper()))
                    } catch (e: IllegalArgumentException) {
                        // Pencerenin yüzeyi yok (ör. henüz çizilmedi).
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        } ?: return Capture(null, "Ekran kopyalanamadı (pencere yüzeyi yok ya da PixelCopy hatası)")
        return withContext(Dispatchers.Default) {
            try { Capture(webp(bmp), null) } finally { bmp.recycle() }
        }
    }

    @Suppress("DEPRECATION")
    fun webp(bmp: Bitmap): ByteArray = ByteArrayOutputStream().also { out ->
        val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        bmp.compress(fmt, QUALITY, out)
    }.toByteArray()

    fun jpeg(bmp: Bitmap): ByteArray = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray()

    // ---------------------------------------------------------------- kamera

    /** AR'nin seçtiği kamera (yoksa ilk Camera2 kamerası). */
    fun frontCameraId(context: Context, cameras: CameraRepository): Pair<String, Int>? {
        val list = cameras.cameras()
        val saved = context.getSharedPreferences(ArAutoController.PREFS, Context.MODE_PRIVATE).getString(ArAutoController.KEY_CAMERA, null)
        val info = list.firstOrNull { it.id == saved } ?: list.firstOrNull() ?: return null
        return info.id to CameraRotationStore(context.applicationContext).get(info.id, info.sensorOrientation)
    }

    /**
     * Ön (AR/dashcam) kamera karesi. Paylaşılan kamera açıksa sahibine DOKUNULMAZ: ekrandaki en büyük kamera
     * TextureView'ından kare kopyalanır. Kamera boştaysa [DashcamLoopController.captureStill] tek kare alıp bırakır.
     */
    suspend fun frontCamera(context: Context, dashcam: DashcamLoopController, cameras: CameraRepository, activity: Activity?, owner: Any): Capture {
        val s = dashcam.state.value
        if (s is DashcamState.Previewing || s is DashcamState.Recording) {
            val bmp = withContext(Dispatchers.Main) { grabLargestTexture(activity) }
                ?: return Capture(null, "Kamera başka bir ekranda/görevde kullanımda ve ekranda görünmüyor (ör. Nöbetçi kaydı); kare alınamadı")
            return withContext(Dispatchers.Default) {
                try { Capture(jpeg(bmp), null, "ekrandaki kamera görünümünden") } finally { bmp.recycle() }
            }
        }
        val (id, rotation) = withContext(Dispatchers.IO) { frontCameraId(context, cameras) } ?: return Capture(null, "Kamera bulunamadı")
        return still(dashcam, id, rotation, owner)
    }

    /** Boştaki kameradan tek kare (sahip kuralına uyar), döndürülüp ölçeklenmiş JPEG q70. */
    suspend fun still(dashcam: DashcamLoopController, cameraId: String, rotationDeg: Int, owner: Any): Capture {
        val raw = withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<Pair<ByteArray?, String?>> { cont ->
                dashcam.captureStill(cameraId, owner) { b, e -> if (cont.isActive) cont.resume(b to e) }
            }
        } ?: (null to "Zaman aşımı")
        val bytes = raw.first ?: return Capture(null, raw.second ?: "Kare alınamadı")
        return withContext(Dispatchers.Default) {
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext Capture(null, "JPEG çözülemedi")
            val out = scaleAndRotate(decoded, rotationDeg)
            try { Capture(jpeg(out), null, "kamera $cameraId") } finally { if (out !== decoded) out.recycle(); decoded.recycle() }
        }
    }

    private fun scaleAndRotate(src: Bitmap, rotationDeg: Int): Bitmap {
        val rot = ((rotationDeg % 360) + 360) % 360
        val rotatedW = if (rot == 90 || rot == 270) src.height else src.width
        val scale = if (rotatedW > MAX_WIDTH) MAX_WIDTH.toFloat() / rotatedW else 1f
        if (rot == 0 && scale == 1f) return src
        val m = Matrix().apply { postScale(scale, scale); postRotate(rot.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /** Ana iş parçacığında: etkinliğin görünüm ağacındaki en büyük, hazır TextureView'dan kare (en çok 1280 px). */
    private fun grabLargestTexture(activity: Activity?): Bitmap? {
        val root = activity?.window?.peekDecorView() ?: return null
        val all = mutableListOf<TextureView>()
        fun walk(v: View) {
            if (v is TextureView && v.isAvailable && v.isShown && v.width > 0 && v.height > 0) all += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        val tv = all.maxByOrNull { it.width.toLong() * it.height } ?: return null
        val scale = if (tv.width > MAX_WIDTH) MAX_WIDTH.toFloat() / tv.width else 1f
        return runCatching { tv.getBitmap((tv.width * scale).toInt(), (tv.height * scale).toInt()) }.getOrNull()
    }

    // ---------------------------------------------------------------- logcat

    /** Yalnız BU sürecin son 2000 satırı (`logcat -d -t 2000 --pid=<pid>`). Gizli bilgiler maskelenir. */
    suspend fun logcat(secrets: List<String>): Capture = withContext(Dispatchers.IO) {
        val pid = android.os.Process.myPid()
        try {
            val p = ProcessBuilder("logcat", "-d", "-t", LOG_LINES.toString(), "--pid=$pid", "-v", "threadtime")
                .redirectErrorStream(true).start()
            val bytes = p.inputStream.use { ins ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val n = ins.read(chunk); if (n < 0) break
                    if (buf.size() < MAX_LOG_BYTES) buf.write(chunk, 0, minOf(n, MAX_LOG_BYTES - buf.size()))
                }
                buf.toByteArray()
            }
            if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroy()
            val text = LogRedactor.redact(bytes.toString(Charsets.UTF_8), secrets)
            Capture(("# bivaydi logcat · pid $pid · son $LOG_LINES satır\n" + text).toByteArray(Charsets.UTF_8), null)
        } catch (e: Exception) {
            Capture(null, "logcat okunamadı: ${e.javaClass.simpleName}")
        }
    }
}
