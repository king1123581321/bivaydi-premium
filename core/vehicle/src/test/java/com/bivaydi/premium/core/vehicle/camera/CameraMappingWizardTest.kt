package com.bivaydi.premium.core.vehicle.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraMappingWizardTest {

    @Test fun walksCamerasAndAssignsSides() {
        var w = CameraMappingWizard.start(listOf("0", "1", "2"), "", "")
        assertEquals("0", w.current)
        assertEquals("1 / 3", w.progress)
        w = w.assign(CameraRole.NONE)
        w = w.assign(CameraRole.LEFT)
        w = w.assign(CameraRole.RIGHT)
        assertTrue(w.done)
        assertNull(w.current)
        assertEquals("1", w.leftId)
        assertEquals("2", w.rightId)
        assertEquals("3 / 3", w.progress)
    }

    @Test fun roleIsUniqueNewAssignmentWins() {
        var w = CameraMappingWizard.start(listOf("a", "b"), "", "")
        w = w.assign(CameraRole.LEFT).assign(CameraRole.LEFT)
        assertEquals("b", w.leftId)
        assertEquals(CameraRole.NONE, w.roleOf("a"))
    }

    @Test fun sameCameraCannotBeBothSides() {
        var w = CameraMappingWizard.start(listOf("a"), "a", "")
        w = w.assign(CameraRole.RIGHT)
        assertEquals("", w.leftId)
        assertEquals("a", w.rightId)
    }

    @Test fun keepsSavedMappingWhenSkippingAndDropsMissingIds() {
        val w = CameraMappingWizard.start(listOf("a", "b"), "b", "gone")
        assertEquals("b", w.leftId)
        assertEquals("", w.rightId)
        assertEquals(CameraRole.LEFT, w.roleOf("b"))
        // "Bu değil" mevcut atamayı kaldırır.
        val cleared = w.assign(CameraRole.NONE).assign(CameraRole.NONE)
        assertEquals("", cleared.leftId)
        assertFalse(CameraMappingWizard.start(listOf("a"), "a", "a").rightId == "a")
    }

    @Test fun backAndEmptyList() {
        val w = CameraMappingWizard.start(listOf("a", "b"), "", "").assign(CameraRole.LEFT).back()
        assertEquals("a", w.current)
        assertEquals("a", w.leftId)
        assertEquals(0, w.back().index)
        val empty = CameraMappingWizard.start(emptyList(), "x", "y")
        assertTrue(empty.done)
        assertEquals("0 / 0", empty.progress)
        assertEquals(empty, empty.assign(CameraRole.LEFT))
    }
}
