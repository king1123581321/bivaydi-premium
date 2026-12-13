package com.bivaydi.premium.feature.navigation.vision

import java.io.IOException
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Son işlem operatörü (TFLite_Detection_PostProcess) OLMAYAN EfficientDet modelleri için saf Kotlin çözücü.
 *
 * 2026-12-13 kök neden: storage.googleapis.com/mediapipe-models/…/efficientdet_lite0/int8/latest modeli iki ham çıktı
 * verir — skorlar `[1, 19206, 90]` (sigmoid uygulanmış) ve kutu kodları `[1, 19206, 4]` (ty, tx, th, tw). Eski kod
 * 4 çıktılı (kutu/sınıf/skor/sayı) model bekliyordu; her hızlandırıcıda "Çıktı tensörleri tanınamadı" ile açılamıyor,
 * 5 denemede "AI: devre dışı (hata)" oluyordu. Çapalar modelin DETECTOR_METADATA'sındaki sabit çapalarla birebir aynı
 * üretilir (seviye 3–7, 3 ölçek × 3 oran, anchor_scale 3; doğrulama: en büyük fark 1,4e-7).
 */
object EfficientDetAnchors {
    private val SCALES = floatArrayOf(1f, 1.2599211f, 1.587401f) // 2^0, 2^(1/3), 2^(2/3)
    private val RATIOS = floatArrayOf(1f, 2f, 0.5f) // genişlik / yükseklik

    /** automl: her seviyede boyut tavan(x/2). 320 → 40, 20, 10, 5, 3. */
    fun featureSizes(inputSize: Int, minLevel: Int = 3, maxLevel: Int = 7): IntArray {
        require(inputSize > 0 && minLevel in 1..maxLevel)
        var s = inputSize
        val out = ArrayList<Int>()
        for (level in 1..maxLevel) {
            s = (s + 1) / 2
            if (level >= minLevel) out += s
        }
        return out.toIntArray()
    }

    fun count(inputSize: Int, minLevel: Int = 3, maxLevel: Int = 7): Int =
        featureSizes(inputSize, minLevel, maxLevel).sumOf { it * it } * SCALES.size * RATIOS.size

    /**
     * Normalize çapalar, çapa başına 4 değer: [yMerkez, xMerkez, yükseklik, genişlik].
     * Sıra: seviye → satır (y) → sütun (x) → ölçek → oran (modelin çıktı sırası).
     */
    fun generate(inputSize: Int, anchorScale: Float = 3f, minLevel: Int = 3, maxLevel: Int = 7): FloatArray {
        val sizes = featureSizes(inputSize, minLevel, maxLevel)
        val out = FloatArray(count(inputSize, minLevel, maxLevel) * 4)
        var k = 0
        for (f in sizes) {
            for (y in 0 until f) for (x in 0 until f) {
                val yc = (y + 0.5f) / f
                val xc = (x + 0.5f) / f
                for (s in SCALES) for (r in RATIOS) {
                    val base = anchorScale * s / f
                    val sr = sqrt(r)
                    out[k++] = yc
                    out[k++] = xc
                    out[k++] = base / sr
                    out[k++] = base * sr
                }
            }
        }
        return out
    }
}

/** Model biçimi uyumsuz (tensör şekli/tipi): hızlandırıcıya bağlı değildir; zincirde başka hızlandırıcı denenmez. */
class ModelFormatException(message: String) : IOException(message)

/** Dedektör çıktı tensör düzeni (açılışta şekillerden belirlenir; saf). */
sealed interface DetectorOutputLayout {
    /** TFLite_Detection_PostProcess: kutular [1,M,4], sınıf/skor [1,M] (sırası değerlerden anlaşılır), sayı [1]. */
    data class PostProcess(val boxesIdx: Int, val countIdx: Int, val pairIdx: IntArray, val maxDet: Int) : DetectorOutputLayout {
        override fun toString() = "son işlemli: kutu #$boxesIdx, sayı #$countIdx, sınıf/skor ${pairIdx.contentToString()}, en çok $maxDet"
    }

