package com.bivaydi.premium.link

import android.graphics.Bitmap
import android.media.Image
import android.os.SystemClock
import com.bivaydi.premium.core.vehicle.camera.FrameAnalyzer
import com.bivaydi.premium.core.vehicle.dashcam.YuvFrameConverter
import org.webrtc.CapturerObserver
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference

/**
 * Paylaşılan kamera denetleyicisinin (DashcamLoopController) ekransız YUV akışını WebRTC karesine çevirir.
 * Kamerayı kendisi AÇMAZ: tek oturum kuralı denetleyicide; bu sınıf yalnız [FrameAnalyzer] olarak takılır.
 * En çok [fps] kare/sn; I420'ye kopya (pixelStride 1/2 düzlemler). Dönüş VideoFrame'e işlenir (telefon dik görür).
 */
class RemoteCameraFeed(private val fps: Int = 15) : FrameAnalyzer {
    override val maxWidth: Int get() = 960

    @Volatile var observer: CapturerObserver? = null
    @Volatile var rotationDeg: Int = 0
    @Volatile var frames: Long = 0
        private set
    @Volatile var lastFrameAtMs: Long = 0
        private set
    private var lastSentMs = 0L
    private val snapshotWaiter = AtomicReference<((ByteArray?) -> Unit)?>(null)

    override fun onImage(image: Image, cameraId: String) {
        val now = SystemClock.elapsedRealtime()
        snapshotWaiter.getAndSet(null)?.let { cb -> cb(runCatching { toJpeg(image) }.getOrNull()) }
        val obs = observer ?: return
        if (now - lastSentMs < 1000L / fps.coerceIn(1, 30)) return
        lastSentMs = now
        val w = image.width
        val h = image.height
        val buf = JavaI420Buffer.allocate(w, h)
        try {
            val p = image.planes
            copyPlane(p[0].buffer, p[0].rowStride, p[0].pixelStride, w, h, buf.dataY, buf.strideY)
            copyPlane(p[1].buffer, p[1].rowStride, p[1].pixelStride, (w + 1) / 2, (h + 1) / 2, buf.dataU, buf.strideU)
            copyPlane(p[2].buffer, p[2].rowStride, p[2].pixelStride, (w + 1) / 2, (h + 1) / 2, buf.dataV, buf.strideV)
        } catch (t: Throwable) {
            buf.release()
            return
        }
        val frame = VideoFrame(buf, normalizedRotation(), System.nanoTime())
        try {
            obs.onFrameCaptured(frame)
            frames++
            lastFrameAtMs = now
        } finally {
            frame.release()
        }
    }

    /** Sonraki karenin dik JPEG'i (anlık görüntü). Kare gelmezse çağıran zaman aşımı uygular. */
    fun requestSnapshot(cb: (ByteArray?) -> Unit) {
        snapshotWaiter.getAndSet(cb)?.invoke(null)
    }

    fun cancelSnapshot() { snapshotWaiter.getAndSet(null)?.invoke(null) }

    private fun normalizedRotation(): Int = (((rotationDeg / 90) * 90) % 360 + 360) % 360

    private fun toJpeg(image: Image): ByteArray? {
        val rot = normalizedRotation()
        val upW = if (rot % 180 == 0) image.width else image.height
        val upH = if (rot % 180 == 0) image.height else image.width
        val scale = minOf(1f, 1280f / maxOf(upW, upH))
        val dw = (upW * scale).toInt().coerceAtLeast(2)
        val dh = (upH * scale).toInt().coerceAtLeast(2)
        val px = IntArray(dw * dh)
        val p = image.planes
        val planes = YuvFrameConverter.Planes(
            p[0].buffer, p[0].rowStride, p[0].pixelStride,
            p[1].buffer, p[2].buffer, p[1].rowStride, p[1].pixelStride,
        )
        if (!YuvFrameConverter.convert(planes, image.width, image.height, rot, px, dw, dh)) return null
        val bmp = Bitmap.createBitmap(px, dw, dh, Bitmap.Config.ARGB_8888)
        return try {
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    private fun copyPlane(src: ByteBuffer, rowStride: Int, pixelStride: Int, w: Int, h: Int, dst: ByteBuffer, dstStride: Int) {
        val s = src.duplicate()
        val d = dst.duplicate()
        if (pixelStride == 1) {
            val row = ByteArray(w)
            for (y in 0 until h) {
                val off = y * rowStride
                if (off >= s.limit()) break
                s.position(off)
                val n = minOf(w, s.remaining())
                s.get(row, 0, n)
                d.position(y * dstStride)
                d.put(row, 0, n)
            }
        } else {
            val lim = s.limit()
            for (y in 0 until h) {
                val base = y * rowStride
                val out = y * dstStride
                for (x in 0 until w) {
                    val i = base + x * pixelStride
                    if (i >= lim) break
                    d.put(out + x, s.get(i))
                }
            }
        }
    }
}
