package com.bivaydi.premium.feature.launcher.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KadranValidatorTest {

    private fun design(elements: String, extra: String = "") = """
        {
          "format": "bivaydi-kadran",
          "version": 1,
          "name": "Deneme"$extra,
          "elements": [
            $elements
          ]
        }
    """.trimIndent()

    private val speed = """{ "type": "speed", "x": 700, "y": 200, "w": 500, "h": 300 }"""

    @Test fun `en kucuk gecerli tasarim`() {
        val r = KadranValidator.parse(design(speed))
        assertTrue(r.issues.joinToString { it.text() }, r.ok)
        assertEquals("Deneme", r.spec!!.name)
        assertEquals(KType.SPEED, r.spec!!.elements.single().type)
    }

    @Test fun `json hatasi satir ve sutunla bildirilir`() {
        val r = KadranValidator.parse("{\n  \"format\": \"bivaydi-kadran\",\n  \"version\": 1,\n  \"name\": \"A\"\n  \"elements\": []\n}")
        assertFalse(r.ok)
        val e = r.errors.single()
        assertEquals(5, e.line)
        assertTrue(e.message, e.message.contains("virgül"))
    }

    @Test fun `fazladan virgul ve tek tirnak anlasilir hata verir`() {
        val a = KadranValidator.parse("""{"format":"bivaydi-kadran","version":1,"name":"A","elements":[$speed,]}""")
        assertTrue(a.errors.single().message.contains("fazladan virgül"))
        val b = KadranValidator.parse("{'format': 1}")
        assertTrue(b.errors.single().message.contains("çift tırnak"))
    }

    @Test fun `kod citi ve aciklama metni hos gorulur, satir ozgun metne gore`() {
        val text = "İşte tasarım:\n```json\n" + design(speed) + "\n```\nİyi sürüşler!"
        val r = KadranValidator.parse(text)
        assertTrue(r.ok)
        val bad = "Açıklama\n```json\n{\n\"format\": \"bivaydi-kadran\",\n\"version\": 2\n}\n```"
        val e = KadranValidator.parse(bad).errors.first { it.path == "version" }
        assertEquals(5, e.line)
    }

    @Test fun `hiz ogesi zorunlu`() {
        val r = KadranValidator.parse(design("""{ "type": "clock", "x": 0, "y": 0, "w": 200, "h": 60 }"""))
        assertFalse(r.ok)
        assertTrue(r.errors.any { it.message.contains("Hız her zaman görünmeli") })
    }

    @Test fun `kosullu hiz yetmez`() {
        val r = KadranValidator.parse(design("""{ "type": "speed", "x": 0, "y": 0, "w": 200, "h": 60, "when": "nav" }"""))
        assertFalse(r.ok)
    }

    @Test fun `buyuk harita varken menzil zorunlu ve hiz haritanin ustunde olmali`() {
        val noRange = KadranValidator.parse(design("""{ "type": "map", "x": 0, "y": 0, "w": 1920, "h": 720 }, $speed"""))
        assertTrue(noRange.errors.any { it.message.contains("menzil") })
        val covered = KadranValidator.parse(design(
            """$speed, { "type": "range", "x": 1500, "y": 40, "w": 300, "h": 100 }, { "type": "map", "x": 0, "y": 0, "w": 1920, "h": 720 }""",
        ))
        assertTrue(covered.errors.any { it.message.contains("altında kalıyor") })
        val ok = KadranValidator.parse(design(
            """{ "type": "map", "x": 0, "y": 0, "w": 1920, "h": 720 }, $speed, { "type": "range", "x": 1500, "y": 40, "w": 300, "h": 100 }""",
        ))
        assertTrue(ok.issues.joinToString { it.text() }, ok.ok)
    }

    @Test fun `tuvalden tasan oge yol ve satirla reddedilir`() {
        val r = KadranValidator.parse(design("""$speed,
            { "type": "clock", "x": 1800, "y": 0, "w": 300, "h": 60 }"""))
        val e = r.errors.single()
        assertEquals("elements[1].w", e.path)
        assertTrue(e.line > 0)
        assertTrue(e.message.contains("1920"))
    }

    @Test fun `bilinmeyen tur, baglama ve renk turkce aciklanir`() {
        val r = KadranValidator.parse(design("""$speed,
            { "type": "gauge", "x": 0, "y": 0, "w": 10, "h": 10 },
            { "type": "arc", "x": 0, "y": 0, "w": 300, "h": 300, "bind": "spd" },
            { "type": "arc", "x": 0, "y": 0, "w": 300, "h": 300, "bind": "gear" },
            { "type": "text", "x": 0, "y": 0, "w": 300, "h": 40, "text": "{hiz} km", "color": "@mor" },
            { "type": "panel", "x": 0, "y": 0, "w": 300, "h": 40, "color": "kirmizi" }"""))
        val msgs = r.errors.map { it.path + " " + it.message }
        assertTrue(msgs.toString(), msgs.any { it.startsWith("elements[1].type") && it.contains("Bilinmeyen tür") })
        assertTrue(msgs.any { it.startsWith("elements[2].bind") && it.contains("spd") })
        assertTrue(msgs.any { it.startsWith("elements[3].bind") && it.contains("metin verisidir") })
        assertTrue(msgs.any { it.startsWith("elements[4].text") && it.contains("{hiz}") })
        assertTrue(msgs.any { it.startsWith("elements[5].color") && it.contains("#RRGGBB") })
    }

    @Test fun `adli renk tanimliysa gecer, degilse hata`() {
        val ok = KadranValidator.parse(design(
            """$speed, { "type": "panel", "x": 0, "y": 0, "w": 300, "h": 40, "color": "@kart" }""",
            extra = """, "colors": { "kart": { "day": "#FFFFFF", "night": "#101010" } }""",
        ))
        assertTrue(ok.issues.joinToString { it.text() }, ok.ok)
        val bad = KadranValidator.parse(design("""$speed, { "type": "panel", "x": 0, "y": 0, "w": 300, "h": 40, "color": "@kart" }"""))
        assertTrue(bad.errors.single().message.contains("@kart"))
    }

    @Test fun `bilinmeyen alan uyari, tasarim yine gecerli ve oneri verir`() {
        val r = KadranValidator.parse(design("""{ "type": "speed", "x": 700, "y": 200, "w": 500, "h": 300, "Size": 100 }"""))
        assertTrue(r.ok)
        assertTrue(r.warnings.single().message.contains("\"size\" mi demek istediniz"))
    }

    @Test fun `bicim ve surum denetlenir`() {
        val r = KadranValidator.parse("""{"format":"baska","version":3,"name":"A","elements":[$speed]}""")
        assertTrue(r.errors.any { it.path == "format" })
        assertTrue(r.errors.any { it.path == "version" && it.message.contains("sürüm 1") })
    }

    @Test fun `asiri buyuk ve derin girdi guvenle reddedilir`() {
        assertFalse(KadranValidator.parse("{" + " ".repeat(KadranJson.MAX_CHARS) + "}").ok)
        assertFalse(KadranValidator.parse("{\"a\":" + "[".repeat(50) + "]".repeat(50) + "}").ok)
        val many = (0..100).joinToString(",") { speed }
        assertTrue(KadranValidator.parse(design(many)).errors.any { it.message.contains("En çok 80") })
    }

    @Test fun `gece gunduz rengi cozulur`() {
        val c = KColor.DayNight(KColor.Fixed(0xFFFFFFFF), KColor.Named("x"))
        val custom = mapOf("x" to KColor.Named("accent"))
        val builtin = { n: String -> if (n == "accent") 0xFF0A84FFL else null }
        assertEquals(0xFFFFFFFFL, KColors.resolve(c, dark = false, custom = custom, builtin = builtin))
        assertEquals(0xFF0A84FFL, KColors.resolve(c, dark = true, custom = custom, builtin = builtin))
        // Döngü koruması
        val loop = mapOf("a" to KColor.Named("b"), "b" to KColor.Named("a"))
        assertNull(KColors.resolve(KColor.Named("a"), true, loop, { null }))
        assertEquals(0x80112233L, KColors.parseHex("#80112233"))
        assertEquals(0xFF112233L, KColors.parseHex("#112233"))
        assertNull(KColors.parseHex("#1122"))
    }

    @Test fun `disa aktarilan metin yeniden ayristirilir`() {
        val r = KadranValidator.parse(KadranPrompts.EXAMPLE_MAP)
        assertTrue(r.issues.joinToString { it.text() }, r.ok)
        val renamed = KadranJson.withString(r.spec!!.source, "name", "Yeni \"ad\"")
        val again = KadranValidator.parse(KadranJson.write(renamed))
        assertTrue(again.ok)
        assertEquals("Yeni \"ad\"", again.spec!!.name)
        assertEquals(r.spec!!.elements.size, again.spec!!.elements.size)
    }

    @Test fun `istem kitindeki ornekler gecerli ve kit tum turleri anlatir`() {
        assertTrue(KadranValidator.parse(KadranPrompts.EXAMPLE_MINIMAL).ok)
        val kit = KadranPrompts.kit("Gece mavi, solda hız")
        assertTrue(kit.contains("Gece mavi, solda hız"))
        KType.entries.forEach { assertTrue(it.key, kit.contains("\"${it.key}\"")) }
        KBind.entries.forEach { assertTrue(it.key, kit.contains(it.key)) }
    }

    @Test fun `duzeltme metni hata, ilgili sema ve json icerir`() {
        val json = design("""{ "type": "arc", "x": 0, "y": 0, "w": 300, "h": 300, "bind": "hiz" }""")
        val r = KadranValidator.parse(json)
        val fix = KadranPrompts.fix(json, r)
        assertTrue(fix.contains("\"hiz\""))
        assertTrue(fix.contains("Hız her zaman görünmeli"))
        assertTrue(fix.contains("\"arc\""))
        assertTrue(fix.contains("speed (sayı)"))
        assertTrue(fix.trimEnd().endsWith("}"))
    }

    @Test fun `galeri tasarimlarinin hepsi gecerli, ozgun adli ve en az 19`() {
        val dir = listOf(File("src/main/assets/kadran"), File("feature/launcher/src/main/assets/kadran")).first { it.isDirectory }
        val files = dir.listFiles { f -> f.name.endsWith(".json") }!!.sortedBy { it.name }
        assertTrue("galeri ${files.size}", files.size >= 19)
        val names = mutableSetOf<String>()
        for (f in files) {
            val r = KadranValidator.parse(f.readText())
            assertTrue(f.name + ": " + r.issues.joinToString { it.text() }, r.ok)
            assertTrue(f.name + " uyarı: " + r.warnings.joinToString { it.text() }, r.warnings.isEmpty())
            assertTrue("yinelenen ad ${r.spec!!.name}", names.add(r.spec!!.name))
        }
        // Mevcut 11 yerleşik tasarımla birlikte galeri ≥ 30.
        assertTrue(files.size + 11 >= 30)
    }

    @Test fun `sablon doldurma`() {
        assertEquals("Varış — · 12 km", KadranTemplate.fill("Varış {nav.eta} · {range} km") { if (it == KBind.RANGE) "12" else null })
        assertEquals(listOf("x.y"), KadranTemplate.unknownTokens("{x.y} {speed}"))
        assertNotNull(KadranTemplate.tokens("{speed}").single())
    }
}
