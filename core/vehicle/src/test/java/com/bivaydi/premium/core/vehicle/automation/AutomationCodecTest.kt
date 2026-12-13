package com.bivaydi.premium.core.vehicle.automation

import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationCodecTest {
    private var n = 0
    private fun id() = "id${++n}"

    @Test fun templatesRoundTrip() {
        val flows = AutomationTemplates.all.map { it.build(id()) }
        val json = AutomationCodec.encodeDocument(flows)
        val r = AutomationCodec.decode(json)
        assertTrue(r.errors.toString(), r.ok)
        assertEquals(flows, r.flows)
    }

    @Test fun compactRoundTripEqualsPretty() {
        val f = AutomationTemplates.all[3].build("x")
        assertEquals(listOf(f), AutomationCodec.decode(AutomationCodec.encodeFlow(f, pretty = false)).flows)
    }

    @Test fun acceptsAiAnswerWithFenceAndProse() {
        val ai = """
            Tabii! İşte otomasyonun:
            ```json
            {"schema":"bivaydi.automation","version":1,"flows":[{"name":"Gece","triggers":[{"type":"time","at":"23:00","days":["pzt","Sal"]}],
             "conditions":[{"type":"battery","min":20}],"actions":[{"type":"media","command":"pause"}]}]}
            ```
            Umarım işine yarar.
        """.trimIndent()
        val r = AutomationCodec.decode(ai, ::id)
        assertTrue(r.errors.toString(), r.ok)
        val f = r.flows.single()
        assertEquals(Trigger.Time(23 * 60, setOf(1, 2)), f.triggers.single())
        assertEquals(Condition.Range(Signal.SOC_PCT, 20.0, null), f.conditions.single())
        assertEquals(60, f.cooldownSec)
    }

    @Test fun singleFlowObjectAndArrayAccepted() {
        val one = """{"name":"A","triggers":[{"type":"button"}],"actions":[{"type":"open_screen","route":"media"}]}"""
        assertTrue(AutomationCodec.decode(one, ::id).ok)
        assertTrue(AutomationCodec.decode("[$one,$one]", ::id).ok)
    }

    @Test fun rejectsVehicleWriteActions() {
        val bad = listOf("climate_on", "set_ac", "ac", "open_window", "Trunk", "unlock_doors", "lock", "drive_mode", "regen_level",
            "ambient_light", "can_write", "start_vehicle", "sunroof_open", "seat_heat", "klima aç", "set_gear", "steering", "horn")
        for (t in bad) {
            val r = AutomationCodec.decode("""{"name":"x","triggers":[{"type":"button"}],"actions":[{"type":"$t"}]}""", ::id)
            assertFalse(t, r.ok)
            assertTrue("$t yasak işaretlenmeli: ${r.errors}", r.forbidden)
        }
    }

    @Test fun oneForbiddenActionRejectsWholeDocument() {
        val doc = """{"version":1,"flows":[
            {"name":"iyi","triggers":[{"type":"button"}],"actions":[{"type":"notify","title":"a"}]},
            {"name":"kötü","triggers":[{"type":"button"}],"actions":[{"type":"notify","title":"a"},{"type":"climate","temp":21}]}]}"""
        val r = AutomationCodec.decode(doc, ::id)
        assertFalse(r.ok)
        assertTrue(r.forbidden)
        assertTrue(AutomationPromptKit.fixRequest(r).contains("climate"))
    }

    @Test fun allowedTypesNeverForbidden() {
        AutomationSafety.ALLOWED_ACTIONS.forEach { assertFalse(it, AutomationSafety.isForbiddenActionType(it)) }
    }

    @Test fun unknownActionRejected() {
        val r = AutomationCodec.decode("""{"name":"x","triggers":[{"type":"button"}],"actions":[{"type":"teleport"}]}""", ::id)
        assertFalse(r.ok)
        assertFalse(r.forbidden)
    }

    @Test fun httpToLocalVehicleServicesRejected() {
        for (u in listOf("http://127.0.0.1:8080/api/launcher/v1/summary", "http://localhost:5555", "http://[::1]/", "http://0.0.0.0/",
            "http://2130706433/", "http://0x7f000001/", "http://0177.0.0.1/", "http://169.254.1.1/", "ftp://ev.lan/", "http://a:b@ev.lan/")) {
            val r = AutomationCodec.decode("""{"name":"x","triggers":[{"type":"button"}],"actions":[{"type":"http","url":"$u"}]}""", ::id)
            assertFalse(u, r.ok)
        }
        val ok = AutomationCodec.decode("""{"name":"x","triggers":[{"type":"button"}],"actions":[{"type":"http","method":"get","url":"http://192.168.1.20:8123/api/webhook/x"}]}""", ::id)
        assertTrue(ok.errors.toString(), ok.ok)
        assertEquals("GET", (ok.flows.single().actions.single() as Action.Http).method)
    }

    @Test fun launchAppDeniesBridgePackages() {
        assertNotNull(AutomationSafety.packageProblem("com.byd.clusterdebug"))
        assertNotNull(AutomationSafety.packageProblem("com.byd.autoservice"))
        assertNotNull(AutomationSafety.packageProblem("com.bivaydi.premium"))
        assertNull(AutomationSafety.packageProblem("com.spotify.music"))
        val r = AutomationCodec.decode("""{"name":"x","triggers":[{"type":"button"}],"actions":[{"type":"launch_app","package":"com.byd.clusterdebug"}]}""", ::id)
        assertTrue(r.forbidden)
    }

    @Test fun limitsEnforced() {
        val t = (1..7).joinToString(",") { """{"type":"button"}""" }
        assertFalse(AutomationCodec.decode("""{"name":"x","triggers":[$t],"actions":[{"type":"notify","title":"a"}]}""", ::id).ok)
        assertFalse(AutomationCodec.decode("""{"name":"x","triggers":[],"actions":[{"type":"notify","title":"a"}]}""", ::id).ok)
        assertFalse(AutomationCodec.decode("""{"name":"x","triggers":[{"type":"button"}],"actions":[]}""", ::id).ok)
        assertFalse(AutomationCodec.decode("""{"name":"","triggers":[{"type":"button"}],"actions":[{"type":"notify","title":"a"}]}""", ::id).ok)
        val r = AutomationCodec.decode("""{"name":"x","cooldownSec":0,"triggers":[{"type":"button"}],"actions":[{"type":"notify","title":"a"}]}""", ::id)
        assertTrue(r.ok)
        assertEquals(1, r.flows.single().cooldownSec)
        assertEquals(86_400, AutomationCodec.decode("""{"name":"x","cooldownSec":999999,"triggers":[{"type":"button"}],"actions":[{"type":"notify","title":"a"}]}""", ::id).flows.single().cooldownSec)
    }

    @Test fun newerVersionRejected() {
        val r = AutomationCodec.decode("""{"schema":"bivaydi.automation","version":2,"flows":[]}""")
        assertFalse(r.ok)
    }

    @Test fun malformedJsonReportsPosition() {
        val r = AutomationCodec.decode("{\"name\":\"x\",\n\"triggers\":[}")
        assertFalse(r.ok)
        assertTrue(r.errors.single().message, r.errors.single().message.contains("satır 2"))
    }

    @Test fun shortcutAddsButtonTrigger() {
        val r = AutomationCodec.decode("""{"name":"x","triggers":[{"type":"gear","to":"P"}],"actions":[{"type":"notify","title":"a"}],"shortcut":{"dock":true}}""", ::id)
        assertTrue(r.ok)
        assertTrue(r.flows.single().hasButton)
        assertEquals(Trigger.GearChange(Gear.P), r.flows.single().triggers.first())
    }

    @Test fun placesAndGearConditions() {
        val r = AutomationCodec.decode("""{"name":"x","triggers":[{"type":"geofence","place":"home","event":"exit"},
            {"type":"geofence","place":{"lat":41.1,"lon":28.7,"radiusM":10,"name":"Depo"}}],
            "conditions":[{"type":"gear","in":["p","N"]},{"type":"time_range","from":"22:00","to":"06:30"}],
            "actions":[{"type":"navigate","place":"work"}]}""", ::id)
        assertTrue(r.errors.toString(), r.ok)
        val f = r.flows.single()
        assertEquals(Trigger.Geofence(PlaceSpec(PlaceSpec.HOME), enter = false), f.triggers[0])
        assertEquals(50, (f.triggers[1] as Trigger.Geofence).place.radiusM)  // sınıra çekildi
        assertEquals(Condition.GearIn(setOf(Gear.P, Gear.N)), f.conditions[0])
        assertEquals(Condition.TimeRange(22 * 60, 6 * 60 + 30), f.conditions[1])
    }

    @Test fun miniJsonEscapesAndNumbers() {
        val v = mapOf("s" to "a\"b\\c\nd ş", "n" to 1.5, "i" to 3L, "l" to listOf(1, 2), "z" to null)
        assertEquals(v.toString(), (MiniJson.parse(MiniJson.write(v)) as Map<*, *>).let {
            mapOf("s" to it["s"], "n" to it["n"], "i" to it["i"], "l" to (it["l"] as List<*>).map { x -> (x as Number).toInt() }, "z" to it["z"])
        }.toString())
        assertEquals("ü", MiniJson.parse("\"\\u00fc\""))
    }

    @Test fun promptKitContainsSchemaAndRequest() {
        val kit = AutomationPromptKit.build("Eve gelince garaj")
        assertTrue(kit.contains("\"schema\":\"bivaydi.automation\""))
        assertTrue(kit.contains("Eve gelince garaj"))
        // Kitteki örnek de geçerli JSON olmalı.
        val example = kit.lines().last { it.startsWith("{\"schema\"") }
        assertTrue(AutomationCodec.decode(example).ok)
    }

    @Test fun logKeepsLast100() {
        var l = emptyList<RunRecord>()
        repeat(130) { l = AutomationLog.append(l, RunRecord(it.toLong(), "f", "Akış", "düğme", true, listOf("ok"))) }
        assertEquals(100, l.size)
        assertEquals(129L, l.first().timeMs)
        assertEquals(l, AutomationLog.decode(AutomationLog.encode(l)))
    }
}
