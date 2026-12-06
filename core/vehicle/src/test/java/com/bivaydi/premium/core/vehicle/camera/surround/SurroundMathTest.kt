package com.bivaydi.premium.core.vehicle.camera.surround

import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class SurroundProjectionTest {
    private val cal = SurroundCalibration.defaults()

    @Test
    fun `optik eksendeki nokta görüntü merkezine düşer`() {
        val c = cal.camera(SurroundPosition.FRONT)
        val b = SurroundProjection.basis(c)
        val p = floatArrayOf(c.xM + b.f[0] * 3f, c.yM + b.f[1] * 3f, c.heightM + b.f[2] * 3f)
        val uv = SurroundProjection.project(c, b, 1.6f, p[0], p[1], p[2])!!
        assertEquals(0.5f, uv[0], 1e-4f)
        assertEquals(0.5f, uv[1], 1e-4f)
    }

    @Test
    fun `ön kamera için aracın solu görüntünün solunda, zemin görüntünün altında`() {
        val c = cal.camera(SurroundPosition.FRONT)
        val b = SurroundProjection.basis(c)
        val left = SurroundProjection.project(c, b, 1.6f, 5f, 2f, 0f)!!
        val right = SurroundProjection.project(c, b, 1.6f, 5f, -2f, 0f)!!
        assertTrue(left[0] < 0.5f && right[0] > 0.5f)
        val near = SurroundProjection.project(c, b, 1.6f, 3f, 0f, 0f)!!
        assertTrue(near[1] > 0.5f)
    }

    @Test
    fun `kameranın arkasındaki nokta görülmez`() {
        val c = cal.camera(SurroundPosition.FRONT)
        val b = SurroundProjection.basis(c)
        assertNull(SurroundProjection.project(c, b, 1.6f, -3f, 0f, 1f))
    }

    @Test
    fun `aynalama u eksenini çevirir`() {
        val c = cal.camera(SurroundPosition.REAR)
        val b = SurroundProjection.basis(c)
        val a = SurroundProjection.project(c, b, 1.6f, -5f, 1f, 0f)!!
        val m = SurroundProjection.project(c.copy(flipX = true), b, 1.6f, -5f, 1f, 0f)!!
        assertEquals(1f - a[0], m[0], 1e-5f)
    }

    @Test
    fun `ters izdüşüm izdüşümle tutarlı (bozulma katsayılarıyla)`() {
        for (pos in SurroundPosition.entries) {
            val c = cal.camera(pos).copy(k1 = 0.02f, k2 = -0.01f, strength = 1.2f)
            val b = SurroundProjection.basis(c)
            for ((u, v) in listOf(0.3f to 0.6f, 0.5f to 0.5f, 0.7f to 0.8f)) {
                val ray = SurroundProjection.unproject(c, b, 1.6f, u, v)
                val p = floatArrayOf(c.xM + ray[0] * 2f, c.yM + ray[1] * 2f, c.heightM + ray[2] * 2f)
                val uv = SurroundProjection.project(c, b, 1.6f, p[0], p[1], p[2])!!
                assertEquals("$pos u", u, uv[0], 1e-3f)
                assertEquals("$pos v", v, uv[1], 1e-3f)
            }
        }
    }

    @Test
    fun `varsayılan kurulumda her dikiş noktası iki komşu kamerada da görünür`() {
        for ((a, b, angle) in SurroundProjection.seams(cal)) {
            val ca = cal.cameras[a]; val cb = cal.cameras[b]
            val ba = SurroundProjection.basis(ca); val bb = SurroundProjection.basis(cb)
            val visible = SurroundProjection.seamSamplePoints(angle).count { pt ->
                SurroundProjection.project(ca, ba, 1.6f, pt[0], pt[1], 0f) != null &&
                    SurroundProjection.project(cb, bb, 1.6f, pt[0], pt[1], 0f) != null
            }
            assertTrue("dikiş $a-$b görünür nokta: $visible", visible >= 2)
        }
    }

    @Test
    fun `bölge ağırlıkları toplamı her yönde 1`() {
        for (deg in 0 until 360 step 3) {
            val r = Math.toRadians(deg.toDouble())
            val w = SurroundProjection.sectorWeights(cal, (6 * cos(r)).toFloat(), (6 * sin(r)).toFloat())
            assertEquals("açı $deg", 1f, w.sum(), 1e-4f)
        }
    }

    @Test
    fun `dikişte iki komşunun ağırlığı yarı yarıya`() {
        val c = SurroundProjection.cornerAngle(cal)
        val w = SurroundProjection.sectorWeights(cal, 5f * cos(c), 5f * sin(c))
        assertEquals(0.5f, w[SurroundPosition.FRONT.ordinal], 1e-3f)
        assertEquals(0.5f, w[SurroundPosition.LEFT.ordinal], 1e-3f)
    }

    @Test
    fun `kâse ağı dizinleri sınırda ve duvar yükseliyor`() {
        val m = BowlMesh.build(cal)
        assertTrue(m.vertexCount < 32767)
        assertTrue(m.indices.all { it >= 0 && it < m.vertexCount })
        val maxZ = (0 until m.vertexCount).maxOf { m.vertices[it * 3 + 2] }
        assertEquals(cal.wallHeightM, maxZ, 1e-4f)
    }
}