    /** Ham EfficientDet: skorlar [1,N,C] (sigmoid), kutu kodları [1,N,4]. */
    data class Raw(val scoresIdx: Int, val boxesIdx: Int, val numBoxes: Int, val numClasses: Int) : DetectorOutputLayout

    companion object {
        /**
         * [shapes]: çıktı tensör şekilleri (dizin sırasıyla). Uyumsuzsa [ModelFormatException] (nedeni açık metinle;
         * AI çipinin altındaki satırda ve CarLink raporunda görünür).
         */
        fun recognize(shapes: List<IntArray>, inW: Int, inH: Int): DetectorOutputLayout {
            fun fmt() = shapes.joinToString { it.contentToString() }
            if (shapes.size == 2) {
                val boxes = shapes.indexOfFirst { it.size == 3 && it[2] == 4 }
                val scores = shapes.indices.firstOrNull { it != boxes && shapes[it].size == 3 }
                if (boxes < 0 || scores == null) throw ModelFormatException("Ham çıktılar tanınamadı: ${fmt()}")
                val n = shapes[boxes][1]
                if (shapes[scores][1] != n) throw ModelFormatException("Ham çıktı boyları uyuşmuyor: ${fmt()}")
                val c = shapes[scores][2]
                if (c < 8) throw ModelFormatException("Sınıf sayısı $c çok az: ${fmt()}")
                if (inW != inH) throw ModelFormatException("Kare olmayan girdi ${inW}×$inH ham çıktıyla desteklenmiyor")
                val expected = EfficientDetAnchors.count(inW)
                if (n != expected) throw ModelFormatException("Çapa sayısı $n ≠ beklenen $expected (girdi ${inW}×$inH)")
                return Raw(scores, boxes, n, c)
            }
            var boxes = -1
            var count = -1
            val pair = ArrayList<Int>(2)
            var maxDet = 0
            shapes.forEachIndexed { i, s ->
                val elements = s.fold(1) { a, b -> a * b }
                when {
                    s.size == 3 && s[2] == 4 -> { boxes = i; maxDet = s[1] }
                    elements == 1 -> count = i
                    s.size == 2 -> pair += i
                }
            }
            if (boxes < 0 || count < 0 || pair.size != 2 || maxDet <= 0) {
                throw ModelFormatException("Çıktı tensörleri tanınamadı (kutu=$boxes, sayı=$count, diğer=$pair; şekiller ${fmt()})")
            }
            for (i in pair) {
                val n = shapes[i][1]
                if (n != maxDet) throw ModelFormatException("Çıktı #$i boyu $n ≠ $maxDet")
            }
            return PostProcess(boxes, count, pair.toIntArray(), maxDet)
        }
    }
}

/** COCO 90 sınıflı (boşluklu, "???") dizinden 80 sınıflı ardışık dizine ([VehicleClass.cocoId] bu düzende). */
object Coco90 {
    /** labels.txt içindeki "???" satırları. */
    private val GAPS = intArrayOf(11, 25, 28, 29, 44, 65, 67, 68, 70, 82)

    /** Boşluk dizini için -1. */
    fun toContiguous80(raw: Int): Int {
        if (raw < 0) return -1
        var shift = 0
        for (g in GAPS) {
            if (raw == g) return -1
            if (raw > g) shift++
        }
        return raw - shift
    }

    /** Ardışık 80 dizininden 90'lık ham dizine (tersi). */
    fun fromContiguous80(id: Int): Int {
        if (id < 0) return -1
        var raw = id
        for (g in GAPS) if (raw >= g) raw++
        return raw
    }
}

/** Çözülmüş tespit tamponu (yeniden kullanılır; ayırma yok). Kutular [ymin, xmin, ymax, xmax] normalize. */
class DecodedDetections(val capacity: Int) {
    val boxes = Array(capacity) { FloatArray(4) }
    /** [VehicleClass.cocoId] düzeninde (80 sınıflı ardışık) sınıf kimliği. */
    val classes = FloatArray(capacity)
    val scores = FloatArray(capacity)
    var count = 0
}

