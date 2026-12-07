package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AiReliabilityTest {

    // ---- Devre dışı sonrası yeniden deneme takvimi ----

    @Test
    fun retryScheduleIsTwoThenTenMinutesAndRepeats() {
        val r = DisableRecovery()
        assertFalse(r.cpuOnly)
        assertEquals(120_000L, r.onDisabled(0L))
        assertTrue(r.cpuOnly)
        assertFalse(r.takeDue(119_999L))
        assertTrue(r.takeDue(120_000L))
        assertFalse(r.takeDue(120_001L)) // bir kez tüketilir
        assertEquals(200_000L + 600_000L, r.onDisabled(200_000L))
        assertFalse(r.takeDue(799_999L))
        assertTrue(r.takeDue(800_000L))
        // 3. ve sonrası: son aralık (10 dk) — asla kalıcı kapanmaz
        assertEquals(1_000_000L + 600_000L, r.onDisabled(1_000_000L))
        assertEquals(3, r.disableCount)
    }

    @Test
    fun resetClearsPlanAndCpuOnly() {
        val r = DisableRecovery()
        r.onDisabled(0L)
        r.reset()
        assertFalse(r.cpuOnly)
        assertEquals(0L, r.retryAtMs)
        assertFalse(r.takeDue(Long.MAX_VALUE))
        assertEquals(120_000L, r.onDisabled(0L)) // takvim baştan
    }

    @Test
    fun watchdogPlusRecoveryNeverStaysDisabled() {
        val w = InferenceWatchdog(maxConsecutiveFailures = 5)
        val r = DisableRecovery()
        repeat(4) { w.onError() }
        assertEquals(InferenceWatchdog.Verdict.Disable, w.onError())
        val at = r.onDisabled(1_000L)
        assertTrue(w.disabled)
        assertTrue(r.takeDue(at))
        w.reset()
        assertFalse(w.disabled)
        assertEquals(InferenceWatchdog.Verdict.Ok, w.onInference(80, Accelerator.CPU))
    }

    // ---- CPU yavaşlığı hata sayılmaz ----

    @Test
    fun slowCpuIsNotAFailureButSlowGpuIs() {
        val w = InferenceWatchdog(slowMs = 250, cpuSlowMs = 1_500, slowStreakLimit = 3)
        repeat(50) { assertEquals(InferenceWatchdog.Verdict.Ok, w.onInference(400, Accelerator.CPU)) }
        assertEquals(0, w.consecutiveFailures)
        w.onInference(400, Accelerator.GPU)
        w.onInference(400, Accelerator.GPU)
        assertTrue(w.onInference(400, Accelerator.GPU) is InferenceWatchdog.Verdict.Recreate)
        // Gerçekten patolojik CPU süresi yine hata
        val w2 = InferenceWatchdog(cpuSlowMs = 1_500, slowStreakLimit = 3)
        w2.onInference(2_000, Accelerator.CPU); w2.onInference(2_000, Accelerator.CPU)
        assertTrue(w2.onInference(2_000, Accelerator.CPU) is InferenceWatchdog.Verdict.Recreate)
    }

    @Test
    fun governorLowersRateForSlowInference() {
        val g = RateGovernor(ceilingFps = 15)
        assertEquals(15, g.decide(0).fps)
        repeat(30) { g.onInferenceCost(100) } // 100 ms → %50 iş: 5 kare/sn
        assertEquals(5, g.decide(0).fps)
        repeat(30) { g.onInferenceCost(2_000) }
        assertEquals(RateGovernor.MIN_LOAD_FPS, g.decide(0).fps)
        g.resetCost()
        assertEquals(15, g.decide(0).fps)
        repeat(30) { g.onInferenceCost(20) }
        assertEquals(15, g.decide(0).fps) // tavanı aşmaz
        g.onThermal(ThermalLevel.SEVERE)
        assertEquals(4, g.decide(0).fps)
    }

    // ---- Model kaynağı seçimi ----

    @Test
    fun modelSourcePrefersDownloadedThenBundledThenNone() {
        assertEquals(ModelSource.DOWNLOADED, ModelSourceSelector.select(downloadedValid = true, bundledValid = true))
        assertEquals(ModelSource.DOWNLOADED, ModelSourceSelector.select(downloadedValid = true, bundledValid = false))
        assertEquals(ModelSource.BUNDLED, ModelSourceSelector.select(downloadedValid = false, bundledValid = true))
        assertNull(ModelSourceSelector.select(downloadedValid = false, bundledValid = false))
    }

    // ---- Olay günlüğü ----

    @Test
    fun eventLogKeepsLastTenPersistsAndCollapsesRepeats() {
        val kv = MapKeyValueStore()
        val log = AiEventLog(kv)
        for (i in 1..12) log.add(AiEventKind.INFERENCE, "hata $i", wallMs = i.toLong())
        assertEquals(10, log.events.value.size)
        assertEquals("hata 3", log.events.value.first().message)
        log.add(AiEventKind.INFERENCE, "hata 12", wallMs = 99L)
        assertEquals(10, log.events.value.size)
        assertEquals(99L, log.events.value.last().wallMs)
        // yeniden yükleme (uygulama yeniden başladı)
        val again = AiEventLog(kv)
        assertEquals(log.events.value, again.events.value)
        assertEquals("hata 12", again.lastProblem()?.message)
    }

    @Test
    fun eventLogSanitizesSeparators() {
        val log = AiEventLog(MapKeyValueStore())
        log.add(AiEventKind.DELEGATE, "NNAPI\tfailed\nline2", wallMs = 5L)
        val back = AiEventLog.decode(AiEventLog.encode(log.events.value))
        assertEquals(1, back.size)
        assertEquals("NNAPI failed line2", back[0].message)
        assertEquals(AiEventKind.DELEGATE, back[0].kind)
        assertTrue(AiEventLog.decode("bozuk satır\n1\tYOK\tx").isEmpty())
    }

    @Test
    fun lastProblemSkipsInfoAndRetry() {
        val log = AiEventLog(MapKeyValueStore())
        log.add(AiEventKind.MODEL, "HTTP 403", 1L)
        log.add(AiEventKind.INFO, "Yorumlayıcı açıldı: CPU", 2L)
        log.add(AiEventKind.RETRY, "Elle yeniden deneme", 3L)
        assertEquals("HTTP 403", log.lastProblem()?.message)
    }

    // ---- Defter: CPU her zaman aday, kurtarma yalnız CPU, sürüm değişince sıfırlanır ----

    @Test
    fun cpuAlwaysCandidateAndCpuOnlyRecovery() {
        val kv = MapKeyValueStore()
        val l = AcceleratorLedger(kv, "m|app-1|fp")
        l.markBad(Accelerator.NNAPI); l.markBad(Accelerator.GPU)
        assertEquals(listOf(Accelerator.CPU), l.candidates())
        assertEquals(listOf(Accelerator.CPU), l.cpuOnlyCandidates())
    }

    @Test
    fun appVersionChangeResetsBadMarksAndCpuCrashes() {
        val kv = MapKeyValueStore()
        val l = AcceleratorLedger(kv, "m|app-1|fp")
        l.markBad(Accelerator.NNAPI)
        repeat(2) { l.beginProbe(Accelerator.CPU); AcceleratorLedger(kv, "m|app-1|fp").recoverFromCrash() }
        assertTrue(AcceleratorLedger(kv, "m|app-1|fp").disabledForConfig)
        val upgraded = AcceleratorLedger(kv, "m|app-2|fp")
        assertFalse(upgraded.disabledForConfig)
        assertTrue(upgraded.bad.isEmpty())
        // Elle "Yeniden dene" de CPU çökme sayacını sıfırlar
        val again = AcceleratorLedger(kv, "m|app-2|fp")
        again.beginProbe(Accelerator.CPU); AcceleratorLedger(kv, "m|app-2|fp").recoverFromCrash()
        again.beginProbe(Accelerator.CPU); AcceleratorLedger(kv, "m|app-2|fp").recoverFromCrash()
        assertTrue(again.disabledForConfig)
        again.clearCpuCrashes()
        assertFalse(again.disabledForConfig)
    }

    // ---- Çip metni ----

    @Test
    fun disabledChipShowsRetryCountdown() {
        val ready = ModelState.Ready(File("m.tflite"), ModelSource.BUNDLED)
        val s = AiStatus(AiPhase.DISABLED, retryAtMs = 200_000L)
        assertEquals("AI: devre dışı (hata) · 2 dk sonra yeniden", AiStatusText.chip(ready, VisionResult.EMPTY, true, s, nowMs = 81_000L))
        assertEquals("AI: devre dışı (hata) · 1 dk sonra yeniden", AiStatusText.chip(ready, VisionResult.EMPTY, true, s, nowMs = 150_000L))
        assertEquals("AI: devre dışı (hata) · yeniden deneniyor…", AiStatusText.chip(ready, VisionResult.EMPTY, true, s, nowMs = 200_000L))
        assertEquals("AI: devre dışı (hata)", AiStatusText.chip(ready, VisionResult.EMPTY, true, s))
    }
}
