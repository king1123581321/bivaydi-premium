package com.bivaydi.premium.feature.navigation.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {
    private fun p(s: String) = CommandParser.parse(s)

    @Test
    fun turkishNormalisation() {
        assertEquals("muzigi durdur", CommandParser.normalize("Müziği DURDUR!"))
        assertEquals("ise git", CommandParser.normalize("İŞE GİT"))
        assertEquals("klimayi 21 e yap", CommandParser.normalize("Klimayı 21'e... yap"))
        assertEquals("isik", CommandParser.normalize("IŞIK"))
        assertEquals("eve", CommandParser.normalize("  Eve’  "))
    }

    @Test
    fun media() {
        assertEquals(VoiceCommand.MediaPause, p("müziği durdur"))
        assertEquals(VoiceCommand.MediaPause, p("Duraklat"))
        assertEquals(VoiceCommand.MediaPause, p("şarkıyı kapat"))
        assertEquals(VoiceCommand.MediaPlay, p("müziği aç"))
        assertEquals(VoiceCommand.MediaPlay, p("oynat"))
        assertEquals(VoiceCommand.MediaPlay, p("devam et"))
        assertEquals(VoiceCommand.MediaPlay, p("çal"))
        assertEquals(VoiceCommand.MediaNext, p("sonraki şarkı"))
        assertEquals(VoiceCommand.MediaNext, p("Sonrakini çal"))
        assertEquals(VoiceCommand.MediaNext, p("geç"))
        assertEquals(VoiceCommand.MediaPrevious, p("önceki şarkı"))
        assertEquals(VoiceCommand.MediaPrevious, p("geri"))
    }

    @Test
    fun savedPlaces() {
        assertEquals(VoiceCommand.Navigate(PlaceKind.HOME), p("eve git"))
        assertEquals(VoiceCommand.Navigate(PlaceKind.HOME), p("Evime gidelim"))
        assertEquals(VoiceCommand.Navigate(PlaceKind.HOME), p("eve"))
        assertEquals(VoiceCommand.Navigate(PlaceKind.WORK), p("İşe git"))
        assertEquals(VoiceCommand.Navigate(PlaceKind.WORK), p("işyerine götür"))
        assertEquals(VoiceCommand.Navigate(PlaceKind.WORK), p("iş yerine götür"))
        assertEquals(VoiceCommand.Navigate(PlaceKind.WORK), p("ofise rota"))
        // "evet" ev değildir
        assertTrue(p("evet") is VoiceCommand.Unknown)
    }

    @Test
    fun screens() {
        assertEquals(VoiceCommand.OpenAr, p("AR aç"))
        assertEquals(VoiceCommand.OpenAr, p("a r aç"))
        assertEquals(VoiceCommand.OpenAr, p("kamerayı aç"))
        assertEquals(VoiceCommand.OpenMap, p("harita"))
        assertEquals(VoiceCommand.OpenMap, p("haritayı aç"))
        assertEquals(VoiceCommand.OpenDial, p("kadran"))
        assertEquals(VoiceCommand.OpenDial, p("göstergeyi aç"))
    }

    @Test
    fun climateNeverMapsToOtherCommands() {
        assertEquals(VoiceCommand.Climate(21), p("klimayı 21 yap"))
        assertEquals(VoiceCommand.Climate(21), p("Klimayı yirmi bir yap"))
        assertEquals(VoiceCommand.Climate(22), p("sıcaklığı 22 derece yap"))
        assertEquals(VoiceCommand.Climate(null), p("klimayı aç"))
        assertEquals(VoiceCommand.Climate(null), p("klimayı kapat"))
        assertEquals(VoiceCommand.Climate(18), p("on sekiz derece"))
        assertEquals(VoiceCommand.Climate(null), p("ısıtmayı aç"))
    }

    @Test
    fun temperatureParsing() {
        assertEquals(21, CommandParser.parseTemperature(listOf("21")))
        assertEquals(21, CommandParser.parseTemperature(listOf("yirmibir")))
        assertEquals(30, CommandParser.parseTemperature(listOf("otuz")))
        assertNull(CommandParser.parseTemperature(listOf("99")))
        assertNull(CommandParser.parseTemperature(listOf("klimayi")))
    }

    @Test
    fun unknownAndBestCandidate() {
        assertTrue(p("") is VoiceCommand.Unknown)
        assertTrue(p("bugün hava nasıl") is VoiceCommand.Unknown)
        assertEquals(VoiceCommand.Navigate(PlaceKind.HOME), CommandParser.parseBest(listOf("ewe kit", "eve git")))
        assertEquals(VoiceCommand.Unknown("blabla"), CommandParser.parseBest(listOf("blabla", "foo")))
    }
}
