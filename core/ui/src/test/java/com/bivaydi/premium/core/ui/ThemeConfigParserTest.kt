package com.bivaydi.premium.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeConfigParserTest {

    @Test
    fun nullOrBrokenJson_returnsDefaults() {
        assertEquals(ThemeConfig.Default, ThemeConfigParser.parse(null))
        assertEquals(ThemeConfig.Default, ThemeConfigParser.parse(""))
        assertEquals(ThemeConfig.Default, ThemeConfigParser.parse("{bozuk json"))
    }

    @Test
    fun parsesColorsAndClampsValues() {
        val cfg = ThemeConfigParser.parse(
            """{"background":"#000000","accent":"#80FF0000","cardAlpha":3.5,"cornerRadius":500}"""
        )
        assertEquals(0xFF000000L, cfg.backgroundArgb)
        assertEquals(0x80FF0000L, cfg.accentArgb)
        assertEquals(1f, cfg.cardAlpha, 0f)
        assertEquals(64, cfg.cornerRadiusDp)
        assertEquals(ThemeConfig.Default.successArgb, cfg.successArgb)
    }

    @Test
    fun invalidHex_fallsBack() {
        assertEquals(7L, ThemeConfigParser.parseHexColor("#GG0000", 7L))
        assertEquals(7L, ThemeConfigParser.parseHexColor("#12345", 7L))
        assertEquals(0xFF0A84FFL, ThemeConfigParser.parseHexColor("0a84ff", 7L))
    }

    @Test
    fun widgetsOrderAndUnknownIds() {
        val cfg = ThemeConfigParser.parse(
            """{"widgets":[
                {"id":"tpms","enabled":true,"order":0},
                {"id":"uydurma","enabled":true},
                {"id":"speed","enabled":true,"order":1},
                {"id":"battery","enabled":false,"order":2},
                {"id":"speed","enabled":false}
            ]}"""
        )
        assertEquals(listOf("tpms", "speed"), cfg.enabledWidgetIds)
        assertEquals(WidgetIds.ALL.toSet(), cfg.widgets.map { it.id }.toSet())
    }

    @Test
    fun overrideIsLayeredOnBase() {
        val base = """{"accent":"#0A84FF","cornerRadius":24,"widgets":[{"id":"speed","enabled":true}]}"""
        val cfg = ThemeConfigParser.parseWithOverride(base, """{"cornerRadius":12,"widgets":[{"id":"media","enabled":true,"order":0}]}""")
        assertEquals(12, cfg.cornerRadiusDp)
        assertEquals(0xFF0A84FFL, cfg.accentArgb)
        assertEquals(listOf("media"), cfg.enabledWidgetIds)
    }

    @Test
    fun brokenOverrideOrBase_fallsBackSafely() {
        val base = """{"cornerRadius":30}"""
        assertEquals(ThemeConfigParser.parse(base), ThemeConfigParser.parseWithOverride(base, "{bozuk"))
        assertEquals(ThemeConfigParser.parse(base), ThemeConfigParser.parseWithOverride(base, null))
        assertEquals(10, ThemeConfigParser.parseWithOverride("{bozuk", """{"cornerRadius":10}""").cornerRadiusDp)
        assertEquals(10, ThemeConfigParser.parseWithOverride(null, """{"cornerRadius":10}""").cornerRadiusDp)
    }
}
