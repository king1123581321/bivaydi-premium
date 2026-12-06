package com.bivaydi.premium.feature.media.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamHealthTest {
    private val h = 60L * 60 * 1000
    private val t0 = 1_000_000_000_000L

    private fun ch(id: String, vararg urls: String, cat: IptvCategory = IptvCategory.YEREL) =
        IptvChannel(id, id, urls.map { IptvStream(it) }, category = cat)

    private fun book(vararg r: Pair<String, HealthRecord>, full: Long = 0L) = StreamHealthBook(mapOf(*r), full)

    // ---- kısma (throttle) ----

    @Test fun firstRunIsFullAndTakesEverything() {
        val p = ProbePlanner.plan(listOf("a", "b", "a"), StreamHealthBook(), t0)
        assertTrue(p.full)
        assertEquals(listOf("a", "b"), p.urls)
    }

    @Test fun withinTwelveHoursOnlyNewUrlsAreProbed() {
        val b = book(
            "ok" to HealthRecord(ProbeStatus.OK, t0 - 5 * h),
            "unk" to HealthRecord(ProbeStatus.UNKNOWN, t0 - 5 * h),
            "dead" to HealthRecord(ProbeStatus.DEAD, t0 - 5 * h),
            full = t0 - 5 * h,
        )
        val p = ProbePlanner.plan(listOf("ok", "unk", "dead", "new"), b, t0)
        assertFalse(p.full)
        assertEquals(listOf("new"), p.urls)
    }

    @Test fun afterTwelveHoursFullProbeSkipsYoungDeadAndFreshPlaybackResults() {
        val b = book(
            "ok" to HealthRecord(ProbeStatus.OK, t0 - 13 * h),
            "fresh" to HealthRecord(ProbeStatus.OK, t0 - 20 * 60 * 1000, HealthSource.PLAYBACK),
            "deadYoung" to HealthRecord(ProbeStatus.DEAD, t0 - 13 * h),
            "deadOld" to HealthRecord(ProbeStatus.DEAD, t0 - 25 * h),
            full = t0 - 12 * h,
        )
        val p = ProbePlanner.plan(listOf("ok", "fresh", "deadYoung", "deadOld"), b, t0)
        assertTrue(p.full)
        assertEquals(listOf("ok", "deadOld"), p.urls)
    }

    @Test fun deadIsRecheckedAfter24hEvenWithoutFullProbe() {
        val b = book("dead" to HealthRecord(ProbeStatus.DEAD, t0 - 24 * h), full = t0 - 1 * h)
        val p = ProbePlanner.plan(listOf("dead"), b, t0)
        assertFalse(p.full)
        assertEquals(listOf("dead"), p.urls)
    }

    @Test fun clockMovedBackwardsTriggersProbe() {
        val b = book("x" to HealthRecord(ProbeStatus.DEAD, t0 + 5 * h), full = t0 + 5 * h)
        val p = ProbePlanner.plan(listOf("x"), b, t0)
        assertTrue(p.full)
        assertEquals(listOf("x"), p.urls)
    }

    // ---- kayıt kuralları ----

    @Test fun probeCannotOverrideRecentPlaybackOk() {
        val b = StreamHealthBook().record("u", ProbeStatus.OK, t0, HealthSource.PLAYBACK)
        assertSame(b, b.record("u", ProbeStatus.DEAD, t0 + 1 * h, HealthSource.PROBE))
        assertEquals(ProbeStatus.DEAD, b.record("u", ProbeStatus.DEAD, t0 + 7 * h, HealthSource.PROBE).statusOf("u"))
        // Oynatma kendi sonucunu her zaman yazar
        assertEquals(ProbeStatus.DEAD, b.record("u", ProbeStatus.DEAD, t0 + 1 * h, HealthSource.PLAYBACK).statusOf("u"))
    }

    @Test fun unknownDoesNotEraseKnownResult() {
        val b = StreamHealthBook().record("u", ProbeStatus.DEAD, t0)
        assertSame(b, b.record("u", ProbeStatus.UNKNOWN, t0 + h))
        val fresh = StreamHealthBook().record("v", ProbeStatus.UNKNOWN, t0)
        assertEquals(HealthRecord(ProbeStatus.UNKNOWN, t0), fresh.records["v"])
    }

    @Test fun retainOnlyDropsRemovedUrls() {
        val b = StreamHealthBook().record("a", ProbeStatus.OK, t0).record("b", ProbeStatus.DEAD, t0)
        assertEquals(setOf("a"), b.retainOnly(setOf("a", "c")).records.keys)
    }

    // ---- kanal durumu / sıralama / görünürlük ----

    @Test fun channelStatusFromStreams() {
        val b = StreamHealthBook().record("a", ProbeStatus.DEAD, t0).record("b", ProbeStatus.OK, t0).record("c", ProbeStatus.DEAD, t0)
        assertEquals(ProbeStatus.OK, b.channelStatus(ch("x", "a", "b")))
        assertEquals(ProbeStatus.DEAD, b.channelStatus(ch("y", "a", "c")))
        assertEquals(ProbeStatus.UNKNOWN, b.channelStatus(ch("z", "a", "new")))
        assertEquals(ProbeStatus.UNKNOWN, b.channelStatus(ch("e")))
    }

    @Test fun streamsOrderedByProbeSuccessKeepingMergeOrderOnTies() {
        val b = StreamHealthBook().record("a", ProbeStatus.DEAD, t0).record("c", ProbeStatus.OK, t0)
        val c = b.orderStreams(ch("x", "a", "b", "c", "d"))
        assertEquals(listOf("c", "b", "d", "a"), c.streams.map { it.url })
    }

    @Test fun deadChannelsHiddenByDefaultAndShownWithToggle() {
        val b = StreamHealthBook().record("a", ProbeStatus.DEAD, t0)
        val list = listOf(ch("dead", "a"), ch("alive", "b"), ch("played-dead", "c"))
        val pbDead = DeadChannels().mark("played-dead", t0)
        val dead = ChannelHealth.combinedDead(list, b, pbDead)
        assertTrue(dead.isDead("dead", t0 + 100 * h)) // denetim ölüsü yeniden denetlenene dek
        assertTrue(dead.isDead("played-dead", t0 + 1))
        assertFalse(dead.isDead("alive", t0))
        assertEquals(listOf("alive"), ChannelHealth.visible(list, dead, t0 + 1, showDead = false).map { it.id })
        assertEquals(3, ChannelHealth.visible(list, dead, t0 + 1, showDead = true).size)
        // Oynatma ölüsü 24 sa sonra listeye döner
        assertEquals(listOf("alive", "played-dead"), ChannelHealth.visible(list, dead, t0 + 25 * h, showDead = false).map { it.id })
    }

    @Test fun applyPutsWorkingChannelsFirstWithinCategoryButKeepsPreferredOrder() {
        val b = StreamHealthBook()
            .record("u-trt1", ProbeStatus.UNKNOWN, t0)
            .record("u-y1", ProbeStatus.DEAD, t0)
            .record("u-y3", ProbeStatus.OK, t0)
        val base = listOf(
            ch("trt 1", "u-trt1", cat = IptvCategory.ULUSAL),
            ch("y1", "u-y1"), ch("y2", "u-y2"), ch("y3", "u-y3"),
        )
        assertEquals(listOf("trt 1", "y3", "y2", "y1"), ChannelHealth.apply(base, b).map { it.id })
    }

    // ---- ağ sorunu koruması ----

    @Test fun guardDetectsNetworkFailureOnlyWithEnoughPreviouslyAliveSamples() {
        val allDead = List(25) { ProbeStatus.OK to ProbeStatus.DEAD }
        assertTrue(ProbeRunGuard.looksLikeNetworkFailure(allDead))
        assertFalse(ProbeRunGuard.looksLikeNetworkFailure(allDead.take(10)))
        // Zaten ölü olanların tekrar ölü çıkması bir şey söylemez
        assertFalse(ProbeRunGuard.looksLikeNetworkFailure(List(40) { ProbeStatus.DEAD to ProbeStatus.DEAD } + allDead.take(5)))
        val mixed = List(15) { ProbeStatus.UNKNOWN to ProbeStatus.DEAD } + List(10) { ProbeStatus.UNKNOWN to ProbeStatus.OK }
        assertFalse(ProbeRunGuard.looksLikeNetworkFailure(mixed))
    }

    // ---- kalıcı biçim ----

    @Test fun codecRoundTrip() {
        val b = StreamHealthBook()
            .record("https://a/m.m3u8?x=1&y=2", ProbeStatus.OK, t0, HealthSource.PLAYBACK)
            .record("http://b/c d.m3u8", ProbeStatus.DEAD, t0 + 1)
            .record("u", ProbeStatus.UNKNOWN, t0 + 2)
            .withFullProbe(t0 + 3)
        assertEquals(b, StreamHealthCodec.decode(StreamHealthCodec.encode(b)))
    }

    @Test fun codecToleratesGarbage() {
        assertEquals(StreamHealthBook(), StreamHealthCodec.decode(null))
        assertEquals(StreamHealthBook(), StreamHealthCodec.decode("{\"v\":1}"))
        val b = StreamHealthCodec.decode("bivaydi-health 1\nfull\tabc\nBAD\t1\tP\tu\nOK\tx\tP\tu\nOK\t5\tP\tgood\n")
        assertEquals(mapOf("good" to HealthRecord(ProbeStatus.OK, 5)), b.records)
        assertEquals(0L, b.lastFullProbeMs)
    }
}
