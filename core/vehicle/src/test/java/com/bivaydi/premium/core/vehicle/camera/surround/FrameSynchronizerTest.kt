package com.bivaydi.premium.core.vehicle.camera.surround

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameSynchronizerTest {
    private val ms = 1_000_000L

    private fun FrameSynchronizer.feed(cam: Int, tMs: Long, slot: Int, arrivalMs: Long = tMs) = push(cam, tMs * ms, slot, arrivalMs * ms)

    @Test
    fun `aynı anda gelen kareler eşlenir`() {
        val s = FrameSynchronizer()
        for (c in 0 until 4) s.feed(c, 1000 + c.toLong(), 0)
        val sel = s.select(1010 * ms)
        assertTrue(sel.synced)
        assertArrayEquals(intArrayOf(0, 0, 0, 0), sel.slots)
        assertEquals(3 * ms, sel.spreadNs)
    }

    @Test
    fun `öne geçen kamera eski karesiyle eşlenir`() {
        val s = FrameSynchronizer()
        // Kamera 0..2: t=1000; kamera 3: t=1000 ve t=1033 (bir kare önde)
        for (c in 0 until 3) s.feed(c, 1000, 0)
        s.feed(3, 1000, 0); s.feed(3, 1033, 1)
        val sel = s.select(1040 * ms)
        assertTrue(sel.synced)
        assertEquals(0, sel.slots[3])
        assertEquals(1000 * ms, sel.timestamps[3])
    }

    @Test
    fun `pencereye sığmayan kamera en yeni karesiyle eşlenmemiş gösterilir`() {
        val s = FrameSynchronizer()
        for (c in 0 until 3) s.feed(c, 1000, 0)
        s.feed(3, 1025, 2)
        val sel = s.select(1030 * ms)
        assertFalse(sel.synced)
        assertEquals(2, sel.slots[3])
        assertFalse(sel.inWindow[3])
        assertTrue(sel.inWindow[0] && sel.inWindow[1] && sel.inWindow[2])
    }

    @Test
    fun `en yeni tam küme seçilir`() {
        val s = FrameSynchronizer()
        for (c in 0 until 4) { s.feed(c, 1000, 0); s.feed(c, 1033 + c.toLong(), 1) }
        val sel = s.select(1040 * ms)
        assertTrue(sel.synced)
        assertArrayEquals(intArrayOf(1, 1, 1, 1), sel.slots)
    }

    @Test
    fun `zaman aşımındaki kamera ölü sayılır`() {
        val s = FrameSynchronizer(staleNs = 250 * ms)
        s.feed(0, 1000, 0, arrivalMs = 1000)
        s.feed(1, 1300, 0, arrivalMs = 1300)
        val sel = s.select(1310 * ms)
        assertFalse(sel.alive[0])
        assertTrue(sel.alive[1])
        assertEquals(-1, sel.slots[0])
        assertTrue(sel.synced) // tek canlı kamera kendi kendine eşlidir
    }

    @Test
    fun `hiç kamera yoksa boş seçim`() {
        val sel = FrameSynchronizer().select(0)
        assertFalse(sel.synced)
        assertArrayEquals(intArrayOf(-1, -1, -1, -1), sel.slots)
    }

    @Test
    fun `zaman geriye gitmez`() {
        val s = FrameSynchronizer()
        s.feed(0, 1000, 0); s.feed(1, 1000, 0)
        s.select(1001 * ms)
        // Kamera 1 yeni kare; kamera 0 yalnız eski karesine sahip ama daha önce gösterilenden eski kare seçilemez
        s.feed(1, 1033, 1)
        val sel = s.select(1034 * ms)
        assertTrue(sel.timestamps[0] >= 1000 * ms)
        assertTrue(sel.timestamps[1] >= 1000 * ms)
    }

    @Test
    fun `halka derinliği aşılınca en eski düşer, aynı yuva üzerine yazılınca eski kayıt silinir`() {
        val s = FrameSynchronizer(depth = 4)
        for (i in 0 until 6) s.feed(0, 1000L + i * 33, i % 4)
        val sel = s.select((1000L + 5 * 33 + 1) * ms)
        assertEquals(1, sel.slots[0]) // 5 % 4
    }

    @Test
    fun `zaman tabanı sıfırlanınca halka temizlenir`() {
        val s = FrameSynchronizer()
        s.feed(0, 50_000, 0)
        s.select(50_001 * ms)
        s.feed(0, 10, 1, arrivalMs = 50_010)
        val sel = s.select(50_011 * ms)
        assertEquals(1, sel.slots[0])
    }
}
