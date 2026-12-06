package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class AiStatusTextTest {
    private val ready = ModelState.Ready(File("m.tflite"))
    private val det = Detection(VehicleClass.CAR, 0.9f, NBox(0.4f, 0.5f, 0.6f, 0.7f), 20f, true)
    private val running = VisionResult(detections = listOf(det, det), inferenceMs = 31, running = true)

    @Test
    fun modelStates() {
        assertEquals("AI: model indiriliyor %40", AiStatusText.chip(ModelState.Downloading(40), running, true, null))
        assertEquals("AI: kapalı (model yok)", AiStatusText.chip(ModelState.Missing, running, true, null))
    }

    @Test
    fun runningShowsAcceleratorUnlessCpu() {
        assertEquals("AI: 2 araç · 31 ms", AiStatusText.chip(ready, running, true, AiStatus(AiPhase.RUNNING, Accelerator.CPU, 5)))
        assertEquals("AI: 2 araç · 31 ms · GPU", AiStatusText.chip(ready, running, true, AiStatus(AiPhase.RUNNING, Accelerator.GPU, 5)))
        assertEquals("AI: 2 araç · 31 ms", AiStatusText.chip(ready, running, true, null))
    }

    @Test
    fun thermalAndFailureStates() {
        val hot = AiStatus(AiPhase.RUNNING, Accelerator.CPU, fpsCap = 4, thermal = ThermalLevel.SEVERE, thermalLimited = true)
        assertEquals("AI: ısı koruması 4 fps · 2 araç", AiStatusText.chip(ready, running, true, hot))
        assertEquals("AI: ısı koruması · duraklatıldı", AiStatusText.chip(ready, running, true, AiStatus(AiPhase.PAUSED_THERMAL)))
        assertEquals("AI: bellek az · duraklatıldı", AiStatusText.chip(ready, running, true, AiStatus(AiPhase.PAUSED_MEMORY)))
        assertEquals("AI: devre dışı (hata)", AiStatusText.chip(ready, running, true, AiStatus(AiPhase.DISABLED)))
        assertEquals("AI: devre dışı (hata)", AiStatusText.chip(ready, running, false, AiStatus(AiPhase.DISABLED)))
        assertEquals("AI: yeniden başlatılıyor…", AiStatusText.chip(ready, running, true, AiStatus(AiPhase.RECOVERING)))
        assertEquals("AI: beklemede (kamera yok)", AiStatusText.chip(ready, running, false, AiStatus(AiPhase.RUNNING)))
        assertEquals("AI: başlatılıyor…", AiStatusText.chip(ready, VisionResult.EMPTY, true, AiStatus(AiPhase.STARTING)))
    }
}