class ExposureEqualizerTest {
    @Test
    fun `parlak kameranın kazancı düşer, komşular eşitlenir`() {
        val eq = ExposureEqualizer(sigmaG = 1f) // düzenlemeyi gevşet: eşitleme baskın
        val samples = listOf(
            ExposureEqualizer.OverlapSample(0, 2, 0.8f, 0.4f),
            ExposureEqualizer.OverlapSample(0, 3, 0.8f, 0.4f),
            ExposureEqualizer.OverlapSample(1, 2, 0.4f, 0.4f),
            ExposureEqualizer.OverlapSample(1, 3, 0.4f, 0.4f),
        )
        val g = eq.solve(samples)
        assertTrue(g[0] < g[2])
        assertEquals(g[0] * 0.8f, g[2] * 0.4f, 0.05f)
    }

    @Test
    fun `örnek yoksa kazanç 1, sınırlar korunur, EMA yumuşak`() {
        val eq = ExposureEqualizer()
        val g0 = eq.solve(emptyList())
        assertTrue(g0.all { abs(it - 1f) < 1e-5f })
        val extreme = listOf(ExposureEqualizer.OverlapSample(0, 1, 0.9f, 0.05f))
        assertTrue(eq.solve(extreme).all { it in 0.6f..1.6f })
        val after = eq.update(extreme)
        assertTrue(after.all { abs(it - 1f) < 0.15f }) // tek adımda sıçramaz
    }
}

class OrbitAndGateTest {
    @Test
    fun `kritik sönümlü yay aşmadan hedefe varır`() {
        val s = CriticallyDampedSpring(0f, omega = 8f)
        var maxV = 0f
        repeat(200) { maxV = maxOf(maxV, s.step(10f, 1f / 60f)) }
        assertEquals(10f, s.value, 1e-2f)
        assertTrue(maxV <= 10f + 1e-3f)
    }

    @Test
    fun `durgun araçta ölü bölge sanal kamerayı tam sabitler`() {
        val o = OrbitCameraController(OrbitPose.BIRDS_EYE)
        o.setPreset(SurroundPreset.REAR)
        var pose = o.step(0.016f, 0f)
        repeat(400) { pose = o.step(0.016f, 0f) }
        assertEquals(OrbitPose.REAR.yawDeg, ((pose.yawDeg % 360f) + 360f) % 360f, 1e-4f)
        assertEquals(OrbitPose.REAR.pitchDeg, pose.pitchDeg, 1e-4f)
        val again = o.step(0.016f, 0f)
        assertEquals(pose, again)
    }

    @Test
    fun `sürükleme serbest moda geçirir ve eğim sınırlıdır`() {
        val o = OrbitCameraController()
        o.drag(0f, 10_000f)
        assertEquals(SurroundPreset.FREE, o.preset)
        assertEquals(OrbitCameraController.MAX_PITCH, o.goalPose().pitchDeg, 1e-4f)
        o.zoom(100f)
        assertEquals(OrbitCameraController.MIN_DIST, o.goalPose().distanceM, 1e-4f)
    }

    @Test
    fun `yaw en kısa yoldan döner`() {
        val o = OrbitCameraController(OrbitPose(170f, 45f, 7f, 0f))
        o.drag(-80f, 0f, degPerPx = 0.25f) // hedef 190°
        val p = o.step(0.05f, 10f)
        assertTrue(p.yawDeg > 170f)
    }

    @Test
    fun `360 yalnız P ve R'de açılır`() {
        val g = SurroundSafetyGate()
        assertTrue(g.update(0f, Gear.P, true))
        assertTrue(g.update(5f, Gear.R, true))
        assertFalse(g.update(5f, Gear.D, true))
        assertFalse(g.update(0f, Gear.N, true))
        assertFalse(g.update(0f, Gear.R, false))  // demo vitesine güvenilmez
    }

    @Test
    fun `açma planı sınır ve eşzamanlı küme`() {
        val p1 = OpenPlanner.plan(listOf("2", "0", "1", "3", "4"), emptyList(), 4)
        assertEquals(listOf("2", "0", "1", "3"), p1.ids)
        assertEquals(listOf("4"), p1.skipped)
        assertFalse(p1.guaranteed)
        val p2 = OpenPlanner.plan(listOf("0", "1"), listOf(setOf("0", "1", "2")), 4)
        assertTrue(p2.guaranteed)
    }

    @Test
    fun `kamera referansı kodlama`() {
        assertEquals(CameraRef("3", "7"), CameraRef.parse("3/7"))
        assertEquals(CameraRef("3"), CameraRef.parse("3"))
        assertNull(CameraRef.parse(""))
        assertNotNull(CameraRef.parse(CameraRef("5", "9").encode()))
    }
}
