package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

/** Çipin altındaki tek satırlık neden + yığın özeti; model biçimi hatasında hızlandırıcılar kötü sayılmaz. */
class AiReasonLineTest {
    private val ready = ModelState.Ready(File("m.tflite"), ModelSource.BUNDLED)

    @Test fun reasonShownOnlyWhenThereIsAProblem() {
        assertNull(AiStatusText.reasonLine(ready, AiStatus(AiPhase.RUNNING, lastError = "eski")))
        assertNull(AiStatusText.reasonLine(ready, null))
        assertNull(AiStatusText.reasonLine(ModelState.Downloading(10), AiStatus(AiPhase.DISABLED, lastError = "x")))
        assertEquals("Neden: model biçimi uyumsuz (X)", AiStatusText.reasonLine(ready, AiStatus(AiPhase.DISABLED, lastError = "model biçimi uyumsuz (X)")))
        assertEquals("Neden: neden kaydedilmedi", AiStatusText.reasonLine(ready, AiStatus(AiPhase.RECOVERING)))
        assertEquals("Neden: HTTP 403", AiStatusText.reasonLine(ModelState.Failed("HTTP 403"), null))
    }

    @Test fun reasonIsSingleLineAndBounded() {
        val long = "a\nb " + "x".repeat(400)
        val line = AiStatusText.reasonLine(ready, AiStatus(AiPhase.DISABLED, lastError = long))!!
        assertTrue(line.length <= 160)
        assertTrue(!line.contains('\n'))
        assertTrue(line.endsWith("…"))
    }

    @Test fun stackSummaryPrefersAppFrame() {
        val e = IOException("Çıktı tensörleri tanınamadı")
        e.stackTrace = arrayOf(
            StackTraceElement("org.tensorflow.lite.NativeInterpreterWrapper", "run", "N.java", 10),
            StackTraceElement("com.bivaydi.premium.feature.navigation.vision.VehicleDetector\$Companion", "open", "VehicleDetector.kt", 178),
        )
        assertEquals("IOException: Çıktı tensörleri tanınamadı @ VehicleDetector.open:178", AiEventLog.describeWithSite(e))
        val wrapped = IllegalStateException("sarmalayan", IllegalArgumentException("kök"))
        wrapped.stackTrace = arrayOf(StackTraceElement("x.Y", "z", null, -1))
        assertEquals("IllegalStateException: sarmalayan @ Y.z ← IllegalArgumentException: kök", AiEventLog.describeWithSite(wrapped))
        val bare = RuntimeException()
        bare.stackTrace = emptyArray()
        assertEquals("RuntimeException", AiEventLog.describeWithSite(bare))
    }

    @Test fun abortProbeDoesNotBlameAccelerator() {
        val kv = MapKeyValueStore()
        val l = AcceleratorLedger(kv, "k")
        l.beginProbe(Accelerator.NNAPI)
        l.abortProbe()
        assertTrue(l.bad.isEmpty())
        assertNull(AcceleratorLedger(kv, "k").recoverFromCrash())
        assertEquals(Accelerator.CHAIN, l.candidates())
    }
}
