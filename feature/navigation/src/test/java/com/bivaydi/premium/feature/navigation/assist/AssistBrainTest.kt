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

    @Test
    fun headwayUsesSmoothedDistance() {
        val brain = AssistBrain()
        // Tek karelik 15 → 13 m oynaması (kapı < 6 m: aynı iz) aralığı tam o kadar oynatmamalı.
        for (i in 0..9) brain.update(i * step, 72f, TurnSignal.NONE, lead(15f))
        val st = brain.update(10 * step, 72f, TurnSignal.NONE, lead(13f))
        assertTrue(st.gapSeconds!! > 13f / 20f)
        assertTrue(st.leadDistanceM!! in 13f..15f)
    }

    // ---------------------------------------------------------------- ≈ çarpışma uyarısı (deneysel)

    private fun leadVr(distanceM: Float?, score: Float = 0.9f) = VisionResult(
        detections = if (distanceM == null) emptyList() else
            listOf(Detection(VehicleClass.CAR, score, NBox(0.45f, 0.4f, 0.55f, 0.5f), distanceM, aheadInLane = true)),
        running = true,
    )

    /**
     * 72 km/s'te giderken öndeki araç 50 m'de, aramızdaki mesafe [closing] m/sn ile kapanıyor (5 kare/sn).
     * Mesafe [floorM] altına inmez (ondan sonra sabit kalır).
     */
    private fun approach(
        brain: AssistBrain,
        frames: Int,
        closing: Float = 12f,
        speed: Float = 72f,
        score: Float = 0.9f,
        enabled: Boolean = true,
        t0: Long = 0L,
        startM: Float = 50f,
        floorM: Float = 4f,
        drop: (Int) -> Boolean = { false },
    ): List<Pair<Long, AssistState>> = (0 until frames).map { i ->
        val t = t0 + i * step
        val d = maxOf(floorM, startM - closing * i * step / 1000f)
        t to brain.update(t, speed, TurnSignal.NONE, leadVr(if (drop(i)) null else d, score), collisionEnabled = enabled)
    }

    private fun fires(s: List<Pair<Long, AssistState>>, w: AssistWarning) = s.filter { it.second.warning == w }.map { it.first }

    @Test
    fun collisionFiresWhenTtcShortAndSustained() {
        val s = approach(AssistBrain(), 20)
        val hits = fires(s, AssistWarning.COLLISION)
        assertEquals(1, hits.size)
        val t = hits.first()
        val st = s.first { it.first == t }.second
        assertTrue(st.collisionRisk)
        assertTrue(st.ttcSeconds!! < 2.0f)
        // Gerçek TTC de < 2 sn olmalı (50 − 12·t) / 12
        val trueTtc = (50f - 12f * t / 1000f) / 12f
        assertTrue("gerçek TTC $trueTtc", trueTtc < 2.0f)
        // En az 3 ardışık riskli kare + iz olgunluğu: ilk riskli kareden ≥ 2 kare sonra
        val firstRisky = s.first { (it.second.ttcSeconds ?: 99f) < 2f }.first
        assertTrue(t >= firstRisky + 2 * step)
        // Uyarıdan önce aralık/takip uyarısı ya da başka uyarı yok
        assertTrue(s.filter { it.first < t }.all { it.second.warning == null })
    }

    @Test
    fun collisionDisabledByDefaultButTtcPublished() {
        val brain = AssistBrain()
        val s = (0 until 20).map { i ->
            val t = i * step
            brain.update(t, 72f, TurnSignal.NONE, leadVr(maxOf(4f, 50f - 12f * t / 1000f)), headwayEnabled = false)
        }
        assertTrue(s.none { it.warning == AssistWarning.COLLISION })
        assertTrue(s.none { it.collisionRisk })
        assertTrue(s.any { (it.ttcSeconds ?: 99f) < 2f })
    }

    @Test
    fun collisionSilentBelowSpeed() {
        // 25 km/s ≈ 6.9 m/sn; öndeki araç duruyor → yaklaşma ≈ 6.9 m/sn
        val s = approach(AssistBrain(), 30, closing = 6.9f, speed = 25f, startM = 20f)
        assertTrue(fires(s, AssistWarning.COLLISION).isEmpty())
    }

    @Test
    fun collisionSilentOnLowScore() {
        val s = approach(AssistBrain(), 20, score = 0.4f)
        assertTrue(fires(s, AssistWarning.COLLISION).isEmpty())
    }

    @Test
    fun collisionNeedsConsecutiveMeasuredFrames() {
        // Her 3. karede algılama yok (iz tahminle sürer ama ardışıklık bozulur) → en fazla 2 ardışık.
        val s = approach(AssistBrain(), 20, drop = { it % 3 == 2 })
        assertTrue(fires(s, AssistWarning.COLLISION).isEmpty())
    }

    @Test
    fun collisionCooldown() {
        val brain = AssistBrain()
        // Mesafe 4 m'de sabitlenir; TTC için yaklaşma kalmaz → risk söner. Ardından yeni bir yaklaşma.
        val s1 = approach(brain, 25)
        val first = fires(s1, AssistWarning.COLLISION)
        assertEquals(1, first.size)
        // 8 sn dolmadan ikinci yaklaşma (yeni iz: 50 m'ye sıçrama) → sessiz
        val t1 = s1.last().first + step
        val s2 = approach(brain, 20, t0 = t1).filter { it.first < first[0] + 8_000L }
        assertTrue(fires(s2, AssistWarning.COLLISION).isEmpty())
        // Bekleme dolunca yeniden uyarabilir
        val s3 = approach(brain, 20, t0 = first[0] + 8_000L + 10 * step)
        assertEquals(1, fires(s3, AssistWarning.COLLISION).size)
    }

    @Test
    fun collisionIgnoresSingleFrameGlitch() {
        val brain = AssistBrain()
        // 30 m'de sabit takip (aynı hız); tek karelik yanlış 8 m ölçümü → yeni iz, olgun değil → sessiz
        val s = (0 until 40).map { i ->
            val d = if (i == 20 || i == 21) 8f else 30f
            brain.update(i * step, 72f, TurnSignal.NONE, leadVr(d), headwayEnabled = false, collisionEnabled = true)
        }
        assertTrue(s.none { it.warning == AssistWarning.COLLISION })
    }

    @Test
    fun collisionSilentOnNoisySteadyFollowing() {
        val brain = AssistBrain()
        val rnd = kotlin.random.Random(11)
        val s = (0 until 300).map { i ->
            val d = 25f + (rnd.nextFloat() - 0.5f) * 3f // ±1.5 m tek kamera gürültüsü
            brain.update(i * step, 90f, TurnSignal.NONE, leadVr(d), collisionEnabled = true)
        }
        assertTrue(s.none { it.warning == AssistWarning.COLLISION })
    }

    @Test
    fun collisionSuppressesFollowUpHeadway() {
        val brain = AssistBrain()
        // Hızla yaklaş, sonra 12 m'de (0.6 sn aralık) kal: çarpışma uyarısından sonra 20 sn "mesafe" uyarısı çalmaz.
        val s = approach(brain, 100, floorM = 12f)
        assertEquals(1, fires(s, AssistWarning.COLLISION).size)
        assertTrue(fires(s, AssistWarning.HEADWAY).isEmpty())
    }

    // ---------------------------------------------------------------- öndeki araç kalktı

    /** Dururken (0 km/s) öndeki araç [baseM] m'de [waitMs] bekler, sonra [accel] m/sn² ile uzaklaşır. */
    private fun kickoff(
        brain: AssistBrain,
        waitMs: Long = 4_000L,
        totalMs: Long = 8_000L,
        baseM: Float = 6f,
        accel: Float = 1.5f,
        speed: (Long) -> Float = { 0f },
        enabled: Boolean = true,
        t0: Long = 0L,
    ): List<Pair<Long, AssistState>> = (0..(totalMs / step).toInt()).map { i ->
        val t = t0 + i * step
        val rel = t - t0
        val moving = (rel - waitMs).coerceAtLeast(0L) / 1000f
        val d = baseM + 0.5f * accel * moving * moving
        t to brain.update(t, speed(rel), TurnSignal.NONE, leadVr(d), departEnabled = enabled)
    }

    @Test
    fun leadDepartedNotifiesOnce() {
        val s = kickoff(AssistBrain())
        val hits = fires(s, AssistWarning.LEAD_DEPARTED)
        assertEquals(1, hits.size)
        val t = hits.first()
        // 3 m uzaklaşma (1.5 m/sn² ile ≈ 2 sn) + yumuşatma gecikmesi
        assertTrue("t=$t", t in 5_800L..7_500L)
    }

    @Test
    fun leadDepartedNeedsThreeSecondsStopped() {
        // Öndeki araç 1 sn sonra kalkıyor; 3 m'yi ≈ 3 sn'de geçer ama yalnız 3 sn dolduktan sonra bildirilebilir
        val s = kickoff(AssistBrain(), waitMs = 0L, totalMs = 2_800L, accel = 3f)
        assertTrue(fires(s, AssistWarning.LEAD_DEPARTED).isEmpty())
    }

    @Test
    fun leadDepartedSilentWhenDisabledOrMovingOrFar() {
        assertTrue(fires(kickoff(AssistBrain(), enabled = false), AssistWarning.LEAD_DEPARTED).isEmpty())
        assertTrue(fires(kickoff(AssistBrain(), speed = { 12f }), AssistWarning.LEAD_DEPARTED).isEmpty())
        assertTrue(fires(kickoff(AssistBrain(), baseM = 30f), AssistWarning.LEAD_DEPARTED).isEmpty())
    }

    @Test
    fun leadDepartedSilentOnNoise() {
        val brain = AssistBrain()
        val rnd = kotlin.random.Random(5)
        val s = (0 until 200).map { i ->
            val d = 7f + (rnd.nextFloat() - 0.5f) * 1.2f
            brain.update(i * step, 0f, TurnSignal.NONE, leadVr(d), departEnabled = true)
        }
        assertTrue(s.none { it.warning == AssistWarning.LEAD_DEPARTED })
    }

    @Test
    fun leadDepartedRearmsAfterDriving() {
        val brain = AssistBrain()
        val s1 = kickoff(brain)
        assertEquals(1, fires(s1, AssistWarning.LEAD_DEPARTED).size)
        // Aynı durakta tekrar yok
        val t1 = s1.last().first + step
        val s2 = kickoff(brain, t0 = t1)
        assertTrue(fires(s2, AssistWarning.LEAD_DEPARTED).isEmpty())
        // Sürüp (≥ 8 km/s) yeniden durunca bildirim yeniden kurulur
        val t2 = s2.last().first + step
        brain.update(t2, 20f, TurnSignal.NONE, leadVr(10f), departEnabled = true)
        val s3 = kickoff(brain, t0 = t2 + step)
        assertEquals(1, fires(s3, AssistWarning.LEAD_DEPARTED).size)
    }
}
