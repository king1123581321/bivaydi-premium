package com.bivaydi.premium.core.vehicle.dashcam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class SentryPolicyTest {

    private val home = SafePlace("Ev", GeoPoint(41.0151, 28.9795))

    @Test fun geoParse() {
        assertEquals(GeoPoint(41.0151, 28.9795), GeoPoint.parse("41.0151,28.9795"))
        assertEquals(GeoPoint(41.0, 29.0), GeoPoint.parse(" 41.0 ; 29.0 "))
        assertNull(GeoPoint.parse(""))
        assertNull(GeoPoint.parse("0,0"))
        assertNull(GeoPoint.parse("91,10"))
    }

    @Test fun safePlaceRadius() {
        // ~111 m kuzey
        val near = GeoPoint(41.0161, 28.9795)
        assertNotNull(SafePlaces.inside(listOf(home), near, 150.0))
        assertNull(SafePlaces.inside(listOf(home), near, 80.0))
        assertNull(SafePlaces.inside(listOf(home), null, 1000.0))
    }

    @Test fun batteryGuardVerifiedAndTimeLimited() {
        assertFalse(BatteryGuard.evaluate(15f, true, 20f, 0, 1, 6 * 3_600_000L).allowed)
        assertTrue(BatteryGuard.evaluate(55f, true, 20f, 0, 100 * 3_600_000L, 6 * 3_600_000L).allowed)
        // doğrulanmamış: değer ne olursa olsun yalnız süre
        assertTrue(BatteryGuard.evaluate(5f, false, 20f, 0, 3_600_000L, 6 * 3_600_000L).allowed)
        val v = BatteryGuard.evaluate(null, false, 20f, 0, 6 * 3_600_000L, 6 * 3_600_000L)
        assertFalse(v.allowed)
        assertTrue(v.reason!!.contains("6 sa"))
    }

    private fun gate(
        armed: Boolean = true, parked: Boolean = true, loc: GeoPoint? = GeoPoint(41.1, 29.1),
        battery: BatteryVerdict = BatteryVerdict(true, null), cam: Boolean = true,
    ) = SentryGate.evaluate(SentryGateInput(armed, parked, loc, listOf(home), 150.0, battery, cam))

    @Test fun gateOrder() {
        assertEquals(SentryActivity.OFF, gate(armed = false).activity)
        assertEquals(SentryActivity.NOT_PARKED, gate(parked = false).activity)
        assertEquals(SentryActivity.LOW_BATTERY, gate(battery = BatteryVerdict(false, "x")).activity)
        assertEquals(SentryActivity.SAFE_PLACE, gate(loc = home.point).activity)
        assertEquals(SentryActivity.NO_CAMERA, gate(cam = false).activity)
        assertTrue(gate().watching)
        assertTrue(gate(loc = null).detail.contains("konum bilinmiyor"))
    }

    // ---------------------------------------------------------------- tetik süzgeci

    private fun det(l: SentryLabel, x: Float, s: Float = 0.8f, w: Float = 0.2f) =
        SentryDetection(l, s, NormBox(x, 0.3f, x + w, 0.7f))

    @Test fun parkedNeighbourDuringWarmupNeverTriggers() {
        val f = SentryTriggerFilter(warmupMs = 5_000)
        f.reset(0)
        assertTrue(f.feed(1_000, listOf(det(SentryLabel.VEHICLE, 0.1f))).isEmpty())
        for (t in 2_000L..120_000L step 1_000L) {
            assertTrue(f.feed(t, listOf(det(SentryLabel.VEHICLE, 0.1f))).isEmpty())
        }
        assertEquals(1, f.backgroundCount)
    }

    @Test fun newPersonNeedsTwoFramesThenCooldown() {
        val f = SentryTriggerFilter(cooldownMs = 60_000)
        f.reset(0)
        assertTrue(f.feed(10_000, listOf(det(SentryLabel.PERSON, 0.5f))).isEmpty())
        val t = f.feed(10_500, listOf(det(SentryLabel.PERSON, 0.52f)))
        assertEquals(1, t.size)
        assertEquals(SentryLabel.PERSON, t[0].detection.label)
        // aynı kişi: tekrar yok
        assertTrue(f.feed(11_000, listOf(det(SentryLabel.PERSON, 0.54f))).isEmpty())
        // başka kişi soğuma içinde: yok
        f.feed(20_000, listOf(det(SentryLabel.PERSON, 0.0f)))
        assertTrue(f.feed(20_500, listOf(det(SentryLabel.PERSON, 0.0f))).isEmpty())
        // soğuma sonrası yeni kişi
        f.feed(80_000, listOf(det(SentryLabel.PERSON, 0.75f, w = 0.1f)))
        assertEquals(1, f.feed(80_500, listOf(det(SentryLabel.PERSON, 0.75f, w = 0.1f))).size)
    }

    @Test fun singleFrameLowScoreTinyAndDisabledIgnored() {
        val f = SentryTriggerFilter()
        f.reset(0)
        assertTrue(f.feed(10_000, listOf(det(SentryLabel.ANIMAL, 0.3f))).isEmpty())
        assertTrue(f.feed(10_500, listOf(det(SentryLabel.ANIMAL, 0.3f, s = 0.3f))).isEmpty())
        assertTrue(f.feed(11_000, listOf(SentryDetection(SentryLabel.ANIMAL, 0.9f, NormBox(0.5f, 0.5f, 0.52f, 0.52f)))).isEmpty())
        f.enabled = setOf(SentryLabel.PERSON)
        f.feed(12_000, listOf(det(SentryLabel.VEHICLE, 0.6f)))
        assertTrue(f.feed(12_500, listOf(det(SentryLabel.VEHICLE, 0.6f))).isEmpty())
    }

    @Test fun cameraCycleRotatesAndHolds() {
        val c = CameraCycle(dwellMs = 20_000, holdAfterTriggerMs = 30_000)
        val cams = listOf("0", "1", "2")
        assertEquals("0", c.current(cams, 0))
        assertEquals("0", c.current(cams, 19_000))
        assertEquals("1", c.current(cams, 20_000))
        c.onTrigger(25_000)
        assertEquals("1", c.current(cams, 50_000))
        assertEquals("2", c.current(cams, 55_000))
        assertEquals("0", c.current(listOf("0"), 999_000))
        assertNull(c.current(emptyList(), 0))
    }

    @Test fun cameraSetHonestText() {
        assertTrue(CameraSetPolicy.describe(listOf("0"), emptyList(), emptyList()).contains("erişilebilen kamera yok"))
        assertEquals("Kamera #0 kaydedilir.", CameraSetPolicy.describe(listOf("0"), listOf("0", "1"), emptyList()))
        val t = CameraSetPolicy.describe(listOf("0", "1", "5"), listOf("0", "1"), listOf(setOf("0", "1")))
        assertTrue(t.contains("sırayla"))
        assertTrue(t.contains("aynı anda açabileceğini"))
        assertTrue(t.contains("#5"))
    }

    // ---------------------------------------------------------------- YUV → ARGB

    /** 4×2 kaynak, her pikselin Y'si benzersiz; U=V=128 (gri) → R=G=B=Y. */
    private fun planes(w: Int, h: Int): YuvFrameConverter.Planes {
        val y = ByteArray(w * h) { (it * 10 + 10).toByte() }
        val uv = ByteArray((w / 2) * (h / 2)) { 128.toByte() }
        return YuvFrameConverter.Planes(ByteBuffer.wrap(y), w, 1, ByteBuffer.wrap(uv), ByteBuffer.wrap(uv.copyOf()), w / 2, 1)
    }

    private fun lum(argb: Int) = argb and 0xFF

    @Test fun yuvRotationMapsCorners() {
        val w = 4; val h = 2
        val p = planes(w, h)
        fun yAt(x: Int, y: Int) = (y * w + x) * 10 + 10
        val d0 = IntArray(8)
        assertTrue(YuvFrameConverter.convert(p, w, h, 0, d0, 4, 2))
        assertEquals(yAt(0, 0), lum(d0[0]))
        assertEquals(yAt(3, 1), lum(d0[7]))
        // 90° saat yönü: dik görüntü 2×4; sol üst = kaynağın sol alt köşesi
        val d90 = IntArray(8)
        YuvFrameConverter.convert(p, w, h, 90, d90, 2, 4)
        assertEquals(yAt(0, 1), lum(d90[0]))
        assertEquals(yAt(0, 0), lum(d90[1]))
        assertEquals(yAt(3, 0), lum(d90[7]))
        val d180 = IntArray(8)
        YuvFrameConverter.convert(p, w, h, 180, d180, 4, 2)
        assertEquals(yAt(3, 1), lum(d180[0]))
        val d270 = IntArray(8)
        YuvFrameConverter.convert(p, w, h, 270, d270, 2, 4)
        assertEquals(yAt(3, 0), lum(d270[0]))
        assertEquals(yAt(0, 1), lum(d270[7]))
        assertEquals(0xFF, d270[0] ushr 24)
    }

    @Test fun yuvCenterCropAndColor() {
        // 4×2 kaynaktan 1×1: merkez kırpma → orta sütunlardan biri
        val p = planes(4, 2)
        val d = IntArray(1)
        YuvFrameConverter.convert(p, 4, 2, 0, d, 1, 1)
        assertTrue(lum(d[0]) in listOf(30, 40, 70, 80))
        // saf kırmızıya yakın: Y=76, U=85, V=255
        val red = YuvFrameConverter.Planes(
            ByteBuffer.wrap(byteArrayOf(76, 76, 76, 76)), 2, 1,
            ByteBuffer.wrap(byteArrayOf(85.toByte())), ByteBuffer.wrap(byteArrayOf(255.toByte())), 1, 1,
        )
        val out = IntArray(1)
        YuvFrameConverter.convert(red, 2, 2, 0, out, 1, 1)
        assertTrue(((out[0] shr 16) and 0xFF) > 240)
        assertTrue(((out[0] shr 8) and 0xFF) < 20)
        assertFalse(YuvFrameConverter.convert(red, 2, 2, 0, IntArray(0), 1, 1))
    }
}
