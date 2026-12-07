package com.bivaydi.premium.feature.launcher

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ClusterCastTest {

    @Before fun setUp() = ClusterCastState.resetForTest()
    @After fun tearDown() = ClusterCastState.resetForTest()

    // ---- saf politika ----
    @Test fun notVisibleBlocksNothing() {
        assertNull(ClusterCastPolicy.occupied(null))
        assertFalse(ClusterCastPolicy.blocks(null, 2))
        assertFalse(ClusterCastPolicy.blocks(null, 0))
    }

    @Test fun onDefaultDisplayBlocksNothing() {
        assertNull(ClusterCastPolicy.occupied(0))
        assertFalse(ClusterCastPolicy.blocks(0, 0))
        assertFalse(ClusterCastPolicy.blocks(0, 3))
    }

    @Test fun onClusterBlocksOnlyThatDisplay() {
        assertEquals(3, ClusterCastPolicy.occupied(3))
        assertTrue(ClusterCastPolicy.blocks(3, 3))
        assertFalse(ClusterCastPolicy.blocks(3, 4))
        assertFalse(ClusterCastPolicy.blocks(3, 0))
    }

    @Test fun invalidDisplayIdIgnored() {
        assertNull(ClusterCastPolicy.occupied(-1))
        assertFalse(ClusterCastPolicy.blocks(-1, -1))
    }

    // ---- durum + bildirim ----
    @Test fun visibleOnClusterNotifiesAndBlocks() {
        val events = mutableListOf<Int?>()
        ClusterCastState.onOccupiedChanged = { events += it }
        val a = Any()
        ClusterCastState.visible(a, 5)
        assertEquals(5, ClusterCastState.occupiedDisplayId)
        assertTrue(ClusterCastState.blocks(5))
        assertFalse(ClusterCastState.blocks(6))
        // Aynı ekran tekrar bildirilince yeni olay yok.
        ClusterCastState.visible(a, 5)
        assertEquals(listOf<Int?>(5), events)
        ClusterCastState.hidden(a)
        assertNull(ClusterCastState.occupiedDisplayId)
        assertNull(ClusterCastState.displayId.value)
        assertFalse(ClusterCastState.blocks(5))
        assertEquals(listOf<Int?>(5, null), events)
    }

    @Test fun movingBackToCenterReleasesDisplay() {
        val events = mutableListOf<Int?>()
        ClusterCastState.onOccupiedChanged = { events += it }
        val a = Any()
        ClusterCastState.visible(a, 5)
        ClusterCastState.visible(a, 0)
        assertEquals(0, ClusterCastState.displayId.value)
        assertNull(ClusterCastState.occupiedDisplayId)
        assertFalse(ClusterCastState.blocks(5))
        assertEquals(listOf<Int?>(5, null), events)
    }

    @Test fun visibleOnCenterDoesNotNotify() {
        val events = mutableListOf<Int?>()
        ClusterCastState.onOccupiedChanged = { events += it }
        val a = Any()
        ClusterCastState.visible(a, 0)
        ClusterCastState.hidden(a)
        assertTrue(events.isEmpty())
    }

    @Test fun staleOwnerCannotClearNewOwner() {
        val old = Any()
        val new = Any()
        ClusterCastState.visible(old, 4)
        ClusterCastState.visible(new, 4)
        ClusterCastState.hidden(old)
        assertTrue(ClusterCastState.blocks(4))
        ClusterCastState.hidden(new)
        assertFalse(ClusterCastState.blocks(4))
    }

    // ---- uzun basış döngüsü ----
    @Test fun cycleGoesMapThenDesignsThenMap() {
        assertEquals(true to 0, ClusterCastCycle.next(showDesign = false, designIdx = 3, count = 3))
        assertEquals(true to 1, ClusterCastCycle.next(true, 0, 3))
        assertEquals(true to 2, ClusterCastCycle.next(true, 1, 3))
        assertEquals(false to 2, ClusterCastCycle.next(true, 2, 3))
        // Geçersiz kayıtlı sıra sınırlanır.
        assertEquals(false to 2, ClusterCastCycle.next(true, 99, 3))
    }

    // ---- OverDrive bulma ----
    @Test fun picksOverDriveByPackageOrLabel() {
        val apps = listOf(
            OverDriveLauncher.Candidate("com.bivaydi.premium", "bivaydi premium"),
            OverDriveLauncher.Candidate("com.example.notes", "Notes"),
            OverDriveLauncher.Candidate("com.example.od", "Over Drive"),
            OverDriveLauncher.Candidate("com.yash.overdrive", "OverDrive"),
        )
        assertEquals("com.yash.overdrive", OverDriveLauncher.pick(apps, "com.bivaydi.premium")?.packageName)
        assertEquals("com.example.od", OverDriveLauncher.pick(apps.take(3), "com.bivaydi.premium")?.packageName)
        assertNull(OverDriveLauncher.pick(apps.take(2), "com.bivaydi.premium"))
    }
}
