package com.bivaydi.premium.feature.navigation.vision

import kotlin.math.abs

/**
 * Görüntü YZ'sinin saf (Android'siz) veri modelleri. Tüm koordinatlar kareye göre normalize: 0..1,
 * x soldan sağa, y yukarıdan aşağıya.
 */

/** İzlenen COCO sınıfları (EfficientDet-Lite0 0 tabanlı sınıf kimlikleri) + tipik gerçek genişlik (m). */
enum class VehicleClass(val cocoId: Int, val label: String, val realWidthM: Double) {
    PERSON(0, "yaya", 0.5),
    BICYCLE(1, "bisiklet", 0.8),
    CAR(2, "araç", 1.8),
    MOTORCYCLE(3, "motosiklet", 0.8),
    BUS(5, "otobüs", 2.5),
    TRUCK(7, "kamyon", 2.5),
    /**
     * COCO hayvan sınıfları (14 kuş … 23 zürafa) tek sınıfta toplanır. Yalnız [FrameOptions.includeAnimals] açık
     * kaynaklarda (Nöbetçi) yayınlanır; AR/sürüş yardımı bunları görmez (davranış değişmez).
     */
    ANIMAL(16, "hayvan", 0.6);

    companion object {
        private val byId = entries.associateBy { it.cocoId }
        val ANIMAL_COCO_IDS = 14..23
        fun fromCocoId(id: Int): VehicleClass? = byId[id] ?: if (id in ANIMAL_COCO_IDS) ANIMAL else null
    }
}

data class NPoint(val x: Float, val y: Float)

data class NBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
}

data class Detection(
    val cls: VehicleClass,
    val score: Float,
    val box: NBox,
    /** Tek kameradan TAHMİNİ mesafe (m); makul değilse null. */
    val distanceM: Float?,
    val aheadInLane: Boolean,
)

/** Şerit çizgisi uydurması: x = a·y² + b·y + c (normalize koordinatlar), [yTop]..[yBottom] aralığında geçerli. */
data class LaneFit(
    val a: Double,
    val b: Double,
    val c: Double,
    val yTop: Float,
    val yBottom: Float,
    val confidence: Float,
) {
    fun xAt(y: Double): Double = a * y * y + b * y + c

    fun polyline(samples: Int = 12): List<NPoint> {
        if (samples < 2 || yBottom <= yTop) return emptyList()
        return (0 until samples).map { i ->
            val y = yTop + (yBottom - yTop) * i / (samples - 1).toFloat()
            NPoint(xAt(y.toDouble()).toFloat(), y)
        }
    }
}

data class VisionResult(
    val detections: List<Detection> = emptyList(),
    val laneLeft: List<NPoint> = emptyList(),
    val laneRight: List<NPoint> = emptyList(),
    val laneConfidence: Float = 0f,
    val inferenceMs: Long = 0L,
    val leftFit: LaneFit? = null,
    val rightFit: LaneFit? = null,
    /** Motor çalışıyor ve en az bir kare işlendi mi. */
    val running: Boolean = false,
) {
    /**
     * [yNorm] satırında iki şerit çizgisinin ortasının kare merkezinden yatay sapması (normalize; + sağ).
     * İki taraf da yoksa ya da şerit geometrisi tutarsızsa null.
     */
    fun laneCenterOffsetAt(yNorm: Float): Float? {
        val l = leftFit ?: return null
        val r = rightFit ?: return null
        val y = yNorm.toDouble()
        // Uydurmanın biraz dışına (özellikle aşağı, kaput tarafına) çıkmaya izin ver.
        val top = minOf(l.yTop, r.yTop) - 0.05f
        if (yNorm < top || yNorm > 1.05f) return null
        val xl = l.xAt(y)
        val xr = r.xAt(y)
        if (xr - xl < 0.05) return null
        val off = ((xl + xr) / 2.0 - 0.5).toFloat()
        return if (abs(off) > 0.45f) null else off
    }

    companion object {
        val EMPTY = VisionResult()
    }
}

/** Görüntü ↔ yol düzlemi dönüşümleri (ArProjector ile aynı pinhole/ufuk varsayımı). */
object LaneGeometry {
    /**
     * Ekrandaki [dxNorm] yatay sapmayı, [yNorm] satırındaki yol düzleminde metreye çevirir.
     * Pinhole: x_px = f·X/Z, y_px − ufuk = f·h/Z ⇒ X = dx_px · h / (y_px − ufuk) (odak uzaklığı sadeleşir).
     */
    fun lateralMeters(
        dxNorm: Float,
        yNorm: Float,
        horizonFraction: Float,
        widthPx: Float,
        heightPx: Float,
        cameraHeightM: Double,
    ): Double? {
        val dy = (yNorm - horizonFraction) * heightPx
        if (dy < 4f || widthPx <= 0f) return null
        return dxNorm * widthPx * cameraHeightM / dy
    }
}
