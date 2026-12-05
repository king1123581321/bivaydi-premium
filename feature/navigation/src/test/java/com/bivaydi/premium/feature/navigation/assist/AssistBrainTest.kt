package com.bivaydi.premium.feature.navigation.assist

import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.feature.navigation.vision.Detection
import com.bivaydi.premium.feature.navigation.vision.LaneFit
import com.bivaydi.premium.feature.navigation.vision.NBox
import com.bivaydi.premium.feature.navigation.vision.VehicleClass
import com.bivaydi.premium.feature.navigation.vision.VisionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistBrainTest {
    private val step = 200L // ≈ 5 kare/sn

    /** Dikey çizgiler: alt kenarda sol x = 0.2 + shift, sağ x = 0.8 + shift (genişlik 0.6). */
    private fun lanes(shift: Double, conf: Float = 0.8f) = VisionResult(
        leftFit = LaneFit(0.0, 0.0, 0.2 + shift, 0.5f, 1f, conf),
        rightFit = LaneFit(0.0, 0.0, 0.8 + shift, 0.5f, 1f, conf),
        laneConfidence = conf,
        running = true,
    )

    private fun lead(distanceM: Float) = VisionResult(
        detections = listOf(Detection(VehicleClass.CAR, 0.9f, NBox(0.45f, 0.4f, 0.55f, 0.5f), distanceM, aheadInLane = true)),
        running = true,
    )

    /**
     * Araç sola kayıyor: şerit görüntüde sağa kayar (shift artar). Başlangıç ofseti −0.30,
     * her karede −0.0167 şerit genişliği (≈ −0.083/sn). Tüm kareleri döndürür.
     */
    private fun driftLeft(
        brain: AssistBrain,
        t0: Long,
        frames: Int,
        speed: Float = 80f,
        conf: Float = 0.8f,
        signal: (Long) -> TurnSignal = { TurnSignal.NONE },
        startShift: Double = 0.18,
    ): List<Pair<Long, AssistState>> = (0 until frames).map { i ->
        val t = t0 + i * step
        t to brain.update(t, speed, signal(t), lanes(startShift + 0.01 * i, conf))
    }

    private fun firstLane(states: List<Pair<Long, AssistState>>, w: AssistWarning) =
        states.firstOrNull { it.second.warning == w }

    @Test
    fun laneOffsetSign() {
        assertEquals(0f, AssistBrain.laneOffset(lanes(0.0))!!, 1e-4f)
        // şerit sağa kaydı → araç şerit içinde solda → negatif
        assertTrue(AssistBrain.laneOffset(lanes(0.24))!! < -0.35f)
    }

    @Test
    fun noLaneWarningBelowSpeed() {
        val s = driftLeft(AssistBrain(), 0L, 25, speed = 50f)
        assertNull(firstLane(s, AssistWarning.LANE_LEFT))
    }

    @Test
    fun laneWarningAfterSustainedCondition() {
        val s = driftLeft(AssistBrain(), 0L, 25)
        val hit = firstLane(s, AssistWarning.LANE_LEFT)
        assertNotNull(hit)
        val (t, st) = hit!!
        // çizgiye %15 kalana kadar uyarı yok
        assertTrue(st.laneOffsetFraction!! <= -0.35f)
        assertTrue(t >= 500L)
        assertEquals(t, st.firedAtMs)
        assertNull(firstLane(s, AssistWarning.LANE_RIGHT))
        // çizgiden uzaktaki karelerde uyarı yoktu
        assertTrue(s.filter { it.first < t }.all { it.second.warning == null })
    }

    @Test
    fun laneNeedsSustainedConfidence() {
        val brain = AssistBrain()
        // Çizgiye zaten yakın ve kayıyor, ama güven yeni oluştu: ilk 500 ms susmalı.
        val s = driftLeft(brain, 0L, 6, startShift = 0.25)
        val hit = firstLane(s, AssistWarning.LANE_LEFT)
        assertNotNull(hit)
        assertTrue(hit!!.first >= 500L)
    }

    @Test
    fun laneCooldownPerSide() {
        val brain = AssistBrain()
        val s1 = driftLeft(brain, 0L, 25)
        val first = firstLane(s1, AssistWarning.LANE_LEFT)!!.first
        // tek tetikleme; ardından 8 sn sessiz
        assertEquals(1, s1.count { it.second.warning == AssistWarning.LANE_LEFT })
        // ikinci kayma bekleme süresi içinde (ilk uyarıdan < 8 sn): susmalı
        val s2 = driftLeft(brain, s1.last().first + step, 10).filter { it.first < first + 8_000L }
        assertNull(firstLane(s2, AssistWarning.LANE_LEFT))
        // bekleme süresi dolduktan sonra yeniden uyarabilir
        val s3 = driftLeft(brain, first + 8_000L, 25)
        assertNotNull(firstLane(s3, AssistWarning.LANE_LEFT))
    }

    @Test
    fun laneSuppressedBySignal() {
        // Sol sinyal sürekli açık: hiç uyarı yok.
        val s = driftLeft(AssistBrain(), 0L, 25, signal = { TurnSignal.LEFT })
        assertNull(firstLane(s, AssistWarning.LANE_LEFT))
        // Herhangi bir sinyal (sağ) sonrası 5 sn bastırma.
        val brain = AssistBrain()
        brain.update(0L, 80f, TurnSignal.RIGHT, lanes(0.0))
        val s2 = driftLeft(brain, step, 20) // 0.2 .. 4.0 sn
        assertNull(firstLane(s2, AssistWarning.LANE_LEFT))
        // 5 sn geçince uyarabilir
        val s3 = driftLeft(brain, 5_200L, 25)
        assertNotNull(firstLane(s3, AssistWarning.LANE_LEFT))
    }

    @Test
    fun laneSuppressedOnLowConfidence() {
        val s = driftLeft(AssistBrain(), 0L, 25, conf = 0.5f)
        assertTrue(s.all { it.second.warning == null })
        assertTrue(s.all { it.second.laneOffsetFraction == null })
    }

    @Test
    fun laneNoWarningWhenMovingAwayFromLine() {
        val brain = AssistBrain()
        // Sola yakın ama sağa (merkeze) doğru dönüyor.
        val s = (0 until 20).map { i ->
            val t = i * step
            brain.update(t, 80f, TurnSignal.NONE, lanes(0.27 - 0.005 * i))
        }
        assertTrue(s.all { it.warning == null })
    }

    @Test
    fun gapComputed() {
        // 72 km/s = 20 m/sn, 15 m → 0.75 sn
        val st = AssistBrain().update(0L, 72f, TurnSignal.NONE, lead(15f))
        assertEquals(0.75f, st.gapSeconds!!, 1e-3f)
        // şeritte olmayan / mesafesiz algılama öndeki araç sayılmaz
        val side = VisionResult(
            detections = listOf(
                Detection(VehicleClass.CAR, 0.9f, NBox(0.05f, 0.4f, 0.2f, 0.5f), 8f, aheadInLane = false),
                Detection(VehicleClass.CAR, 0.9f, NBox(0.45f, 0.4f, 0.55f, 0.5f), null, aheadInLane = true),
            ),
            running = true,
        )
        assertNull(AssistBrain().update(0L, 72f, TurnSignal.NONE, side).gapSeconds)
    }

    @Test
    fun noHeadwayBelowSpeed() {
        val brain = AssistBrain()
        // 25 km/s ≈ 6.9 m/sn, 5 m → 0.72 sn ama hız < 30
        val s = (0 until 30).map { brain.update(it * step, 25f, TurnSignal.NONE, lead(5f)) }
        assertTrue(s.all { it.warning == null })
    }

    @Test
    fun headwaySustainedTwoSeconds() {
        val brain = AssistBrain()
        val s = (0..15).map { i -> (i * step) to brain.update(i * step, 72f, TurnSignal.NONE, lead(15f)) }
        val hit = s.first { it.second.warning == AssistWarning.HEADWAY }
        assertEquals(2_000L, hit.first)
        assertTrue(s.filter { it.first < 2_000L }.all { it.second.warning == null })
    }

    @Test
    fun headwayResetWhenGapRecovers() {
        val brain = AssistBrain()
        for (i in 0..8) brain.update(i * step, 72f, TurnSignal.NONE, lead(15f)) // 1.6 sn
        brain.update(9 * step, 72f, TurnSignal.NONE, lead(40f)) // 2 sn → sayaç sıfırlanır
        val s = (10..18).map { brain.update(it * step, 72f, TurnSignal.NONE, lead(15f)) } // 2.0..3.6 sn
        assertTrue(s.all { it.warning == null })
    }

    @Test
    fun headwayCooldown() {
        val brain = AssistBrain()
        val s = (0..149).map { i -> (i * step) to brain.update(i * step, 72f, TurnSignal.NONE, lead(15f)) } // 0..29.8 sn
        val fires = s.filter { it.second.warning == AssistWarning.HEADWAY }.map { it.first }
        assertEquals(listOf(2_000L, 22_000L), fires)
    }

    @Test
    fun disabledWarningsDoNotFire() {
        val brain = AssistBrain()
        val s = (0..20).map { brain.update(it * step, 72f, TurnSignal.NONE, lead(15f), headwayEnabled = false) }
        assertTrue(s.all { it.warning == null })
        assertNotNull(s.last().gapSeconds)
    }
}
