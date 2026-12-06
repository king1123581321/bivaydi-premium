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
    fun centerCrop(viewW: Float, viewH: Float, bufferW: Int, bufferH: Int, degrees: Int): FloatArray {
        if (viewW <= 0f || viewH <= 0f || bufferW <= 0 || bufferH <= 0) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
        val rot = CameraRotationStore.normalize(degrees)
        // 90'ın katlarında kesin değerler (kayan nokta kalıntısı olmadan).
        val (cos, sin) = when (rot) {
            90 -> 0f to 1f
            180 -> -1f to 0f
            270 -> 0f to -1f
            else -> 1f to 0f
        }
        val bw = bufferW.toFloat()
        val bh = bufferH.toFloat()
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

object CameraTransform {
    /**
     * TextureView için ortalanmış "doldur" (center-crop), en-boy korumalı dönüşüm matrisi ([CameraFit.centerCrop]).
     * [bufferW]×[bufferH] kameranın verdiği kare (`setDefaultBufferSize` ile aynı), [degrees] saat yönünde dönüş.
     */
    fun matrix(viewW: Float, viewH: Float, bufferW: Int, bufferH: Int, degrees: Int): Matrix {
        val v = CameraFit.centerCrop(viewW, viewH, bufferW, bufferH, degrees)
        return Matrix().apply { setValues(floatArrayOf(v[0], v[1], v[2], v[3], v[4], v[5], 0f, 0f, 1f)) }
    }
}
