package com.bivaydi.premium.core.vehicle.dashcam

import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class DashcamPolicyTest {

    // ---------------------------------------------------------------- park / kayıt modu

    @Test fun trustedGearDecidesImmediately() {
        val d = ParkedDetector()
        assertTrue(d.update(0, Gear.P, gearTrusted = true, speedKmh = 30f))
        assertFalse(d.update(1, Gear.D, gearTrusted = true, speedKmh = 0f))
    }

    @Test fun untrustedGearUsesSpeedHysteresis() {
        val d = ParkedDetector(stillMs = 60_000)
        assertFalse(d.update(0, Gear.P, gearTrusted = false, speedKmh = 0f))
        assertFalse(d.update(59_000, Gear.P, gearTrusted = false, speedKmh = 1f))
        assertTrue(d.update(60_000, null, gearTrusted = false, speedKmh = 0.5f))
        // 5 km/sa: kararsız bölge, park korunur
        assertTrue(d.update(61_000, null, gearTrusted = false, speedKmh = 5f))
        assertFalse(d.update(62_000, null, gearTrusted = false, speedKmh = 12f))
        // hız yok: önceki karar
        assertFalse(d.update(63_000, null, gearTrusted = false, speedKmh = null))
    }

    @Test fun recordModes() {
        assertTrue(RecordModePolicy.shouldRecord(true, RecordMode.DRIVING, parked = false))
        assertFalse(RecordModePolicy.shouldRecord(true, RecordMode.DRIVING, parked = true))
        assertTrue(RecordModePolicy.shouldRecord(true, RecordMode.PARKED, parked = true))
        assertFalse(RecordModePolicy.shouldRecord(true, RecordMode.PARKED, parked = false))
        assertTrue(RecordModePolicy.shouldRecord(true, RecordMode.ALWAYS, parked = true))
        assertFalse(RecordModePolicy.shouldRecord(false, RecordMode.ALWAYS, parked = true))
        assertEquals(RecordMode.DRIVING, RecordMode.fromKey("yok"))
        assertEquals(ClipLength.S15, ClipLength.fromKey(null))
    }

    // ---------------------------------------------------------------- boyut / kota

    @Test fun segmentBytesMatchClipLength() {
        val b = ClipSizing.segmentBytes(ClipLength.S15, 6_000_000)
        // 6 Mbps × 15 sn = 11,25 MB (+%8)
        assertEquals(12_150_000L, b)
        assertEquals(20 * ClipSizing.segmentBytes(ClipLength.S15, 6_000_000), ClipSizing.segmentBytes(ClipLength.M5, 6_000_000))
        assertEquals(1L shl 20, ClipSizing.segmentBytes(ClipLength.S15, 1000))
        assertEquals(6_000_000, ClipSizing.bitRateFor(1280, 720, hevc = false))
        assertEquals(10_000_000, ClipSizing.bitRateFor(1920, 1080, hevc = false))
        assertTrue(ClipSizing.bitRateFor(1280, 720, hevc = true) < 6_000_000)
    }

    private fun clip(id: String, start: Long, size: Long = 100, protected: Boolean = false) =
        ClipMeta(id, "$id.mp4", size, start, protected)

    @Test fun pruneDeletesOldestUnprotectedOnly() {
        val clips = listOf(clip("a", 1), clip("b", 2, protected = true), clip("c", 3), clip("d", 4), clip("e", 5))
        val p = LoopStoragePlanner.plan(clips, quotaBytes = 300, keep = setOf("e"))
        assertEquals(listOf("a", "c"), p.delete)
        assertEquals(300, p.usedAfterBytes)
        assertEquals(100, p.protectedBytes)
        assertFalse(p.overQuota)
    }

    @Test fun pruneNeverTouchesCurrentOrProtectedEvenOverQuota() {
        val clips = listOf(clip("a", 1, protected = true), clip("b", 2, protected = true), clip("c", 3))
        val p = LoopStoragePlanner.plan(clips, quotaBytes = 150, keep = setOf("c"))
        assertTrue(p.delete.isEmpty())
        assertTrue(p.overQuota)
        assertTrue(p.protectedHeavy)
    }

    @Test fun pruneFreesDeviceSpace() {
        val clips = listOf(clip("a", 1), clip("b", 2), clip("c", 3))
        val p = LoopStoragePlanner.plan(clips, quotaBytes = 10_000, freeBytes = 50, minFreeBytes = 200)
        assertEquals(listOf("a", "b"), p.delete)
    }

    // ---------------------------------------------------------------- koruma

    @Test fun protectsEventClipAndPreRoll() {
        val clips = listOf(clip("a", 0), clip("b", 15_000), clip("c", 30_000))
        val s = ClipProtection.select(clips, eventMs = 33_000, currentId = "c", nominalMs = 15_000)
        assertEquals(setOf("c", "b"), s.clipIds)
        // 30+15−33 = 12 sn kaldı ≥ 10 sn → sonraki gerekmez
        assertFalse(s.alsoNext)
        val late = ClipProtection.select(clips, eventMs = 40_000, currentId = "c", nominalMs = 15_000)
        assertEquals(setOf("c"), late.clipIds)
        assertTrue(late.alsoNext)
        val past = ClipProtection.select(clips, eventMs = 20_000, currentId = "c", nominalMs = 15_000)
        assertEquals(setOf("b", "a"), past.clipIds)
        assertFalse(past.alsoNext)
        val none = ClipProtection.select(emptyList(), 5, currentId = "x", nominalMs = 15_000)
        assertEquals(setOf("x"), none.clipIds)
    }

    // ---------------------------------------------------------------- sert fren

    @Test fun hardBrakeFromSpeedDrop() {
        val d = HardBrakeDetector(thresholdMs2 = 6f)
        assertNull(d.onSpeed(0, 60f))
        assertNull(d.onSpeed(500, 50f))
        // 60 → 30 km/sa, 1 sn: 8,3 m/s²
        val e = d.onSpeed(1_000, 30f)
        assertNotNull(e)
        assertEquals("hız", e!!.source)
        assertEquals(60f, e.fromKmh, 0.01f)
        // bekleme süresi
        assertNull(d.onSpeed(1_200, 0f))
    }

    @Test fun normalBrakingAndSlowSpeedIgnored() {
        val d = HardBrakeDetector(thresholdMs2 = 6f)
        d.onSpeed(0, 60f)
        // 60 → 50 km/sa / 1 sn: 2,8 m/s², Δv < 12
        assertNull(d.onSpeed(1_000, 50f))
        val slow = HardBrakeDetector()
        slow.onSpeed(0, 18f)
        assertNull(slow.onSpeed(500, 0f))
    }

    @Test fun accelPathNeedsSustainAndRealDeceleration() {
        val d = HardBrakeDetector(thresholdMs2 = 6f)
        d.onSpeed(0, 50f)
        d.onSpeed(500, 48f)
        // kısa darbe (çukur): 100 ms
        assertNull(d.onAccel(600, 12f))
        assertNull(d.onAccel(700, 2f))
        // hız düşmüyorsa (kasis), uzun da olsa tetik yok
        d.onSpeed(800, 50f)
        assertNull(d.onAccel(900, 9f))
        assertNull(d.onAccel(1_150, 9f))
        // gerçek fren: hız düşüyor + 250 ms
        d.onSpeed(1_200, 44f)
        val e = d.onAccel(1_200, 9f)
        assertNotNull(e)
        assertEquals("ivme", e!!.source)
    }

    @Test fun sensitivityMapsThreshold() {
        val d = HardBrakeDetector()
        d.applySensitivity(0f); assertEquals(8f, d.thresholdMs2, 0.001f)
        d.applySensitivity(1f); assertEquals(4f, d.thresholdMs2, 0.001f)
    }

    // ---------------------------------------------------------------- ad / codec / metin

    @Test fun clipNamesRoundTrip() {
        val tz = TimeZone.getTimeZone("Europe/Istanbul")
        val t = 1_796_640_153_123L
        val n = ClipNaming.clipName(t, "0", tz)
        assertTrue(n.startsWith("bivaydi_") && n.endsWith("_123_k0.mp4"))
        val (ms, cam) = ClipNaming.parse(n, tz)!!
        assertEquals(t, ms)
        assertEquals("0", cam)
        assertNull(ClipNaming.parse("tatil.mp4", tz))
        assertTrue(ClipNaming.snapshotName(t, "a/b", tz).endsWith("_kab.jpg"))
    }

    @Test fun eventCodecRoundTripAndSanitize() {
        val e = DashEvent(
            id = "e1", timeMs = 42, kind = DashEventKind.SENTRY,
            labels = setOf(SentryLabel.PERSON, SentryLabel.ANIMAL), cameraId = "0",
            clipIds = listOf("content://media/external/video/media/5", "/x/y.mp4"),
            snapshot = "content://media/external/images/media/9", score = 0.81f, note = "kapı\tönü\nsol",
        )
        val back = DashEventCodec.decode(DashEventCodec.encode(listOf(e, e.copy(id = "e2", kind = DashEventKind.MANUAL, labels = emptySet(), cameraId = null, clipIds = emptyList(), snapshot = null, score = null, note = ""))))
        assertEquals(2, back.size)
        assertEquals(e.copy(note = "kapı önü sol"), back[0])
        assertEquals(DashEventKind.MANUAL, back[1].kind)
        assertNull(back[1].snapshot)
        assertTrue(DashEventCodec.decode("bozuk satır\nv1\tx").isEmpty())
    }

    @Test fun storageText() {
        assertEquals("900 MB", StorageText.bytes(900L * 1024 * 1024))
        assertEquals("1,5 GB", StorageText.bytes(1536L * 1024 * 1024))
        assertEquals(0.5f, StorageText.fraction(5, 10), 0.001f)
        // 8 GB @ 6 Mbps ≈ 190 dk
        assertEquals(190, StorageText.minutesFor(8L * 1024 * 1024 * 1024, 6_000_000))
    }
}
