package com.bivaydi.premium.core.vehicle.camera

import android.content.Context
import android.graphics.Matrix

/**
 * Kamera görüntüsü dönüşü. Araç kameraları yönlerini telefonlardaki gibi bildirmeyebilir;
 * varsayılan [CameraInfo.sensorOrientation], kullanıcı AR ekranındaki "döndür" düğmesiyle 90°'lik
 * adımlarla düzeltir ve seçim kamera başına saklanır. Önizleme ve dashcam kaydı aynı değeri kullanır.
 */
class CameraRotationStore(context: Context) {
    private val prefs = context.getSharedPreferences("bivaydi_camera", Context.MODE_PRIVATE)
    fun get(cameraId: String, default: Int): Int = normalize(prefs.getInt("rot_$cameraId", default))
    fun set(cameraId: String, degrees: Int) { prefs.edit().putInt("rot_$cameraId", normalize(degrees)).apply() }

    companion object {
        fun normalize(d: Int): Int = (((d / 90) * 90) % 360 + 360) % 360
    }
}

/**
 * Kamera önizlemesinin ekrana sığdırma matematiği (saf Kotlin, birim testli; Android `Matrix` yok).
 *
 * TextureView, kamera karesini ([bufferW]×[bufferH]) hiçbir oran gözetmeden görünüm dikdörtgenine GERER. Doğru görüntü için:
 *  1. germeyi geri al: içerik, görünüm merkezinde gerçek kare oranına (bufferW×bufferH) getirilir,
 *  2. saat yönünde [degrees] (90'ın katı) döndür: 90/270'te görünen genişlik/yükseklik yer değiştirir,
 *  3. tek tip ölçekle görünümü TAM doldur (center-crop): fazlası iki yandan eşit kırpılır; siyah şerit ya da basıklık kalmaz.
 *
 * Dönüş: Android `Matrix.setValues` sırasıyla ilk 6 değer `[scaleX, skewX, transX, skewY, scaleY, transY]`
 * (x' = a·x + b·y + tx, y' = c·x + d·y + ty).
 */
object CameraFit {
    fun centerCrop(viewW: Float, viewH: Float, bufferW: Int, bufferH: Int, degrees: Int): FloatArray =
        centerCropContent(viewW, viewH, bufferW.toFloat(), bufferH.toFloat(), degrees)

    /**
     * [contentW]×[contentH]: görünüme gerilen içeriğin gerçek piksel boyutu (görünümün x / y ekseni boyunca).
     * Üretici dönüşümü yoksa kare boyutunun kendisi; bkz. [ProducerTransform.contentSize].
     */
    fun centerCropContent(viewW: Float, viewH: Float, contentW: Float, contentH: Float, degrees: Int): FloatArray {
        if (viewW <= 0f || viewH <= 0f || !(contentW > 0f) || !(contentH > 0f)) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
        val bufferW = contentW
        val bufferH = contentH
        val rot = CameraRotationStore.normalize(degrees)
        // 90'ın katlarında kesin değerler (kayan nokta kalıntısı olmadan).
        val (cos, sin) = when (rot) {
            90 -> 0f to 1f
            180 -> -1f to 0f
            270 -> 0f to -1f
            else -> 1f to 0f
        }
        val bw = bufferW
        val bh = bufferH
        // Dönüş sonrası ekranda görünen görüntünün boyutu.
        val imgW = if (rot % 180 == 0) bw else bh
        val imgH = if (rot % 180 == 0) bh else bw
        // 1) germeyi geri al: görünüm → gerçek oranlı kare
        val dx = bw / viewW
        val dy = bh / viewH
        // 3) doldur: iki eksenden büyük olanı (center-crop)
        val s = maxOf(viewW / imgW, viewH / imgH)
        // L = s · R(rot) · diag(dx, dy); merkez etrafında
        val a = s * cos * dx
        val b = -s * sin * dy
        val c = s * sin * dx
        val d = s * cos * dy
        val cx = viewW / 2f
        val cy = viewH / 2f
        val tx = cx - (a * cx + b * cy)
        val ty = cy - (c * cx + d * cy)
        return floatArrayOf(a, b, tx, c, d, ty)
    }
}

/**
 * SurfaceTexture üreticisinin (Camera2 hizmeti) kareye uyguladığı dönüşümün özeti. Camera2, önizleme yüzeyine sensör
 * yönünü (sensorOrientation) kendisi uygulayabilir: 90/270'te içerik görünüme EKSENLERİ YER DEĞİŞMİŞ olarak gerilir;
 * HAL kırpma dikdörtgeni verirse karenin yalnız bir kısmı görünür. TextureView bu dönüşümü kendisi uygular
 * (getBitmap de dahil); [CameraFit] yalnız oranı doğru bilmelidir. Yönü DEĞİŞTİRMEZ (kullanıcının "Döndür" ayarı geçerli kalır).
 */
