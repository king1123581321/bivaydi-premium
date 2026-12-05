package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraRotationTest {
    @Test fun normalizesToQuarterTurns() {
        assertEquals(0, CameraRotationStore.normalize(360))
        assertEquals(270, CameraRotationStore.normalize(-90))
        assertEquals(90, CameraRotationStore.normalize(450))
        assertEquals(180, CameraRotationStore.normalize(180))
    }
}
