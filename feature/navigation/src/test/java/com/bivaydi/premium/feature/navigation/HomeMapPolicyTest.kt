package com.bivaydi.premium.feature.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMapPolicyTest {
    private fun d(source: HomeMapSource, available: Boolean = true, holds: Boolean = true, streaming: Boolean = false, elsewhere: Boolean = false) =
        HomeMapPolicy.decide(source, available, holds, streaming, elsewhere)

    @Test
    fun parseDefaultsToAuto() {
        assertEquals(HomeMapSource.AUTO, HomeMapSource.parse(null))
        assertEquals(HomeMapSource.AUTO, HomeMapSource.parse("bozuk"))
        assertEquals(HomeMapSource.DIPLAY, HomeMapSource.parse("diplay"))
        assertEquals(HomeMapSource.BIVAYDI, HomeMapSource.parse("bivaydi"))
        HomeMapSource.entries.forEach { assertEquals(it, HomeMapSource.parse(it.id)) }
    }

    @Test
    fun bivaydiAlwaysOwnMapWithoutEmbed() {
        val r = d(HomeMapSource.BIVAYDI, streaming = true)
        assertEquals(HomeMapShown.OWN_MAP, r.shown)
        assertFalse(r.attachEmbed)
        assertFalse(HomeMapPolicy.wantsSurface(HomeMapSource.BIVAYDI, true))
    }

    @Test
    fun autoShowsDiPlayOnlyWhileStreaming() {
        assertEquals(HomeMapDecision(HomeMapShown.OWN_MAP, attachEmbed = true), d(HomeMapSource.AUTO, streaming = false))
        assertEquals(HomeMapDecision(HomeMapShown.DIPLAY, attachEmbed = true), d(HomeMapSource.AUTO, streaming = true))
        // DiPlay yok → kendi haritamız, çözücü bağlanmaz.
        assertEquals(HomeMapDecision(HomeMapShown.OWN_MAP, attachEmbed = false), d(HomeMapSource.AUTO, available = false))
    }

    @Test
    fun diplayFallsBackToOpenCard() {
        assertEquals(HomeMapDecision(HomeMapShown.CARD, true, DiPlayCardReason.NOT_STREAMING), d(HomeMapSource.DIPLAY))
        assertEquals(HomeMapDecision(HomeMapShown.CARD, false, DiPlayCardReason.NOT_AVAILABLE), d(HomeMapSource.DIPLAY, available = false))
        assertEquals(HomeMapShown.DIPLAY, d(HomeMapSource.DIPLAY, streaming = true).shown)
    }

    @Test
    fun singleSurfaceRuleSecondPlaceShowsCard() {
        // DiPlay modunda payı olmayan alan her zaman kart (çözücü açmaz).
        val second = d(HomeMapSource.DIPLAY, holds = false, elsewhere = true)
        assertEquals(HomeMapShown.CARD, second.shown)
        assertEquals(DiPlayCardReason.IN_USE_ELSEWHERE, second.reason)
        assertFalse(second.attachEmbed)
        // Otomatik'te: DiPlay başka alanda akıyorsa kart, akmıyorsa kendi haritamız.
        assertEquals(HomeMapShown.CARD, d(HomeMapSource.AUTO, holds = false, elsewhere = true).shown)
        assertEquals(HomeMapDecision(HomeMapShown.OWN_MAP, false), d(HomeMapSource.AUTO, holds = false, elsewhere = false))
        assertTrue(HomeMapPolicy.wantsSurface(HomeMapSource.AUTO, true))
        assertFalse(HomeMapPolicy.wantsSurface(HomeMapSource.DIPLAY, false))
    }

    @Test
    fun diplayAreaWithoutSurfaceAndNoStreamSaysNotStreaming() {
        assertEquals(DiPlayCardReason.NOT_STREAMING, d(HomeMapSource.DIPLAY, holds = false, elsewhere = false).reason)
    }

    @Test
    fun leaseGivesOneLiveSurfaceExplicitDiPlayFirst() {
        val lease = SurfaceLease()
        val auto = Any(); val explicit = Any(); val auto2 = Any()
        assertTrue(lease.holds(auto)) // boş sıra: ilk çizimde canlı
        lease.request(auto, SurfaceLease.priorityOf(HomeMapSource.AUTO))
        lease.request(auto2, SurfaceLease.priorityOf(HomeMapSource.AUTO))
        assertTrue(lease.holds(auto))
        assertFalse(lease.holds(auto2))
        // "DiPlay" seçili alan gelince pay ona geçer.
        lease.request(explicit, SurfaceLease.priorityOf(HomeMapSource.DIPLAY))
        assertTrue(lease.holds(explicit))
        assertFalse(lease.holds(auto))
        lease.release(explicit)
        assertTrue(lease.holds(auto))
        lease.release(auto)
        assertTrue(lease.holds(auto2))
    }
}