/**
 * Ham EfficientDet çıktısını çözer: aday seçimi (yalnız istenen sınıflar), kutu kod çözme (YXHW, exp boyut), sınıfa
 * göre NMS. Tek iş parçacığından kullanılmalı (iç tamponlar yeniden kullanılır).
 *
 * @param anchors [EfficientDetAnchors.generate] çıktısı (çapa başına yc, xc, h, w).
 * @param numClasses skor tensörünün son boyutu (90).
 */
class RawDetectionDecoder(private val anchors: FloatArray, val numClasses: Int, maxCandidates: Int = 200) {
    val numBoxes: Int = anchors.size / 4
    private val candIdx = IntArray(maxCandidates)
    private val candCls = IntArray(maxCandidates)
    private val candScore = FloatArray(maxCandidates)
    private val order = IntArray(maxCandidates)
    private val cBox = Array(maxCandidates) { FloatArray(4) }
    private val keep = BooleanArray(maxCandidates)

    init {
        require(anchors.size % 4 == 0 && numBoxes > 0) { "çapa dizisi 4'ün katı olmalı" }
        require(numClasses > 0)
    }

    /**
     * @param scores [numBoxes × numClasses] sigmoid skorları (mutlak konumlu okunur; konum değişmez).
     * @param boxes [numBoxes × 4] ham kutu kodları (ty, tx, th, tw).
     * @param rawClassIds taranacak ham (90'lık) sınıf dizinleri; diğerleri hiç okunmaz (hız).
     * @return [out].count
     */
    fun decode(
        scores: FloatBuffer,
        boxes: FloatBuffer,
        rawClassIds: IntArray,
        minScore: Float,
        out: DecodedDetections,
        iouThreshold: Float = 0.5f,
    ): Int {
        require(scores.capacity() >= numBoxes * numClasses) { "skor tensörü küçük" }
        require(boxes.capacity() >= numBoxes * 4) { "kutu tensörü küçük" }
        // 1) Aday: çapa başına en iyi (istenen) sınıf ≥ minScore; aday tamponu dolarsa en zayıf olan yer değiştirir.
        var n = 0
        var weakest = -1
        for (i in 0 until numBoxes) {
            val base = i * numClasses
            var best = minScore
            var bestCls = -1
            for (c in rawClassIds) {
                if (c < 0 || c >= numClasses) continue
                val s = scores.get(base + c)
                if (s >= best && s.isFinite()) { best = s; bestCls = c }
            }
            if (bestCls < 0) continue
            if (n < candIdx.size) {
                candIdx[n] = i; candCls[n] = bestCls; candScore[n] = best; n++
            } else {
                if (weakest < 0 || weakest >= n) weakest = weakestOf(n)
                if (best > candScore[weakest]) {
                    candIdx[weakest] = i; candCls[weakest] = bestCls; candScore[weakest] = best
                    weakest = weakestOf(n)
                }
            }
        }
        // 2) Skora göre sırala (azalan) ve kutuları çöz.
        for (k in 0 until n) order[k] = k
        sortByScoreDesc(n)
        for (k in 0 until n) {
            val ci = order[k]
            decodeBox(boxes, candIdx[ci], cBox[k])
            keep[k] = cBox[k][2] > cBox[k][0] && cBox[k][3] > cBox[k][1]
        }
        // 3) Sınıfa göre NMS (aynı sınıfta IoU > eşik olan zayıf kutu atılır).
        var written = 0
        for (k in 0 until n) {
            if (!keep[k]) continue
            val ck = candCls[order[k]]
            for (j in k + 1 until n) {
                if (keep[j] && candCls[order[j]] == ck && iou(cBox[k], cBox[j]) > iouThreshold) keep[j] = false
            }
            if (written < out.capacity) {
                val ob = out.boxes[written]
                ob[0] = cBox[k][0].coerceIn(0f, 1f); ob[1] = cBox[k][1].coerceIn(0f, 1f)
                ob[2] = cBox[k][2].coerceIn(0f, 1f); ob[3] = cBox[k][3].coerceIn(0f, 1f)
                out.classes[written] = Coco90.toContiguous80(ck).toFloat()
                out.scores[written] = candScore[order[k]]
                written++
            }
        }
        out.count = written
        return written
    }

