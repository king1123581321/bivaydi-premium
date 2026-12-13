package com.bivaydi.premium.feature.navigation.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Delegate
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * EfficientDet-Lite0 (int8, girdi uint8 [1,320,320,3]) ile araç/yaya algılama. İki çıktı biçimi desteklenir:
 *  - **Son işlemli** (TFLite_Detection_PostProcess): 4 çıktı (kutu/sınıf/skor/sayı); sıraya güvenilmeden şekillerinden tanınır.
 *  - **Ham** (2026-12 MediaPipe "latest" modeli): 2 çıktı, skorlar [1,N,90] + kutu kodları [1,N,4]; çapalar
 *    [EfficientDetAnchors] ile üretilir, [RawDetectionDecoder] çözer (NMS dahil).
 * Tek iş parçacığından kullanılmalıdır (LocalAiEngine'in özel iş parçacığı): GPU temsilcisi oluşturulduğu
 * iş parçacığına bağlıdır; açma, ısınma, çıkarım ve kapatma aynı iş parçacığında yapılır.
 */
class VehicleDetector private constructor(
    private val interpreter: Interpreter,
    /** Yorumlayıcıdan SONRA kapatılır. */
    private val delegate: Delegate?,
    val accelerator: Accelerator,
    private val inW: Int,
    private val inH: Int,
    private val layout: DetectorOutputLayout,
) : AutoCloseable {

    /** Biçim (tanılama/günlük). */
    val formatLabel: String get() = when (layout) {
        is DetectorOutputLayout.PostProcess -> "son işlemli (${layout.maxDet})"
        is DetectorOutputLayout.Raw -> "ham ${layout.numBoxes}×${layout.numClasses}"
    }

    private val input: ByteBuffer = ByteBuffer.allocateDirect(inW * inH * 3).order(ByteOrder.nativeOrder())
    private val pixels = IntArray(inW * inH)
    private val scaled: Bitmap = Bitmap.createBitmap(inW, inH, Bitmap.Config.ARGB_8888)
    private val scaleCanvas = Canvas(scaled)
    private val scalePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = Rect(0, 0, inW, inH)

    // --- son işlemli biçim
    private val maxDet = (layout as? DetectorOutputLayout.PostProcess)?.maxDet ?: RAW_MAX_RESULTS
    private val outBoxes = Array(1) { Array(if (layout is DetectorOutputLayout.PostProcess) maxDet else 0) { FloatArray(4) } }
    private val outA = Array(1) { FloatArray(if (layout is DetectorOutputLayout.PostProcess) maxDet else 0) }
    private val outB = Array(1) { FloatArray(if (layout is DetectorOutputLayout.PostProcess) maxDet else 0) }
    private val outCount = FloatArray(1)

    // --- ham biçim (doğrudan tamponlar; TFLite göreli put yapar → her koşudan önce rewind)
    private val rawScores: ByteBuffer? = (layout as? DetectorOutputLayout.Raw)?.let {
        ByteBuffer.allocateDirect(it.numBoxes * it.numClasses * 4).order(ByteOrder.nativeOrder())
    }
    private val rawBoxes: ByteBuffer? = (layout as? DetectorOutputLayout.Raw)?.let {
        ByteBuffer.allocateDirect(it.numBoxes * 4 * 4).order(ByteOrder.nativeOrder())
    }
    private val rawScoresF: FloatBuffer? = rawScores?.asFloatBuffer()
    private val rawBoxesF: FloatBuffer? = rawBoxes?.asFloatBuffer()
    private val rawDecoder: RawDetectionDecoder? = (layout as? DetectorOutputLayout.Raw)?.let {
        RawDetectionDecoder(EfficientDetAnchors.generate(inW), it.numClasses)
    }
    private val decoded = DecodedDetections(RAW_MAX_RESULTS)
    private val rawClassesAr = RawDetectionDecoder.rawClassesFor(includeAnimals = false)
    private val rawClassesAnimals = RawDetectionDecoder.rawClassesFor(includeAnimals = true)

    /** null: henüz karar yok; true: pairIdx[0] sınıflar. */
    private var firstIsClasses: Boolean? = null
    private val loggedUnknown = HashSet<Int>()
    private var loggedFirstRun = false

    val estimator = DistanceEstimator()

    /**
     * [frame] kamera karesi (ör. 480×270, ARGB_8888). Kutu koordinatları kareye göre normalizedir
     * (girdi kareye gerilerek ölçeklendiği için doğrudan geri eşlenir).
     */
    fun detect(frame: Bitmap, horizonFraction: Float, minScore: Float = MIN_SCORE, includeAnimals: Boolean = false): List<Detection> {
        scaleCanvas.drawBitmap(frame, null, dst, scalePaint)
        scaled.getPixels(pixels, 0, inW, 0, 0, inW, inH)
        fillInput()
        runModel()

        val boxes: Array<FloatArray>
        val classes: FloatArray
        val scores: FloatArray
        val count: Int
        when (layout) {
            is DetectorOutputLayout.Raw -> {
                val dec = rawDecoder!!
                count = dec.decode(rawScoresF!!, rawBoxesF!!, if (includeAnimals) rawClassesAnimals else rawClassesAr, minScore, decoded)
                boxes = decoded.boxes
                classes = decoded.classes
                scores = decoded.scores
            }
            is DetectorOutputLayout.PostProcess -> {
                count = outCount[0].toInt().coerceIn(0, maxDet)
                if (firstIsClasses == null) {
                    DetectionDecoder.firstIsClasses(outA[0], outB[0], count)?.let {
                        firstIsClasses = it
                        Log.i(TAG, "Sınıf tensörü: #${if (it) layout.pairIdx[0] else layout.pairIdx[1]}, skor tensörü: #${if (it) layout.pairIdx[1] else layout.pairIdx[0]}")
                    }
                }
                // Karar yoksa standart sıra (konum, sınıf, skor, sayı) varsayılır.
                val aIsClasses = firstIsClasses ?: (layout.pairIdx[0] < layout.pairIdx[1])
                boxes = outBoxes[0]
                classes = if (aIsClasses) outA[0] else outB[0]
                scores = if (aIsClasses) outB[0] else outA[0]
            }
        }
        if (!loggedFirstRun && count > 0) {
            loggedFirstRun = true
            Log.i(TAG, "İlk tespitler: " + (0 until minOf(count, 5)).joinToString { "c=${classes[it]} s=${"%.2f".format(scores[it])}" })
        }
        return DetectionDecoder.decode(
            boxes = boxes, classes = classes, scores = scores, count = count, minScore = minScore,
            imageWidthPx = frame.width, imageHeightPx = frame.height, horizonFraction = horizonFraction,
            estimator = estimator,
            includeAnimals = includeAnimals,
            onUnknownClass = { id ->
                if (loggedUnknown.size < 32 && loggedUnknown.add(id)) Log.d(TAG, "İzlenmeyen sınıf kimliği: $id")
            },
        )
    }

    private val inputs = arrayOf<Any>(input)
    private val outputs: HashMap<Int, Any> = HashMap<Int, Any>(4).apply {
        when (layout) {
            is DetectorOutputLayout.PostProcess -> {
                put(layout.boxesIdx, outBoxes)
                put(layout.pairIdx[0], outA)
                put(layout.pairIdx[1], outB)
                put(layout.countIdx, outCount)
            }
            is DetectorOutputLayout.Raw -> {
                put(layout.scoresIdx, rawScores!!)
                put(layout.boxesIdx, rawBoxes!!)
            }
        }
    }

    private fun fillInput() {
        input.rewind()
        for (p in pixels) {
            input.put(((p shr 16) and 0xFF).toByte())
            input.put(((p shr 8) and 0xFF).toByte())
            input.put((p and 0xFF).toByte())
        }
        input.rewind()
    }

    private fun runModel() {
        rawScores?.rewind()
        rawBoxes?.rewind()
        interpreter.runForMultipleInputsOutputs(inputs, outputs)
    }

    /**
     * Isınma: belirlenimci yapay kare (yatay/dikey gradyan + gri blok) ile bir çıkarım ve çıktı tutarlılığı.
     * İstisna fırlatabilir; çağıran yakalar. Tutarsızsa false.
     */
    fun warmUp(): Boolean {
        for (y in 0 until inH) for (x in 0 until inW) {
            val r = (x * 255) / maxOf(1, inW - 1)
            val g = (y * 255) / maxOf(1, inH - 1)
            val b = if (x in inW / 3 until 2 * inW / 3 && y in inH / 2 until 5 * inH / 6) 90 else 160
            pixels[y * inW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        fillInput()
        runModel()
        return when (layout) {
            is DetectorOutputLayout.PostProcess -> OutputSanity.isSane(outCount[0], maxDet, outBoxes[0], outA[0], outB[0])
            is DetectorOutputLayout.Raw -> RawDetectionDecoder.outputSane(rawScoresF!!, rawBoxesF!!, layout.numBoxes, layout.numClasses)
        }
    }

    override fun close() {
        runCatching { interpreter.close() }
        runCatching { (delegate as? AutoCloseable)?.close() }
        scaled.recycle()
    }

    companion object {
        private const val TAG = "BivaydiVision"
        const val MIN_SCORE = 0.45f
        /** Ham biçimde NMS sonrası en çok sonuç. */
        private const val RAW_MAX_RESULTS = 25

        /** CPU/XNNPACK iş parçacığı sayısı (araç SoC'sinde kamera/kayıt/arayüzle paylaşılır). */
        const val CPU_THREADS = 2

        /**
         * Modeli açar ve tensörleri tanır; uyumsuzsa [ModelFormatException] (hızlandırıcıdan bağımsız). Arka plan
         * iş parçacığında çağırın.
         */
        fun open(model: File, accelerator: Accelerator = Accelerator.CPU, threads: Int = CPU_THREADS): VehicleDetector {
            val delegate = createDelegate(accelerator)
            val interp = try {
                val opts = Interpreter.Options().apply {
                    setNumThreads(threads)
                    if (delegate != null) addDelegate(delegate) else setUseXNNPACK(true)
                }
                Interpreter(model, opts)
            } catch (t: Throwable) {
                runCatching { (delegate as? AutoCloseable)?.close() }
                throw t
            }
            try {
                val inT = interp.getInputTensor(0)
                val inShape = inT.shape()
                Log.i(TAG, "Girdi: ${inT.name()} ${inShape.contentToString()} ${inT.dataType()}")
                if (inShape.size != 4 || inShape[3] != 3) throw ModelFormatException("Beklenmeyen girdi şekli ${inShape.contentToString()}")
                if (inT.dataType() != DataType.UINT8) throw ModelFormatException("Girdi uint8 değil: ${inT.dataType()}")
                val shapes = (0 until interp.outputTensorCount).map { i ->
                    val t = interp.getOutputTensor(i)
                    Log.i(TAG, "Çıktı #$i: ${t.name()} ${t.shape().contentToString()} ${t.dataType()}")
                    if (t.dataType() != DataType.FLOAT32) throw ModelFormatException("Çıktı #$i float32 değil: ${t.dataType()}")
                    t.shape()
                }
                val layout = DetectorOutputLayout.recognize(shapes, inW = inShape[2], inH = inShape[1])
                Log.i(TAG, "Yorumlayıcı açıldı: ${accelerator.label} · $layout")
                return VehicleDetector(interp, delegate, accelerator, inShape[2], inShape[1], layout)
            } catch (t: Throwable) {
                interp.close()
                runCatching { (delegate as? AutoCloseable)?.close() }
                throw t
            }
        }

        /** NNAPI: yalnız donanım hızlandırıcısı (nnapi-reference CPU yolu kapalı). GPU: uyumluluk listesi onaylarsa. */
        private fun createDelegate(a: Accelerator): Delegate? = when (a) {
            Accelerator.CPU -> null
            Accelerator.NNAPI -> NnApiDelegate(
                NnApiDelegate.Options()
                    .setUseNnapiCpu(false)
                    .setExecutionPreference(NnApiDelegate.Options.EXECUTION_PREFERENCE_SUSTAINED_SPEED),
            )
            Accelerator.GPU -> {
                val supported = runCatching {
                    val c = CompatibilityList()
                    try { c.isDelegateSupportedOnThisDevice } finally { c.close() }
                }.getOrDefault(false)
                if (!supported) throw IOException("GPU temsilcisi bu cihazda desteklenmiyor")
                GpuDelegate()
            }
        }
    }
}
