package com.bivaydi.premium.feature.navigation.vision

import kotlin.math.floor

/**
 * TFLite_Detection_PostProcess çıktılarını çözer (saf Kotlin).
 * Sınıf ve skor tensörleri aynı şekle ([1,N]) sahip olduğundan hangisinin hangisi olduğu değerlerden
 * anlaşılır: sınıflar tam sayı değerlidir, skorlar 0..1 aralığında kesirlidir.
 */
object DetectionDecoder {

    /**
     * [a] ve [b] adaylarından hangisi sınıf dizisi? true → a sınıf, false → b sınıf, null → karar verilemedi
     * (ör. hiç tespit yok ya da her iki dizi de sıfır).
     */
    fun firstIsClasses(a: FloatArray, b: FloatArray, count: Int): Boolean? {
        val n = count.coerceIn(0, minOf(a.size, b.size))
        if (n == 0) return null
        val sa = classLikeness(a, n)
        val sb = classLikeness(b, n)
        if (sa == sb) return null
        return sa > sb
    }

    /** Tam sayı olma oranı + 1'den büyük değer bonusu (skor asla > 1 olamaz). */
    private fun classLikeness(v: FloatArray, n: Int): Double {
        var integral = 0
        var aboveOne = false
        for (i in 0 until n) {
            val x = v[i]
            if (x == floor(x)) integral++
            if (x > 1.0001f) aboveOne = true
        }
        return integral.toDouble() / n + if (aboveOne) 1.0 else 0.0
    }

    /**
     * @param boxes [N][4] = ymin, xmin, ymax, xmax (normalize)
     */
    fun decode(
        boxes: Array<FloatArray>,
        classes: FloatArray,
        scores: FloatArray,
        count: Int,
        minScore: Float,
        imageWidthPx: Int,
        imageHeightPx: Int,
        horizonFraction: Float,
        estimator: DistanceEstimator,
        maxResults: Int = 12,
        /** Hayvanlar ([VehicleClass.ANIMAL]) dahil mi (yalnız Nöbetçi); kapalıyken "izlenmeyen sınıf" sayılır. */
        includeAnimals: Boolean = false,
        onUnknownClass: ((Int) -> Unit)? = null,
    ): List<Detection> {
        val n = count.coerceIn(0, minOf(boxes.size, classes.size, scores.size))
        val out = ArrayList<Detection>(n)
        for (i in 0 until n) {
            val s = scores[i]
            if (s.isNaN() || s < minScore) continue
            val id = Math.round(classes[i])
            val cls = VehicleClass.fromCocoId(id)?.takeIf { includeAnimals || it != VehicleClass.ANIMAL }
            if (cls == null) { onUnknownClass?.invoke(id); continue }
            val bb = boxes[i]
            if (bb.size < 4) continue
            val box = NBox(
                left = bb[1].coerceIn(0f, 1f),
                top = bb[0].coerceIn(0f, 1f),
                right = bb[3].coerceIn(0f, 1f),
                bottom = bb[2].coerceIn(0f, 1f),
            )
            if (box.width <= 0.005f || box.height <= 0.005f) continue
            val dist = estimator.estimate(cls, box, imageWidthPx, imageHeightPx, horizonFraction)
            out += Detection(cls, s, box, dist?.toFloat(), DistanceEstimator.isAheadInLane(box))
        }
        return out.sortedByDescending { it.score }.take(maxResults)
    }
}