    /** Ham kod → [ymin, xmin, ymax, xmax] (normalize). Ölçekler 1; boyut exp. */
    fun decodeBox(boxes: FloatBuffer, i: Int, dst: FloatArray) {
        val a = i * 4
        val ty = boxes.get(a); val tx = boxes.get(a + 1); val th = boxes.get(a + 2); val tw = boxes.get(a + 3)
        val ayc = anchors[a]; val axc = anchors[a + 1]; val ah = anchors[a + 2]; val aw = anchors[a + 3]
        val yc = ty * ah + ayc
        val xc = tx * aw + axc
        // Taşmaya karşı üst sınır (exp(4) ≈ 55× çapa).
        val h = exp(th.coerceIn(-10f, 4f)) * ah
        val w = exp(tw.coerceIn(-10f, 4f)) * aw
        dst[0] = yc - h / 2f; dst[1] = xc - w / 2f; dst[2] = yc + h / 2f; dst[3] = xc + w / 2f
    }

    private fun weakestOf(n: Int): Int {
        var w = 0
        for (k in 1 until n) if (candScore[k] < candScore[w]) w = k
        return w
    }

    /** Ekleme sıralaması (n ≤ 200, genelde birkaç düzine). */
    private fun sortByScoreDesc(n: Int) {
        for (k in 1 until n) {
            val v = order[k]
            var j = k - 1
            while (j >= 0 && candScore[order[j]] < candScore[v]) { order[j + 1] = order[j]; j-- }
            order[j + 1] = v
        }
    }

    companion object {
        fun iou(a: FloatArray, b: FloatArray): Float {
            val ih = min(a[2], b[2]) - max(a[0], b[0])
            val iw = min(a[3], b[3]) - max(a[1], b[1])
            if (ih <= 0f || iw <= 0f) return 0f
            val inter = ih * iw
            val ua = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
            return if (ua <= 0f) 0f else inter / ua
        }

        /** AR/nöbetçi için taranacak ham (90'lık) sınıflar: yaya, bisiklet, araç, motosiklet, otobüs, kamyon (+ hayvanlar). */
        fun rawClassesFor(includeAnimals: Boolean): IntArray {
            val ids = VehicleClass.entries.filter { it != VehicleClass.ANIMAL }.map { Coco90.fromContiguous80(it.cocoId) }.toMutableList()
            if (includeAnimals) VehicleClass.ANIMAL_COCO_IDS.forEach { ids += Coco90.fromContiguous80(it) }
            return ids.distinct().toIntArray()
        }

        /**
         * Isınma tutarlılığı (saf): örneklenen skorlar sonlu ve [0,1] içinde, kutu kodları sonlu. Tamamı sıfır/sabit
         * skor da kabul edilir (yapay karede tespit beklenmez); NaN/sonsuz ya da aralık dışı → false.
         */
        fun outputSane(scores: FloatBuffer, boxes: FloatBuffer, numBoxes: Int, numClasses: Int, step: Int = 97): Boolean {
            if (numBoxes <= 0 || numClasses <= 0) return false
            var i = 0
            val total = numBoxes * numClasses
            while (i < total) {
                val s = scores.get(i)
                if (!s.isFinite() || s < -0.01f || s > 1.01f) return false
                i += step
            }
            var b = 0
            while (b < numBoxes * 4) {
                if (!boxes.get(b).isFinite()) return false
                b += step
            }
            return true
        }
    }
}
