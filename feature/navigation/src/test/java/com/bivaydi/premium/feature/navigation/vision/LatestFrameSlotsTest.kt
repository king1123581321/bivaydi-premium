package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LatestFrameSlotsTest {

    @Test
    fun keepsOnlyLatestFramePerSource() {
        val dropped = ArrayList<Int>()
        val s = LatestFrameSlots<Int> { dropped += it }
        assertFalse(s.put("ar", 1))
        assertTrue(s.put("ar", 2))
        assertTrue(s.put("ar", 3))
        assertEquals(listOf(1, 2), dropped)
        assertEquals("ar" to 3, s.take())
        assertNull(s.take())
        assertFalse(s.hasPending())
    }

    @Test
    fun sourcesAreServedFairly() {
        val s = LatestFrameSlots<String>()
        // "ar" sürekli kare basıyor; "surround" yine de sırasını alır.
        s.put("ar", "a1"); s.put("surround", "s1")
        val first = s.take()!!.first
        s.put("ar", "a2")
        val second = s.take()!!.first
        assertTrue(first != second)
        s.put("ar", "a3"); s.put("surround", "s2")
        val third = s.take()!!.first
        assertEquals(first, third)
    }

    @Test
    fun clearReleasesPendingFrames() {
        val dropped = ArrayList<Int>()
        val s = LatestFrameSlots<Int> { dropped += it }
        s.put("a", 1); s.put("b", 2)
        s.clear("a")
        assertEquals(listOf(1), dropped)
        assertTrue(s.hasPending())
        s.clear()
        assertEquals(listOf(1, 2), dropped)
        assertFalse(s.hasPending())
    }
}
