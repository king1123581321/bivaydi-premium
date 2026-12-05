package com.bivaydi.premium.feature.navigation.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * EfficientDet-Lite0 (int8, girdi uint8 [1,320,320,3]) ile araç/yaya algılama.
 * Çıktı tensörleri (TFLite_Detection_PostProcess) sıraya güvenilmeden şekillerinden tanınır.
 * Tek iş parçacığından kullanılmalıdır (VisionEngine döngüsü).
 */
class VehicleDetector private constructor(
    private val interpreter: Interpreter,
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
    fun detect(frame: Bitmap, horizonFraction: Float, minScore: Float = MIN_SCORE): List<Detection> {
        scaleCanvas.drawBitmap(frame, null, dst, scalePaint)
        scaled.getPixels(pixels, 0, inW, 0, 0, inW, inH)
        input.rewind()
        for (p in pixels) {
            input.put(((p shr 16) and 0xFF).toByte())
            input.put(((p shr 8) and 0xFF).toByte())
            input.put((p and 0xFF).toByte())
        }
        input.rewind()

        val outputs = HashMap<Int, Any>(4)
        outputs[boxesIdx] = outBoxes
        outputs[pairIdx[0]] = outA
        outputs[pairIdx[1]] = outB
        outputs[countIdx] = outCount
        interpreter.runForMultipleInputsOutputs(arrayOf<Any>(input), outputs)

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
            onUnknownClass = { id ->
                if (loggedUnknown.size < 32 && loggedUnknown.add(id)) Log.d(TAG, "İzlenmeyen sınıf kimliği: $id")
            },
        )
    }

    override fun close() {
        runCatching { interpreter.close() }
        scaled.recycle()
    }

    companion object {
        private const val TAG = "BivaydiVision"
        const val MIN_SCORE = 0.45f

        /** Modeli açar ve tensörleri tanır; uyumsuzsa IOException. Arka plan iş parçacığında çağırın. */
        fun open(model: File, threads: Int = 2): VehicleDetector {
            val opts = Interpreter.Options().apply { setNumThreads(threads) }
            val interp = Interpreter(model, opts)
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
                return VehicleDetector(interp, inShape[2], inShape[1], boxes, count, pair.toIntArray(), maxDet)
            } catch (t: Throwable) {
                interp.close()
                throw t
            }
        }
    }
}
