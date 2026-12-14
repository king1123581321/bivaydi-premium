package com.bivaydi.premium.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class PhoneModelTest {
    private val ahmetY = PhoneContact(1, "Ahmet Yılmaz", listOf(PhoneNumber("+90 532 111 22 33", "Mobil")))
    private val ahmetK = PhoneContact(2, "Ahmet Kaya", listOf(PhoneNumber("0533 444 55 66", "Mobil"), PhoneNumber("0212 555 00 11", "İş")))
    private val ayse = PhoneContact(3, "Ayşe Çelik", listOf(PhoneNumber("05051234567")), starred = true)
    private val ismail = PhoneContact(4, "İSMAİL ŞAHİN", listOf(PhoneNumber("0542 000 11 22")))
    private val annem = PhoneContact(5, "Annem", listOf(PhoneNumber("0555 999 88 77")))
    private val gul = PhoneContact(6, "Gül Öztürk", listOf(PhoneNumber("0532 777 66 55")))
    private val all = listOf(ahmetY, ahmetK, ayse, ismail, annem, gul)

    @Test
    fun turkishFoldingIsCaseAndAccentInsensitive() {
        assertEquals("ismail sahin", PhoneText.fold("İSMAİL ŞAHİN"))
        assertEquals("gul ozturk", PhoneText.fold("Gül Öztürk"))
        assertEquals("ayse celik", PhoneText.fold("  Ayşe   Çelik! "))
        assertEquals("ilgaz", PhoneText.fold("ILGAZ"))
        assertEquals("dogan", PhoneText.fold("Doğan"))
    }

    @Test
    fun numberKeyNormalizesTurkishFormats() {
        assertEquals("5321112233", PhoneText.numberKey("+90 532 111 22 33"))
        assertEquals("5321112233", PhoneText.numberKey("0532 111 22 33"))
        assertEquals("5321112233", PhoneText.numberKey("0090 532 111 22 33"))
        assertEquals("5321112233", PhoneText.numberKey("5321112233"))
        assertEquals("0532 111 22 33", PhoneText.formatNumber("+90 532 111 22 33"))
        assertEquals("112", PhoneText.formatNumber("112"))
        assertTrue(PhoneText.looksLikeNumber("0532 111"))
        assertFalse(PhoneText.looksLikeNumber("ahmet 12"))
    }

    @Test
    fun searchEquivalentLettersAndCase() {
        assertEquals(listOf(ismail), ContactSearch.search(all, "ismail sahin"))
        assertEquals(listOf(ismail), ContactSearch.search(all, "İsmail"))
        assertEquals(listOf(gul), ContactSearch.search(all, "gul oz"))
        assertEquals(listOf(ayse), ContactSearch.search(all, "AYSE"))
        assertEquals(listOf(ayse), ContactSearch.search(all, "çelik"))
    }

    @Test
    fun searchRanksPrefixInitialsAndNumbers() {
        // Baş harfler: "ay" → Ahmet Yılmaz (ve "Ayşe" ad başı daha yüksek puanla önce).
        val ay = ContactSearch.search(all, "ay")
        assertEquals(ayse, ay.first())
        assertTrue(ahmetY in ay)
        assertEquals(ContactSearch.INITIALS, ContactSearch.score(ahmetY, "ay"))
        // Sözcük başı: "kaya" → Ahmet Kaya
        assertEquals(listOf(ahmetK), ContactSearch.search(all, "kaya"))
        // Numara içinde: biçimden bağımsız
        assertEquals(listOf(ahmetY), ContactSearch.search(all, "111 22"))
        assertEquals(listOf(ahmetY), ContactSearch.search(all, "05321112233"))
        assertEquals(listOf(ahmetK), ContactSearch.search(all, "0212"))
        // Boş sorgu: herkes; eşit puanda yıldızlı önce
        assertEquals(ayse, ContactSearch.search(all, "").first())
        assertTrue(ContactSearch.search(all, "zzz").isEmpty())
    }

    @Test
    fun sectionLetters() {
        assertEquals("Ş", ContactSearch.sectionOf("şule"))
        assertEquals("İ", ContactSearch.sectionOf("ismail"))
        assertEquals("#", ContactSearch.sectionOf("+90 532"))
    }

    @Test
    fun voiceSingleMatchCallsDirectly() {
        val r = VoiceCallResolver.resolve(all, "annemi")
        assertEquals(VoiceCallResolution.Single(CallOption("Annem", annem.numbers.first())), r)
        val g = VoiceCallResolver.resolve(all, "gül")
        assertTrue(g is VoiceCallResolution.Single)
        val y = VoiceCallResolver.resolve(all, "ahmet yilmaz")
        assertEquals("Ahmet Yılmaz", (y as VoiceCallResolution.Single).option.name)
        // Eksiz biçim ("ayşeyi" → "ayşe")
        assertEquals("Ayşe Çelik", (VoiceCallResolver.resolve(all, "ayseyi") as VoiceCallResolution.Single).option.name)
    }

    @Test
    fun voiceManyMatchesOfferChoices() {
        val r = VoiceCallResolver.resolve(all, "ahmet")
        r as VoiceCallResolution.Choose
        // İki Ahmet, üç numara (Kaya'nın iki numarası ayrı seçenek)
        assertEquals(3, r.options.size)
        assertEquals(setOf("Ahmet Yılmaz", "Ahmet Kaya"), r.options.mapNotNull { it.name }.toSet())
        // Tek kişi ama iki numara → seçim
        val k = VoiceCallResolver.resolve(all, "ahmet kaya")
        assertEquals(2, (k as VoiceCallResolution.Choose).options.size)
    }

    @Test
    fun voiceExactNameBeatsPrefix() {
        val ahmet = PhoneContact(9, "Ahmet", listOf(PhoneNumber("0500 000 00 01")))
        val r = VoiceCallResolver.resolve(all + ahmet, "ahmet")
        assertEquals("Ahmet", (r as VoiceCallResolution.Single).option.name)
    }

    @Test
    fun voiceNumberAndNotFound() {
        val n = VoiceCallResolver.resolve(all, "0532 999 88 77")
        assertEquals("05329998877", (n as VoiceCallResolution.Single).option.number.number)
        assertNull(n.option.name)
        assertEquals(VoiceCallResolution.NotFound("zeynep"), VoiceCallResolver.resolve(all, "zeynep"))
        assertEquals(VoiceCallResolution.NotFound(""), VoiceCallResolver.resolve(all, "  "))
        assertEquals(listOf("ahmeti", "ahmet"), VoiceCallResolver.variants("Ahmeti"))
        assertEquals(listOf("ali"), VoiceCallResolver.variants("Ali"))
    }

    @Test
    fun callLogFormats() {
        assertEquals("—", CallLogFormat.duration(0))
        assertEquals("45 sn", CallLogFormat.duration(45))
        assertEquals("3 dk 05 sn", CallLogFormat.duration(185))
        assertEquals("1 sa 02 dk", CallLogFormat.duration(3720))
        assertEquals("01:23", CallLogFormat.clock(83))
        assertEquals("1:00:05", CallLogFormat.clock(3605))
        assertEquals(CallType.MISSED, CallType.fromAndroid(3))
        assertEquals(CallType.OUTGOING, CallType.fromAndroid(2))
        assertEquals(CallType.REJECTED, CallType.fromAndroid(6))
        assertEquals(CallType.OTHER, CallType.fromAndroid(4))
    }

    @Test
    fun callLogRelativeTime() {
        val tz = TimeZone.getTimeZone("Europe/Istanbul")
        val now = 1_765_710_000_000L // 2025-12-14 ~14:00 İstanbul
        assertEquals(CallLogFormat.time(now - 60_000, now, tz).length, 5) // "HH:mm"
        assertTrue(CallLogFormat.time(now - 86_400_000L, now, tz).startsWith("Dün "))
        assertTrue(CallLogFormat.time(now - 5 * 86_400_000L, now, tz).contains("Ara"))
        assertTrue(CallLogFormat.time(now - 400 * 86_400_000L, now, tz).endsWith("2024"))
    }

    @Test
    fun displayNameFallsBackToContactThenNumber() {
        val idx = CallLogFormat.indexByNumber(all)
        assertEquals("Ahmet Yılmaz", CallLogFormat.displayName(CallEntry("05321112233", null, CallType.INCOMING, 0, 10), idx))
        assertEquals("Kurye", CallLogFormat.displayName(CallEntry("05321112233", "Kurye", CallType.INCOMING, 0, 10), idx))
        assertEquals("0544 123 45 67", CallLogFormat.displayName(CallEntry("+905441234567", "", CallType.MISSED, 0, 0), idx))
        assertEquals("Bilinmeyen numara", CallLogFormat.displayName(CallEntry("", null, CallType.MISSED, 0, 0), idx))
    }

    @Test
    fun frequentCallsSkipMissedAndRankByCount() {
        val idx = CallLogFormat.indexByNumber(all)
        val calls = listOf(
            CallEntry("05321112233", null, CallType.OUTGOING, 300, 10),
            CallEntry("+90 532 111 22 33", null, CallType.INCOMING, 200, 10),
            CallEntry("05559998877", null, CallType.OUTGOING, 400, 10),
            CallEntry("05440000000", null, CallType.MISSED, 500, 0),
            CallEntry("05440000000", null, CallType.MISSED, 600, 0),
        )
        val f = CallLogFormat.frequent(calls, idx)
        assertEquals(listOf("Ahmet Yılmaz", "Annem"), f.map { it.name })
        assertEquals("Mobil", f.first().number.label)
    }

    @Test
    fun carPhoneAppPicker() {
        val apps = listOf("com.spotify.music" to "Spotify", "com.byd.btcall" to "Bluetooth Telefon", "com.example" to "Telefon Kılıfı")
        assertEquals("com.byd.btcall", PhoneAppPicker.pick(apps))
        assertEquals("com.byd.bluetooth", PhoneAppPicker.pick(apps + ("com.byd.bluetooth" to "BT")))
        assertEquals("com.foo.dialer", PhoneAppPicker.pick(listOf("com.foo.dialer" to "Arayıcı")))
        assertNull(PhoneAppPicker.pick(listOf("com.spotify.music" to "Spotify")))
        assertNull(PhoneAppPicker.pick(listOf("com.bivaydi.premium" to "Telefon"), self = "com.bivaydi.premium"))
    }

    @Test
    fun bydProviderHeuristics() {
        assertTrue(BydPhonebookProvider.isCandidate("com.byd.bluetooth.phonebook", "com.byd.bluetooth"))
        assertTrue(BydPhonebookProvider.isCandidate("byd.pbap.provider", "com.example"))
        assertFalse(BydPhonebookProvider.isCandidate("com.android.contacts", "com.android.providers.contacts"))
        assertFalse(BydPhonebookProvider.isCandidate("com.byd.media.provider", "com.byd.media"))
        assertEquals(1 to 3, BydPhonebookProvider.pickColumns(listOf("_id", "Name", "type", "Number")))
        assertEquals(2 to 0, BydPhonebookProvider.pickColumns(listOf("phone", "x", "display_name")))
        assertNull(BydPhonebookProvider.pickColumns(listOf("_id", "title")))
        val c = BydPhonebookProvider.toContacts(
            listOf("Ali" to "0532 111 22 33", "Ali" to "+905321112233", "Ali" to "0212 000 00 00", null to "05440001122", "X" to "12"),
        )
        assertEquals(2, c.size)
        assertEquals(2, c.first { it.name == "Ali" }.numbers.size)
        assertEquals("0544 000 11 22", c[1].name)
    }

    @Test
    fun initials() {
        assertEquals("AY", PhoneText.initials("Ahmet Yılmaz"))
        assertEquals("İŞ", PhoneText.initials("ismail şahin"))
        assertEquals("A", PhoneText.initials("Annem"))
        assertEquals("#", PhoneText.initials("+90 532"))
    }
}
