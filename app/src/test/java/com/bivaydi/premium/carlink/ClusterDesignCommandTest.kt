package com.bivaydi.premium.carlink

import com.bivaydi.premium.feature.launcher.studio.KadranPrompts
import com.bivaydi.premium.feature.launcher.studio.KadranValidator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** CarLink `cluster_design`: telefondan yalnız doğrulanmış kadran tasarımı alınır. */
class ClusterDesignCommandTest {
    private val limits = UiLimits(appearances = 3, clusterDesigns = 12, launcherStyles = 5)

    private fun cmd(args: String) = """{"commands":[{"id":"k1","type":"cluster_design","args":$args}]}"""

    @Test fun gecerliTasarimKabulEdilir() {
        val r = CommandParser.parse(cmd("""{"design":${KadranPrompts.EXAMPLE_MINIMAL},"name":"Akşam","activate":true}"""), limits)
        val c = r.commands.single() as CarLinkCommand.ClusterDesignImport
        assertEquals("Akşam", c.name)
        assertTrue(c.activate)
        assertTrue(KadranValidator.parse(c.json).ok)
        assertEquals("cluster_design", c.type)
    }

    @Test fun gecersizTasarimVeArgumanlarReddedilir() {
        val bad = CommandParser.parse(cmd("""{"design":{"format":"bivaydi-kadran","version":1,"name":"A","elements":[]}}"""), limits)
        assertTrue(bad.commands.isEmpty())
        assertTrue(bad.rejected.single().reason.contains("tasarım geçersiz"))
        assertFalse(CommandParser.parse(cmd("""{"design":"metin"}"""), limits).rejected.isEmpty())
        assertTrue(CommandParser.parse(cmd("""{"design":${KadranPrompts.EXAMPLE_MINIMAL},"install":true}"""), limits)
            .rejected.single().reason.contains("bilinmeyen anahtar"))
        assertTrue(CommandParser.parse(cmd("""{"design":${KadranPrompts.EXAMPLE_MINIMAL},"activate":"evet"}"""), limits)
            .rejected.single().reason.contains("activate"))
    }

    @Test fun argumanNesnesiDogrudan() {
        val any = ClusterDesignArgs.parse("x", JSONObject().put("design", JSONObject(KadranPrompts.EXAMPLE_MAP)))
        assertTrue(any is CarLinkCommand.ClusterDesignImport)
        assertFalse((any as CarLinkCommand.ClusterDesignImport).activate)
    }
}
