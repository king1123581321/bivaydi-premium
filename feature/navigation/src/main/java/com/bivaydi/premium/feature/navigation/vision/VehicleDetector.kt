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

/**
 * EfficientDet-Lite0 (int8, girdi uint8 [1,320,320,3]) ile araç/yaya algılama.
 * Çıktı tensörleri (TFLite_Detection_PostProcess) sıraya güvenilmeden şekillerinden tanınır.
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
    private val boxesIdx: Int,
    private val countIdx: Int,
    private val pairIdx: IntArray, // sınıf/skor adayları (sırası çalışma anında belirlenir)
    private val maxDet: Int,
) : AutoCloseable {

    private val input: ByteBuffer = ByteBuffer.allocateDirect(inW * inH * 3).order(ByteOrder.nativeOrder())
    private val pixels = IntArray(inW * inH)
    private val scaled: Bitmap = Bitmap.createBitmap(inW, inH, Bitmap.Config.ARGB_8888)
    private val scaleCanvas = Canvas(scaled)
    private val scalePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = Rect(0, 0, inW, inH)

    private val outBoxes = Array(1) { Array(maxDet) { FloatArray(4) } }
    private val outA = Array(1) { FloatArray(maxDet) }
    private val outB = Array(1) { FloatArray(maxDet) }
    private val outCount = FloatArray(1)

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

        val count = outCount[0].toInt().coerceIn(0, maxDet)
        if (firstIsClasses == null) {
            DetectionDecoder.firstIsClasses(outA[0], outB[0], count)?.let {
                firstIsClasses = it
                Log.i(TAG, "Sınıf tensörü: #${if (it) pairIdx[0] else pairIdx[1]}, skor tensörü: #${if (it) pairIdx[1] else pairIdx[0]}")
            }
        }
        // Karar yoksa standart sıra (konum, sınıf, skor, sayı) varsayılır.
        val aIsClasses = firstIsClasses ?: (pairIdx[0] < pairIdx[1])
        val classes = if (aIsClasses) outA[0] else outB[0]
        val scores = if (aIsClasses) outB[0] else outA[0]
        if (!loggedFirstRun && count > 0) {
            loggedFirstRun = true
            Log.i(TAG, "İlk tespitler: " + (0 until minOf(count, 5)).joinToString { "c=${classes[it]} s=${"%.2f".format(scores[it])}" })
        }
        return DetectionDecoder.decode(
            boxes = outBoxes[0], classes = classes, scores = scores, count = count, minScore = minScore,
            imageWidthPx = frame.width, imageHeightPx = frame.height, horizonFraction = horizonFraction,
            estimator = estimator,
            includeAnimals = includeAnimals,
            onUnknownClass = { id ->
                if (loggedUnknown.size < 32 && loggedUnknown.add(id)) Log.d(TAG, "İzlenmeyen sınıf kimliği: $id")
            },
        )
    }

    private val inputs = arrayOf<Any>(input)
    private val outputs = HashMap<Int, Any>(4).apply {
        put(boxesIdx, outBoxes)
        put(pairIdx[0], outA)
        put(pairIdx[1], outB)
        put(countIdx, outCount)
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

    private fun runModel() = interpreter.runForMultipleInputsOutputs(inputs, outputs)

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
        return OutputSanity.isSane(outCount[0], maxDet, outBoxes[0], outA[0], outB[0])
    }

    override fun close() {
        runCatching { interpreter.close() }
        runCatching { (delegate as? AutoCloseable)?.close() }
        scaled.recycle()
    }

    companion object {
        private const val TAG = "BivaydiVision"
        const val MIN_SCORE = 0.45f

        /** Modeli açar ve tensörleri tanır; uyumsuzsa IOException. Arka plan iş parçacığında çağırın. */
        /** CPU/XNNPACK iş parçacığı sayısı (araç SoC'sinde kamera/kayıt/arayüzle paylaşılır). */
        const val CPU_THREADS = 2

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
                if (inShape.size != 4 || inShape[3] != 3) throw IOException("Beklenmeyen girdi şekli ${inShape.contentToString()}")
                if (inT.dataType() != DataType.UINT8) throw IOException("Girdi uint8 değil: ${inT.dataType()}")

                var boxes = -1
                var count = -1
                val pair = ArrayList<Int>(2)
                var maxDet = 0
                for (i in 0 until interp.outputTensorCount) {
                    val t = interp.getOutputTensor(i)
                    val s = t.shape()
                    Log.i(TAG, "Çıktı #$i: ${t.name()} ${s.contentToString()} ${t.dataType()}")
                    if (t.dataType() != DataType.FLOAT32) throw IOException("Çıktı #$i float32 değil")
                    when {
                        s.size == 3 && s[2] == 4 -> { boxes = i; maxDet = s[1] }
                        t.numElements() == 1 -> count = i
                        s.size == 2 -> pair += i
                    }
                }
                if (boxes < 0 || count < 0 || pair.size != 2 || maxDet <= 0) {
                    throw IOException("Çıktı tensörleri tanınamadı (kutu=$boxes, sayı=$count, diğer=$pair)")
                }
                for (i in pair) {
                    val n = interp.getOutputTensor(i).shape()[1]
                    if (n != maxDet) throw IOException("Çıktı #$i boyu $n ≠ $maxDet")
                }
                Log.i(TAG, "Yorumlayıcı açıldı: ${accelerator.label}")
                return VehicleDetector(interp, delegate, accelerator, inShape[2], inShape[1], boxes, count, pair.toIntArray(), maxDet)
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
