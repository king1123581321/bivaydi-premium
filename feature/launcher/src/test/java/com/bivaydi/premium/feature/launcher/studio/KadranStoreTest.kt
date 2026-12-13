package com.bivaydi.premium.feature.launcher.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class KadranStoreTest {
    private var t = 1_000L
    private fun store() = KadranStore(Files.createTempDirectory("kadran").toFile()) { t++ }

    @Test fun `gecerli tasarim kaydedilir, gecersiz yazilmaz`() {
        val s = store()
        val ok = s.save(KadranPrompts.EXAMPLE_MINIMAL, KadranStore.SOURCE_STUDIO)
        assertTrue(ok is KadranStore.SaveResult.Ok)
        val bad = s.save("{\"format\":\"bivaydi-kadran\"}", KadranStore.SOURCE_STUDIO)
        assertTrue(bad is KadranStore.SaveResult.Invalid)
        assertEquals(1, s.list().size)
        assertEquals("Sade Çizgi", s.list().single().name)
    }

    @Test fun `yeniden adlandirma ve silme, secili tasarim temizlenir`() {
        val s = store()
        val d = (s.save(KadranPrompts.EXAMPLE_MAP, KadranStore.SOURCE_IMPORT) as KadranStore.SaveResult.Ok).design
        assertTrue(d.id.startsWith("genis-rota-"))
        s.setActive(KadranRef.User(d.id))
        val r = s.rename(d.id, "Akşam Yolu") as KadranStore.SaveResult.Ok
        assertEquals(d.id, r.design.id)
        assertEquals("Akşam Yolu", s.get(d.id)!!.name)
        assertEquals(KadranStore.SOURCE_IMPORT, s.get(d.id)!!.source)
        assertEquals(KadranRef.User(d.id), s.active())
        assertTrue(s.delete(d.id))
        assertNull(s.active())
        assertTrue(s.list().isEmpty())
    }

    @Test fun `telefon kutusu ve sinir`() {
        val s = store()
        repeat(KadranStore.MAX_DESIGNS) { s.save(KadranPrompts.EXAMPLE_MINIMAL, if (it == 0) KadranStore.SOURCE_PHONE else KadranStore.SOURCE_STUDIO) }
        val phone = s.list().first { it.source == KadranStore.SOURCE_PHONE }
        s.addUnseenPhone(phone.id)
        assertEquals(listOf(phone.id), s.unseenPhone())
        // Sınır dolu: en eski telefon kaydı yer açar.
        assertTrue(s.save(KadranPrompts.EXAMPLE_MAP, KadranStore.SOURCE_STUDIO) is KadranStore.SaveResult.Ok)
        assertNull(s.get(phone.id))
        assertTrue(s.unseenPhone().isEmpty())
        assertTrue(s.save(KadranPrompts.EXAMPLE_MAP, KadranStore.SOURCE_STUDIO) is KadranStore.SaveResult.Failed)
    }

    @Test fun `ref ayristirma yol gecisini reddeder`() {
        assertEquals(KadranRef.Gallery("01-kutup-gecesi.json"), KadranRef.parse("gallery:01-kutup-gecesi.json"))
        assertNull(KadranRef.parse("user:../x"))
        assertNull(KadranRef.parse("user:a/b"))
        assertNull(KadranRef.parse("other:x"))
        assertEquals("kutup-gecesi-cagri", KadranStore.slug("Kutup Gecesi Çağrı!"))
    }
}
