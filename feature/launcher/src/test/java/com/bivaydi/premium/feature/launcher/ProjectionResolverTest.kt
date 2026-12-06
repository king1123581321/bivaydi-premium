package com.bivaydi.premium.feature.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectionResolverTest {
    private val diplayMain = LaunchableApp("com.shihab.diplay", "com.shihab.diplay.MainActivity", "DiPlay")
    private val diplayCarPlay = LaunchableApp("com.shihab.diplay", "com.shihab.diplay.CarPlayActivity", "DiPlay CarPlay")
    private val diplayAa = LaunchableApp("com.shihab.diplay", "com.shihab.diplay.AaActivity", "DiPlay Android Auto")
    private val zlink = LaunchableApp("com.zjinnova.zlink", "com.zjinnova.zlink.Main", "ZLink")
    private val carlinkit = LaunchableApp("com.carlinkit.autokit", "com.carlinkit.autokit.Main", "AutoKit")
    private val generic = LaunchableApp("com.example.aa", "com.example.aa.Main", "Android Auto Receiver")
    private val gearhead = LaunchableApp("com.google.android.projection.gearhead", "x.Main", "Android Auto")
    private val maps = LaunchableApp("com.google.android.apps.maps", "x.Maps", "Haritalar")

    @Test fun carPlayPrefersDedicatedDiPlayActivity() {
        assertEquals(diplayCarPlay, ProjectionResolver.resolve(ProjectionTarget.CARPLAY, listOf(diplayMain, diplayCarPlay)))
        assertEquals(diplayMain, ProjectionResolver.resolve(ProjectionTarget.CARPLAY, listOf(diplayMain, maps)))
        assertNull(ProjectionResolver.resolve(ProjectionTarget.CARPLAY, listOf(maps)))
    }

    @Test fun diPlayOpensMainActivity() {
        assertEquals(diplayMain, ProjectionResolver.resolve(ProjectionTarget.DIPLAY, listOf(diplayCarPlay, diplayMain)))
        assertEquals(diplayCarPlay, ProjectionResolver.resolve(ProjectionTarget.DIPLAY, listOf(diplayCarPlay)))
    }

    @Test fun diPlayFoundByLabelWhenPackageDiffers() {
        val other = LaunchableApp("com.vendor.mirror", "com.vendor.mirror.Main", "DiPlay")
        assertEquals(other, ProjectionResolver.resolve(ProjectionTarget.DIPLAY, listOf(other)))
    }

    @Test fun androidAutoOrder() {
        // 1) DiPlay'in Android Auto etkinliği
        assertEquals(diplayAa, ProjectionResolver.resolve(ProjectionTarget.ANDROID_AUTO, listOf(generic, zlink, diplayMain, diplayAa)))
        // 2) bilinen paket
        assertEquals(zlink, ProjectionResolver.resolve(ProjectionTarget.ANDROID_AUTO, listOf(generic, carlinkit, zlink, diplayMain)))
        // 3) önek
        assertEquals(carlinkit, ProjectionResolver.resolve(ProjectionTarget.ANDROID_AUTO, listOf(generic, carlinkit)))
        // 4) etiket
        assertEquals(generic, ProjectionResolver.resolve(ProjectionTarget.ANDROID_AUTO, listOf(maps, generic)))
    }

    @Test fun phoneSideAndroidAutoIsNotAReceiver() {
        assertNull(ProjectionResolver.resolve(ProjectionTarget.ANDROID_AUTO, listOf(gearhead, maps, diplayMain)))
    }

    @Test fun statusLines() {
        val none = ProjectionStatus.from(listOf(maps), iPhoneOnUsb = false, streaming = false)
        assertFalse(none.line(ProjectionTarget.CARPLAY).available)
        assertEquals("Android Auto alıcısı yüklü değil", none.line(ProjectionTarget.ANDROID_AUTO).text)
        assertFalse(none.line(ProjectionTarget.DIPLAY).available)

        val ready = ProjectionStatus.from(listOf(diplayMain, zlink), iPhoneOnUsb = false, streaming = false)
        assertEquals(ProjectionStatus.Kind.Ready, ready.line(ProjectionTarget.CARPLAY).kind)
        assertEquals("Hazır · ZLink", ready.line(ProjectionTarget.ANDROID_AUTO).text)

        val usb = ProjectionStatus.from(listOf(diplayMain), iPhoneOnUsb = true, streaming = false)
        assertEquals(ProjectionStatus.Kind.Connected, usb.line(ProjectionTarget.CARPLAY).kind)

        val live = ProjectionStatus.from(listOf(diplayMain), iPhoneOnUsb = true, streaming = true)
        assertEquals("Bağlı · harita akıyor", live.line(ProjectionTarget.CARPLAY).text)
        assertTrue(live.line(ProjectionTarget.DIPLAY).available)
    }
}
