package com.bivaydi.premium.core.vehicle.camera

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF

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

object CameraTransform {
    /**
     * TextureView için ortalanmış "doldur" (center-crop) dönüşüm matrisi.
     * [bufferW]×[bufferH] kameranın verdiği kare (genelde yatay), [degrees] saat yönünde dönüş.
     */
    fun matrix(viewW: Float, viewH: Float, bufferW: Int, bufferH: Int, degrees: Int): Matrix {
        val m = Matrix()
        if (viewW <= 0f || viewH <= 0f || bufferW <= 0 || bufferH <= 0) return m
        val cx = viewW / 2f
        val cy = viewH / 2f
        val rot = CameraRotationStore.normalize(degrees)
        // Döndükten sonra ekranda görünen görüntünün boyutu
        val (imgW, imgH) = if (rot % 180 == 0) bufferW.toFloat() to bufferH.toFloat() else bufferH.toFloat() to bufferW.toFloat()
        // TextureView kareyi görünüme gerer; önce bu germeyi geri al (görüntüyü gerçek oranına getir),
        // sonra döndür, sonra görünümü dolduracak kadar büyüt.
        val view = RectF(0f, 0f, viewW, viewH)
        val unrotated = if (rot % 180 == 0) RectF(0f, 0f, imgW, imgH) else RectF(0f, 0f, imgH, imgW)
        unrotated.offset(cx - unrotated.centerX(), cy - unrotated.centerY())
        m.setRectToRect(view, unrotated, Matrix.ScaleToFit.FILL)
        m.postRotate(rot.toFloat(), cx, cy)
        val scale = maxOf(viewW / imgW, viewH / imgH)
        m.postScale(scale, scale, cx, cy)
        return m
    }
}
