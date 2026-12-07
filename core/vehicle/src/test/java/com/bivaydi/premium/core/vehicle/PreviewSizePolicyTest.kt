package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.camera.PreviewResolutionMode
import com.bivaydi.premium.core.vehicle.camera.PreviewSizePolicy
import com.bivaydi.premium.core.vehicle.camera.PxSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewSizePolicyTest {
    private val fhd = PxSize(1920, 1080)
    private val hd = PxSize(1280, 720)
    private val qhd = PxSize(960, 540)
    private val vga = PxSize(640, 480)
    private val big = PxSize(2560, 1440)
    private val dilink = listOf(big, fhd, PxSize(1440, 1080), hd, qhd, vga)

    @Test
    fun autoPrefers720EvenWhen1080Listed() {
        assertEquals(hd, PreviewSizePolicy.choose(dilink, null, PreviewResolutionMode.AUTO))
    }

    @Test
    fun autoUses1080OnlyWhenVerifiedAndListed() {
        assertEquals(fhd, PreviewSizePolicy.choose(dilink, null, PreviewResolutionMode.AUTO, verified = setOf(fhd)))
        // Doğrulanmış ama listede yok → 720p
        assertEquals(hd, PreviewSizePolicy.choose(listOf(hd, vga), null, PreviewResolutionMode.AUTO, verified = setOf(fhd)))
    }

    @Test
    fun explicit1080TriesListedEvenIfUnverifiedButNotIfBad() {
        assertEquals(fhd, PreviewSizePolicy.choose(dilink, null, PreviewResolutionMode.P1080))
        assertEquals(hd, PreviewSizePolicy.choose(dilink, null, PreviewResolutionMode.P1080, bad = setOf(fhd)))
        assertEquals(hd, PreviewSizePolicy.choose(listOf(hd, vga), null, PreviewResolutionMode.P1080))
    }

    @Test
    fun badSizesAreSkippedAndVerifiedIsIgnoredWhenBad() {
        assertEquals(qhd, PreviewSizePolicy.choose(dilink, null, PreviewResolutionMode.AUTO, bad = setOf(hd)))
        assertEquals(hd, PreviewSizePolicy.choose(dilink, null, PreviewResolutionMode.AUTO, verified = setOf(fhd), bad = setOf(fhd)))
    }

    @Test
    fun allBadFallsBackToIgnoringMarks() {
        assertEquals(hd, PreviewSizePolicy.choose(listOf(hd, vga), null, PreviewResolutionMode.AUTO, bad = setOf(hd, vga)))
    }

    @Test
    fun onlyTextureSizesAreUsedAndRecorderIntersectionPreferred() {
        // 1280x720 SurfaceTexture listesinde yok → asla seçilmez (kayıt listesinde olsa bile).
        val tex = listOf(fhd, qhd, vga)
        assertEquals(qhd, PreviewSizePolicy.choose(tex, listOf(fhd, hd, qhd), PreviewResolutionMode.P720))
        // Kesişim: 960x540 kayıtta yok → 640x480
        assertEquals(vga, PreviewSizePolicy.choose(listOf(fhd, qhd, vga), listOf(fhd, vga), PreviewResolutionMode.AUTO))
        // Kesişim boşsa yalnız SurfaceTexture listesi
        assertEquals(qhd, PreviewSizePolicy.choose(listOf(qhd, vga), listOf(fhd), PreviewResolutionMode.AUTO))
    }

    @Test
    fun noHdFallsBackToLargest16x9UpTo1280ThenSmallest() {
        assertEquals(qhd, PreviewSizePolicy.choose(listOf(fhd, qhd, vga, PxSize(1024, 768)), null, PreviewResolutionMode.AUTO))
        assertEquals(PxSize(1024, 768), PreviewSizePolicy.choose(listOf(fhd, vga, PxSize(1024, 768)), null, PreviewResolutionMode.AUTO))
        assertEquals(fhd, PreviewSizePolicy.choose(listOf(big, fhd), null, PreviewResolutionMode.AUTO))
        assertNull(PreviewSizePolicy.choose(emptyList(), null, PreviewResolutionMode.AUTO))
        assertNull(PreviewSizePolicy.choose(listOf(big), null, PreviewResolutionMode.AUTO)) // > 1920 geniş
    }

    @Test
    fun nextLowerStepsDownThroughListedSizes() {
        assertEquals(hd, PreviewSizePolicy.nextLower(fhd, dilink, null))
        assertEquals(qhd, PreviewSizePolicy.nextLower(hd, dilink, null))
        assertEquals(vga, PreviewSizePolicy.nextLower(qhd, dilink, null))
        assertNull(PreviewSizePolicy.nextLower(vga, dilink, null))
        assertEquals(qhd, PreviewSizePolicy.nextLower(fhd, dilink, null, bad = setOf(hd)))
    }

    @Test
    fun parseAndFormatRoundTrip() {
        assertEquals(fhd, PxSize.parse(fhd.toString()))
        assertNull(PxSize.parse("abc"))
        assertNull(PxSize.parse("0x10"))
    }
}
