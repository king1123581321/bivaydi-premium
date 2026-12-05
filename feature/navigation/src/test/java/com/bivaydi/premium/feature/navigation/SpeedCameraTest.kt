package com.bivaydi.premium.feature.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedCameraTest {
    // Kuzeye giden araç; kamera ~445 m kuzeyde, diğeri ~445 m güneyde (arkada).
    private val north = SpeedCamera(1, 41.004, 29.0, 50)
    private val south = SpeedCamera(2, 40.996, 29.0, null)

    @Test fun onlyCameraAheadCounts() {
        val a = SpeedCameraWatch.ahead(listOf(north, south), 41.0, 29.0, headingDeg = 0f, speedKmh = 60f)
        assertNotNull(a)
        assertEquals(1L, a!!.camera.id)
        assertEquals(445.0, a.distanceM.toDouble(), 5.0)
    }

    @Test fun behindOrSlowIsIgnored() {
        assertNull(SpeedCameraWatch.ahead(listOf(south), 41.0, 29.0, 0f, 60f))
        assertNull(SpeedCameraWatch.ahead(listOf(north), 41.0, 29.0, 0f, 5f))
    }

    @Test fun farIsIgnored() {
        assertNull(SpeedCameraWatch.ahead(listOf(SpeedCamera(3, 41.02, 29.0, null)), 41.0, 29.0, 0f, 60f))
    }

    @Test fun parsesOverpass() {
        val cams = SpeedCameraClient.parse(
            """{"elements":[{"type":"node","id":7,"lat":41.1,"lon":29.1,"tags":{"highway":"speed_camera","maxspeed":"82"}},{"type":"node","id":8}]}""",
        )
        assertEquals(1, cams.size)
        assertEquals(82, cams[0].maxSpeedKmh)
    }

    @Test fun announcesOnce() {
        val ann = VoiceAnnouncer(turkish = true)
        val a = CameraAhead(north, 430)
        assertEquals("450 metre sonra hız kamerası, sınır 50", ann.cameraWarning(a))
        assertNull(ann.cameraWarning(a))
    }
}
