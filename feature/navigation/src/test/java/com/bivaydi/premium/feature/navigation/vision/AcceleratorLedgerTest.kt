package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcceleratorLedgerTest {

    @Test
    fun freshConfigTriesWholeChain() {
        val l = AcceleratorLedger(MapKeyValueStore(), "m1|fp")
        assertEquals(listOf(Accelerator.NNAPI, Accelerator.GPU, Accelerator.CPU), l.candidates())
    }

    @Test
    fun failedProbeIsSkippedAndChoiceCached() {
        val kv = MapKeyValueStore()
        val l = AcceleratorLedger(kv, "m1|fp")
        l.beginProbe(Accelerator.NNAPI); l.endProbe(Accelerator.NNAPI, ok = false)
        l.beginProbe(Accelerator.GPU); l.endProbe(Accelerator.GPU, ok = true)
        assertEquals(Accelerator.GPU, l.choice)
        // Yeniden açılışta aynı anahtar: önce GPU, sonra CPU; NNAPI denenmez.
        val again = AcceleratorLedger(kv, "m1|fp")
        assertEquals(listOf(Accelerator.GPU, Accelerator.CPU), again.candidates())
    }

    @Test
    fun configChangeResetsEverything() {
        val kv = MapKeyValueStore()
        val l = AcceleratorLedger(kv, "m1|fpA")
        l.markBad(Accelerator.NNAPI)
        l.endProbe(Accelerator.GPU, ok = true)
        val upgraded = AcceleratorLedger(kv, "m1|fpB") // OTA → yeni FINGERPRINT
        assertNull(upgraded.choice)
        assertTrue(upgraded.bad.isEmpty())
        assertEquals(Accelerator.CHAIN, upgraded.candidates())
    }

    @Test
    fun nativeCrashDuringProbeMarksAcceleratorBad() {
        val kv = MapKeyValueStore()
        AcceleratorLedger(kv, "k").beginProbe(Accelerator.GPU) // ... süreç burada çöktü
        val next = AcceleratorLedger(kv, "k")
        assertEquals(Accelerator.GPU, next.recoverFromCrash())
        assertTrue(Accelerator.GPU in next.bad)
        assertEquals(listOf(Accelerator.NNAPI, Accelerator.CPU), next.candidates())
        assertNull(next.recoverFromCrash()) // işaret temizlendi
    }

    @Test
    fun repeatedCpuCrashDisablesForConfig() {
        val kv = MapKeyValueStore()
        repeat(2) {
            val l = AcceleratorLedger(kv, "k")
            l.recoverFromCrash()
            assertFalse(l.disabledForConfig)
            l.beginProbe(Accelerator.CPU)
        }
        val l = AcceleratorLedger(kv, "k")
        l.recoverFromCrash()
        assertTrue(l.disabledForConfig)
        assertEquals(Accelerator.CPU, l.candidates().last()) // CPU asla "kötü" listesine girmez
    }

    @Test
    fun demoteFallsDownOneLevel() {
        val l = AcceleratorLedger(MapKeyValueStore(), "k")
        l.endProbe(Accelerator.NNAPI, ok = true)
        assertEquals(Accelerator.GPU, l.demote(Accelerator.NNAPI))
        assertEquals(listOf(Accelerator.GPU, Accelerator.CPU), l.candidates())
        assertEquals(Accelerator.CPU, l.demote(Accelerator.GPU))
        assertEquals(listOf(Accelerator.CPU), l.candidates())
        assertEquals(Accelerator.CPU, l.demote(Accelerator.CPU))
        assertEquals(listOf(Accelerator.CPU), l.candidates())
    }

    @Test
    fun outputSanity() {
        val boxes = arrayOf(floatArrayOf(0.1f, 0.2f, 0.5f, 0.6f), floatArrayOf(0f, 0f, 1f, 1f))
        val classes = floatArrayOf(2f, 7f)
        val scores = floatArrayOf(0.9f, 0.4f)
        assertTrue(OutputSanity.isSane(2f, 2, boxes, classes, scores))
        assertTrue(OutputSanity.isSane(2f, 2, boxes, scores, classes)) // sıra fark etmez
        assertTrue(OutputSanity.isSane(0f, 2, boxes, classes, scores))
        assertFalse(OutputSanity.isSane(Float.NaN, 2, boxes, classes, scores))
        assertFalse(OutputSanity.isSane(5f, 2, boxes, classes, scores))
        assertFalse(OutputSanity.isSane(2f, 2, boxes, classes, floatArrayOf(Float.NaN, 0.1f)))
        assertFalse(OutputSanity.isSane(2f, 2, arrayOf(floatArrayOf(0f, 0f, 9f, 9f), boxes[1]), classes, scores))
        assertFalse(OutputSanity.isSane(2f, 2, boxes, floatArrayOf(3f, 4f), floatArrayOf(5f, 6f))) // skor dizisi yok
    }
}
