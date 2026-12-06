package com.bivaydi.premium.feature.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSlotTest {
    @Test fun idsRoundTripAndDefault() {
        HomeSlotContent.entries.forEach { assertEquals(it, HomeSlotContent.fromId(it.id)) }
        assertEquals(HomeSlotContent.entries.size, HomeSlotContent.entries.map { it.id }.toSet().size)
        assertEquals(HomeSlotContent.MUSIC, HomeSlotContent.fromId(null))
        assertEquals(HomeSlotContent.MUSIC, HomeSlotContent.fromId("bilinmeyen"))
    }

    @Test fun singleTargetsMapToProjection() {
        assertNull(HomeSlotContent.MUSIC.target)
        assertNull(HomeSlotContent.PHONE.target)
        assertEquals(ProjectionTarget.CARPLAY, HomeSlotContent.CARPLAY.target)
        assertEquals(ProjectionTarget.ANDROID_AUTO, HomeSlotContent.ANDROID_AUTO.target)
        assertEquals(ProjectionTarget.DIPLAY, HomeSlotContent.DIPLAY.target)
        assertFalse(HomeSlotContent.MUSIC.isPhone)
        assertTrue(HomeSlotContent.DIPLAY.isPhone)
    }

    @Test fun musicPhoneSegment() {
        assertEquals(0, HomeSlotContent.segmentIndex(HomeSlotContent.MUSIC))
        assertEquals(1, HomeSlotContent.segmentIndex(HomeSlotContent.CARPLAY))
        assertEquals(HomeSlotContent.PHONE, HomeSlotContent.fromSegment(1, HomeSlotContent.MUSIC))
        // Zaten tek kısayol modundaysa "Telefon"a dokunmak onu bozmaz
        assertEquals(HomeSlotContent.ANDROID_AUTO, HomeSlotContent.fromSegment(1, HomeSlotContent.ANDROID_AUTO))
        assertEquals(HomeSlotContent.MUSIC, HomeSlotContent.fromSegment(0, HomeSlotContent.DIPLAY))
    }
}
