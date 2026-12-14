package com.bivaydi.premium.feature.navigation.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneCommandTest {

    @Test
    fun callWithTurkishSuffixes() {
        assertEquals(VoiceCommand.Call("ahmet"), CommandParser.parse("Ahmet'i ara"))
        assertEquals(VoiceCommand.Call("ali"), CommandParser.parse("Ali’yi ara"))
        assertEquals(VoiceCommand.Call("ayse"), CommandParser.parse("Ayşe'yi arar mısın"))
        assertEquals(VoiceCommand.Call("ahmet yilmaz"), CommandParser.parse("Ahmet Yılmaz'ı ara"))
        // Kesmesiz ek eşleştirmede (VoiceCallResolver) atılır; ayrıştırıcı adı olduğu gibi verir.
        assertEquals(VoiceCommand.Call("annemi"), CommandParser.parse("annemi ara"))
        assertEquals(VoiceCommand.Call("mehmet"), CommandParser.parse("ara Mehmet"))
        assertEquals(VoiceCommand.Call("0532 111 22 33"), CommandParser.parse("0532 111 22 33'ü ara"))
    }

    @Test
    fun recentCallsAndScreens() {
        assertEquals(VoiceCommand.RecentCalls, CommandParser.parse("son aramalar"))
        assertEquals(VoiceCommand.RecentCalls, CommandParser.parse("Son aramaları göster"))
        assertEquals(VoiceCommand.RecentCalls, CommandParser.parse("cevapsız aramalar"))
        assertEquals(VoiceCommand.RecentCalls, CommandParser.parse("arama geçmişi"))
        assertEquals(VoiceCommand.OpenPhone(contacts = true), CommandParser.parse("rehberi aç"))
        assertEquals(VoiceCommand.OpenPhone(contacts = false), CommandParser.parse("telefonu aç"))
        assertEquals(VoiceCommand.OpenPhone(contacts = false), CommandParser.parse("ara"))
    }

    @Test
    fun existingCommandsUnaffected() {
        assertEquals(VoiceCommand.Navigate(PlaceKind.HOME), CommandParser.parse("eve git"))
        assertTrue(CommandParser.parse("klimayı 21 yap") is VoiceCommand.Climate)
        assertEquals(VoiceCommand.MediaNext, CommandParser.parse("sonraki şarkı"))
        assertEquals(VoiceCommand.OpenMap, CommandParser.parse("haritayı aç"))
        assertFalse(CommandParser.parse("aracı göster") is VoiceCommand.Call)
    }

    private class PhoneActions : VoiceActions {
        val spoken = ArrayList<String>()
        var opened: Pair<Boolean, Boolean>? = null
        override fun mediaPause() = false
        override fun mediaPlay() = false
        override fun mediaNext() = false
        override fun mediaPrevious() = false
        override fun savedPlace(kind: PlaceKind): SavedPlace? = null
        override fun navigateTo(kind: PlaceKind, place: SavedPlace) = false
        override fun openAr() = false
        override fun openMap() = false
        override fun openDial() = false
        override fun openClimateApp() = false
        override fun speak(text: String) { spoken += text }
        override fun callContact(query: String): Pair<String, Boolean>? = "$query aranıyor" to true
        override fun openPhone(recents: Boolean, contacts: Boolean): Boolean { opened = recents to contacts; return true }
    }

    @Test
    fun executorRoutesPhoneCommands() {
        val a = PhoneActions()
        val ex = VoiceCommandExecutor(a)
        assertEquals("ahmet aranıyor", ex.execute("Ahmet'i ara", CommandParser.parse("Ahmet'i ara")).reply)
        assertEquals("Son aramalar", ex.execute("son aramalar", VoiceCommand.RecentCalls).reply)
        assertEquals(true to false, a.opened)
        assertEquals(listOf("ahmet aranıyor", "Son aramalar"), a.spoken)
    }

    @Test
    fun executorWithoutPhoneSupportSaysUnavailable() {
        val a = object : VoiceActions {
            override fun mediaPause() = false
            override fun mediaPlay() = false
            override fun mediaNext() = false
            override fun mediaPrevious() = false
            override fun savedPlace(kind: PlaceKind): SavedPlace? = null
            override fun navigateTo(kind: PlaceKind, place: SavedPlace) = false
            override fun openAr() = false
            override fun openMap() = false
            override fun openDial() = false
            override fun openClimateApp() = false
            override fun speak(text: String) = Unit
        }
        val fb = VoiceCommandExecutor(a).execute("ahmeti ara", VoiceCommand.Call("ahmeti"))
        assertFalse(fb.ok)
        assertEquals(VoiceCommandExecutor.NO_PHONE, fb.reply)
    }
}
