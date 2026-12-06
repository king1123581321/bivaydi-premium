package com.bivaydi.premium.feature.media.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvSelectionTest {
    private val now = 1_700_000_000_000L

    private fun ch(id: String, cat: IptvCategory = IptvCategory.DIGER, urls: Int = 1) =
        IptvChannel(id = id, name = id, streams = (1..urls).map { IptvStream("https://$id/$it.m3u8") }, category = cat)

    private val list = listOf(
        ch("kanal 33", IptvCategory.YEREL),
        ch("atv", IptvCategory.ULUSAL),
        ch("trt 1", IptvCategory.ULUSAL),
        ch("trt haber", IptvCategory.HABER),
    )

    // ---- ölü kanal kaydı ----

    @Test fun deadExpiresAfter24h() {
        val d = DeadChannels().mark("atv", now)
        assertTrue(d.isDead("atv", now + 1))
        assertTrue(d.isDead("atv", now + DeadChannels.TTL_MS - 1))
        assertFalse(d.isDead("atv", now + DeadChannels.TTL_MS))
        assertFalse(d.isDead("trt 1", now))
        assertTrue(d.pruned(now + DeadChannels.TTL_MS + 1).until.isEmpty())
        assertFalse(d.clear("atv").isDead("atv", now + 1))
    }

    // ---- ilk kanal ----

    @Test fun initialPrefersLastWatched() {
        assertEquals("trt haber", ChannelPicker.initial(list, "trt haber", DeadChannels(), now)?.id)
    }

    @Test fun initialFallsBackToTrt1WhenNoLast() {
        assertEquals("trt 1", ChannelPicker.initial(list, null, DeadChannels(), now)?.id)
    }

    @Test fun initialSkipsDeadLastAndUsesPreferredOrder() {
        val dead = DeadChannels().mark("trt haber", now).mark("trt 1", now)
        assertEquals("atv", ChannelPicker.initial(list, "trt haber", dead, now)?.id)
    }

    @Test fun initialUnknownLastIgnored() {
        assertEquals("trt 1", ChannelPicker.initial(list, "kaldirilmis kanal", DeadChannels(), now)?.id)
    }

    @Test fun initialFirstUlusalWhenNoPreferred() {
        val l = listOf(ch("x", IptvCategory.YEREL), ch("y", IptvCategory.ULUSAL))
        assertEquals("y", ChannelPicker.initial(l, null, DeadChannels(), now)?.id)
    }

    @Test fun initialAllDeadStillReturnsSomething() {
        val dead = list.fold(DeadChannels()) { d, c -> d.mark(c.id, now) }
        assertEquals("kanal 33", ChannelPicker.initial(list, null, dead, now)?.id)
        assertNull(ChannelPicker.initial(emptyList(), null, DeadChannels(), now))
    }

    // ---- önceki / sonraki ----

    @Test fun neighborWrapsAndSkipsDead() {
        val dead = DeadChannels().mark("trt haber", now)
        assertEquals("kanal 33", ChannelPicker.neighbor(list, "trt 1", +1, dead, now)?.id)
        assertEquals("trt 1", ChannelPicker.neighbor(list, "kanal 33", -1, dead, now)?.id)
        assertEquals("atv", ChannelPicker.neighbor(list, "kanal 33", +1, dead, now)?.id)
    }

    @Test fun neighborWithUnknownCurrentStartsAtEdge() {
        assertEquals("kanal 33", ChannelPicker.neighbor(list, null, +1, DeadChannels(), now)?.id)
        assertEquals("trt haber", ChannelPicker.neighbor(list, null, -1, DeadChannels(), now)?.id)
    }

    @Test fun neighborRespectsSkipSetAndReturnsNullWhenExhausted() {
        val skip = setOf("kanal 33", "atv", "trt haber")
        assertNull(ChannelPicker.neighbor(list, "trt 1", +1, DeadChannels(), now, skip))
        val allDead = list.fold(DeadChannels()) { d, c -> d.mark(c.id, now) }
        assertNull(ChannelPicker.neighbor(list, "trt 1", +1, allDead, now))
        assertEquals("trt haber", ChannelPicker.neighbor(list, "trt 1", +1, allDead, now, includeDead = true)?.id)
    }

    // ---- yeniden bağlanma kuralı ----

    private val policy = FailoverPolicy()

    @Test fun behindLiveWindowReloads() {
        assertEquals(FailoverAction.Reload, policy.decide(StreamErrorKind.BEHIND_LIVE_WINDOW, 3, 0, 1, online = false))
    }

    @Test fun networkErrorsBackOff2_4_8ThenNextUrl() {
        assertEquals(FailoverAction.Retry(2_000), policy.decide(StreamErrorKind.NETWORK, 0, 0, 2, true))
        assertEquals(FailoverAction.Retry(4_000), policy.decide(StreamErrorKind.NETWORK, 1, 0, 2, true))
        assertEquals(FailoverAction.Retry(8_000), policy.decide(StreamErrorKind.NETWORK, 2, 0, 2, true))
        assertEquals(FailoverAction.NextUrl(1), policy.decide(StreamErrorKind.NETWORK, 3, 0, 2, true))
        assertEquals(FailoverAction.NextChannel, policy.decide(StreamErrorKind.NETWORK, 3, 1, 2, true))
    }

    @Test fun fatalAndProbeTimeoutSkipRetries() {
        assertEquals(FailoverAction.NextUrl(1), policy.decide(StreamErrorKind.FATAL, 0, 0, 3, true))
        assertEquals(FailoverAction.NextUrl(2), policy.decide(StreamErrorKind.PROBE_TIMEOUT, 0, 1, 3, true))
        assertEquals(FailoverAction.NextChannel, policy.decide(StreamErrorKind.PROBE_TIMEOUT, 0, 2, 3, true))
    }

    @Test fun offlineNeverMarksDead() {
        assertEquals(FailoverAction.WaitForNetwork, policy.decide(StreamErrorKind.NETWORK, 3, 0, 1, online = false))
        assertEquals(FailoverAction.WaitForNetwork, policy.decide(StreamErrorKind.PROBE_TIMEOUT, 0, 0, 1, online = false))
    }

    // ---- uçtan uca: tüm adresler ölü → sıradaki çalışan kanal ----

    @Test fun deadChannelAutoSkipChain() {
        var dead = DeadChannels()
        val tried = linkedSetOf<String>()
        var current: IptvChannel? = ChannelPicker.initial(list, null, dead, now)
        assertEquals("trt 1", current?.id)
        // trt 1, trt haber ve kanal 33 açılmıyor (liste sırasıyla, çevrimsel)
        for (failing in listOf("trt 1", "trt haber", "kanal 33")) {
            assertEquals(failing, current?.id)
            dead = dead.mark(failing, now)
            tried += failing
            current = ChannelPicker.neighbor(list, failing, +1, dead, now, tried)
        }
        assertEquals("atv", current?.id)
        // Ertesi gün işaret düşer
        assertEquals("trt 1", ChannelPicker.initial(list, null, dead, now + DeadChannels.TTL_MS + 1)?.id)
    }
}
