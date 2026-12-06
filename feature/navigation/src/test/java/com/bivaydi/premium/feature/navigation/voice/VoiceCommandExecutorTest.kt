package com.bivaydi.premium.feature.navigation.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandExecutorTest {

    private class FakeActions(
        var media: Boolean = true,
        val places: Map<PlaceKind, SavedPlace> = emptyMap(),
        var climateApp: Boolean = false,
    ) : VoiceActions {
        val log = ArrayList<String>()
        val spoken = ArrayList<String>()
        override fun mediaPause() = media.also { log += "pause" }
        override fun mediaPlay() = media.also { log += "play" }
        override fun mediaNext() = media.also { log += "next" }
        override fun mediaPrevious() = media.also { log += "prev" }
        override fun savedPlace(kind: PlaceKind) = places[kind]
        override fun navigateTo(kind: PlaceKind, place: SavedPlace): Boolean { log += "nav:$kind"; return true }
        override fun openAr(): Boolean { log += "ar"; return true }
        override fun openMap(): Boolean { log += "map"; return true }
        override fun openDial(): Boolean = false
        override fun openClimateApp(): Boolean { log += "climateApp"; return climateApp }
        override fun speak(text: String) { spoken += text }
    }

    @Test
    fun climateOnlySpeaksAndOpensAppNeverAnythingElse() {
        val a = FakeActions(climateApp = true)
        val fb = VoiceCommandExecutor(a).execute("klimayı 21 yap", CommandParser.parse("klimayı 21 yap"))
        assertEquals(VoiceCommandExecutor.CLIMATE_REPLY, fb.reply)
        assertEquals(listOf("climateApp"), a.log)
        assertEquals(listOf("Klimayı araç kendi ekranından ayarlayın"), a.spoken)
    }

    @Test
    fun navigationNeedsSavedPlace() {
        val a = FakeActions(places = mapOf(PlaceKind.HOME to SavedPlace(41.0, 28.9)))
        val ex = VoiceCommandExecutor(a)
        assertEquals("Eve rota hesaplanıyor", ex.execute("eve git", VoiceCommand.Navigate(PlaceKind.HOME)).reply)
        val fb = ex.execute("işe git", VoiceCommand.Navigate(PlaceKind.WORK))
        assertFalse(fb.ok)
        assertTrue(fb.reply.startsWith("İş adresi kayıtlı değil"))
        assertEquals(listOf("nav:HOME"), a.log)
    }

    @Test
    fun mediaAndScreens() {
        val a = FakeActions()
        val ex = VoiceCommandExecutor(a)
        assertEquals("Müzik durduruldu", ex.execute("", VoiceCommand.MediaPause).reply)
        assertEquals("Sonraki parça", ex.execute("", VoiceCommand.MediaNext).reply)
        assertEquals("AR açılıyor", ex.execute("", VoiceCommand.OpenAr).reply)
        assertFalse(ex.execute("", VoiceCommand.OpenDial).ok)
        a.media = false
        assertEquals(VoiceCommandExecutor.NO_MEDIA, ex.execute("", VoiceCommand.MediaPlay).reply)
        assertEquals("Anlayamadım", ex.execute("x", VoiceCommand.Unknown("x")).reply)
    }

    @Test
    fun savedPlaceParsing() {
        assertEquals(SavedPlace(41.0151, 28.9795), SavedPlace.parse("41.0151,28.9795"))
        assertEquals(SavedPlace(41.0151, 28.9795), SavedPlace.parse(" 41.0151 ; 28.9795 "))
        assertEquals(SavedPlace(41.0, 29.0), SavedPlace.parse("41 29"))
        assertNull(SavedPlace.parse(""))
        assertNull(SavedPlace.parse(null))
        assertNull(SavedPlace.parse("0,0"))
        assertNull(SavedPlace.parse("95,10"))
        assertNull(SavedPlace.parse("ev"))
        assertEquals("41.015100,28.979500", SavedPlace(41.0151, 28.9795).format())
        assertEquals(SavedPlace(41.0151, 28.9795), SavedPlace.parse(SavedPlace(41.0151, 28.9795).format()))
    }
}