data class ProducerTransform(val swapsAxes: Boolean = false, val cropX: Float = 1f, val cropY: Float = 1f) {
    /** Görünüme gerilen içeriğin gerçek boyutu: (görünüm x ekseni boyunca, y ekseni boyunca) piksel. */
    fun contentSize(bufferW: Int, bufferH: Int): Pair<Float, Float> =
        if (swapsAxes) bufferH * cropX to bufferW * cropY else bufferW * cropX to bufferH * cropY

    /** Tanılama metni: "dönük 90°" / "kırpma 0,67×1,00"; özdeşse boş. */
    fun label(): String = buildList {
        if (swapsAxes) add("üretici 90° döndürüyor")
        if (cropX < 1f || cropY < 1f) add("kırpma %.2f×%.2f".format(cropX, cropY))
    }.joinToString(" · ")

    companion object {
        val IDENTITY = ProducerTransform()

        /**
         * GL 4×4 sütun-öncelikli doku matrisi (`SurfaceTexture.getTransformMatrix`): s' = m0·s + m4·t + m12,
         * t' = m1·s + m5·t + m13. Köşegen dışı baskınsa eksenler yer değiştirmiştir (90/270). Kırpma ölçekleri
         * [0,05..1]'e sıkıştırılır; %3'ten küçük kırpma (süzgeç payı) yok sayılır. Geçersiz/sıfır matris → [IDENTITY].
         */
        fun fromTextureMatrix(m: FloatArray): ProducerTransform {
            if (m.size < 16 || m.any { !it.isFinite() }) return IDENTITY
            val a = kotlin.math.abs(m[0])
            val b = kotlin.math.abs(m[4])
            val c = kotlin.math.abs(m[1])
            val d = kotlin.math.abs(m[5])
            if (a + b + c + d < 1e-3f) return IDENTITY
            val swap = (b + c) > (a + d)
            fun snap(v: Float) = if (v >= 0.97f) 1f else v.coerceIn(0.05f, 1f)
            return ProducerTransform(
                swapsAxes = swap,
                cropX = snap(if (swap) c else a),
                cropY = snap(if (swap) b else d),
            )
        }
    }
}

/**
 * Önizlemenin görünüme yerleşimi (saf; tek kaynak): ekrandaki TextureView matrisi VE model girdisi (VisionEngine) bunu
 * kullanır. Her zaman görünümü tam doldurur (center-crop), oranı korur; dönüş = kullanıcı "Döndür" − ekran dönüşü.
 */
object PreviewFit {
    fun totalRotation(userDegrees: Int, displayRotationDegrees: Int = 0): Int =
        CameraRotationStore.normalize(userDegrees - displayRotationDegrees)

    /** Android `Matrix.setValues` sırasıyla ilk 6 değer (bkz. [CameraFit]). */
    fun values(
        viewW: Float,
        viewH: Float,
        bufferW: Int,
        bufferH: Int,
        userDegrees: Int,
        displayRotationDegrees: Int = 0,
        producer: ProducerTransform = ProducerTransform.IDENTITY,
    ): FloatArray {
        if (bufferW <= 0 || bufferH <= 0) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
        val (cw, ch) = producer.contentSize(bufferW, bufferH)
        return CameraFit.centerCropContent(viewW, viewH, cw, ch, totalRotation(userDegrees, displayRotationDegrees))
    }
}

object CameraTransform {
    /**
     * TextureView için ortalanmış "doldur" (center-crop), en-boy korumalı dönüşüm matrisi ([CameraFit.centerCrop]).
     * [bufferW]×[bufferH] kameranın verdiği kare (`setDefaultBufferSize` ile aynı), [degrees] saat yönünde dönüş.
     */
    fun matrix(
        viewW: Float,
        viewH: Float,
        bufferW: Int,
        bufferH: Int,
        degrees: Int,
        producer: ProducerTransform = ProducerTransform.IDENTITY,
        displayRotationDegrees: Int = 0,
    ): Matrix {
        val v = PreviewFit.values(viewW, viewH, bufferW, bufferH, degrees, displayRotationDegrees, producer)
        return Matrix().apply { setValues(floatArrayOf(v[0], v[1], v[2], v[3], v[4], v[5], 0f, 0f, 1f)) }
    }
}
