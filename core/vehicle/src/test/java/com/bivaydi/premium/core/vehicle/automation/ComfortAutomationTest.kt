package com.bivaydi.premium.core.vehicle.automation

import com.bivaydi.premium.core.vehicle.control.ComfortCommand
import com.bivaydi.premium.core.vehicle.control.SeatPos
import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComfortAutomationTest {
    private fun doc(action: String) = """{"name":"x","triggers":[{"type":"button"}],"actions":[$action]}"""

    @Test fun comfortActionOnlyWithMasterSwitch() {
        val a = """{"type":"comfort","command":"climate_temp","celsius":22}"""
        val off = AutomationCodec.decode(doc(a))
        assertFalse(off.ok)
        assertTrue(off.errors.joinToString().contains("Araç konfor kontrolleri"))
        val on = AutomationCodec.decode(doc(a), comfortEnabled = true)
        assertTrue(on.errors.toString(), on.ok)
        assertEquals(Action.Comfort(ComfortCommand.SetTemperature(22f)), on.flows.single().actions.single())
        assertTrue(AutomationSafety.isForbiddenActionType("comfort"))
        assertFalse(AutomationSafety.isForbiddenActionType("comfort", comfortEnabled = true))
    }

    @Test fun drivingDynamicsRejectedEvenWithMasterSwitch() {
        for (cmd in listOf("drive_mode", "regen", "steering_assist", "brake_feel", "gear_shift", "adas_lane", "can_write", "cruise_set")) {
            val r = AutomationCodec.decode(doc("""{"type":"comfort","command":"$cmd"}"""), comfortEnabled = true)
            assertFalse(cmd, r.ok)
            assertTrue("$cmd yasak işaretlenmeli: ${r.errors}", r.forbidden)
        }
        // Eski serbest tür adları ana anahtar açıkken de yasak (konfor yalnız "comfort" türüyle).
        for (t in listOf("climate_on", "unlock_doors", "drive_mode", "set_gear", "open_window", "can_write")) {
            val r = AutomationCodec.decode(doc("""{"type":"$t"}"""), comfortEnabled = true)
            assertFalse(t, r.ok)
            assertTrue(t, r.forbidden)
        }
    }

    @Test fun comfortActionRoundTrip() {
        val f = AutomationFlow(
            "c1", "Konfor", true, 60,
            triggers = listOf(Trigger.Bluetooth(false)),
            conditions = listOf(Condition.GearIn(setOf(Gear.P))),
            actions = listOf(
                Action.Comfort(ComfortCommand.DoorLock(true)),
                Action.Comfort(ComfortCommand.SeatHeat(SeatPos.DRIVER, 2)),
                Action.Comfort(ComfortCommand.AmbientLight(0x00FF88, null)),
            ),
        )
        val json = AutomationCodec.encodeFlow(f, pretty = false)
        assertTrue(json.contains("\"type\":\"comfort\""))
        val r = AutomationCodec.decode(json, comfortEnabled = true)
        assertTrue(r.errors.toString(), r.ok)
        assertEquals(f, r.flows.single())
    }

    @Test fun comfortTemplatesValidAndSafe() {
        val byKey = AutomationTemplates.comfort.associateBy { it.key }
        assertEquals(setOf("comfort_climate22", "comfort_lock_on_leave", "comfort_unlock_on_connect"), byKey.keys)
        for (t in AutomationTemplates.comfort) {
            val f = t.build("t")
            val r = AutomationCodec.decode(AutomationCodec.encodeFlow(f), comfortEnabled = true)
            assertTrue("${t.key}: ${r.errors}", r.ok)
            assertEquals(f, r.flows.single())
            // Ana anahtar kapalıyken içe aktarılamaz.
            assertFalse(AutomationCodec.decode(AutomationCodec.encodeFlow(f)).ok)
        }
        val unlock = byKey.getValue("comfort_unlock_on_connect").build("u")
        assertFalse("kilit açma şablonu varsayılan PASİF", unlock.enabled)
        assertTrue(unlock.conditions.contains(Condition.GearIn(setOf(Gear.P))))
        assertTrue(byKey.getValue("comfort_unlock_on_connect").subtitle.contains("uyurken"))
        val lock = byKey.getValue("comfort_lock_on_leave").build("l")
        assertTrue(lock.conditions.contains(Condition.GearIn(setOf(Gear.P))))
        assertEquals(Action.Comfort(ComfortCommand.DoorLock(true)), lock.actions.single())
        // Normal şablon listesinde konfor eylemi yok.
        assertTrue(AutomationTemplates.all.none { t -> t.build("x").actions.any { it is Action.Comfort } })
    }

    @Test fun promptKitMentionsComfortOnlyWhenEnabled() {
        assertFalse(AutomationPromptKit.build("x").contains("\"type\":\"comfort\""))
        val kit = AutomationPromptKit.build("x", comfortEnabled = true)
        assertTrue(kit.contains("\"type\":\"comfort\""))
        assertTrue(kit.contains("sürüş modu"))
    }
}
