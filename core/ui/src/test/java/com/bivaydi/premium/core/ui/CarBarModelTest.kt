package com.bivaydi.premium.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarBarModelTest {

    // ---------------------------------------------------------------- gruplar / öğeler / tasarımlar

    @Test fun everyGroupHasItemsAndEveryItemOneGroup() {
        CarBarGroup.entries.forEach { assertTrue("${it.id} boş", it.items.isNotEmpty()) }
        assertEquals(CarBarItem.entries.size, CarBarGroup.entries.sumOf { it.items.size })
        assertEquals(CarBarGroup.entries.size, CarBarGroup.entries.map { it.id }.toSet().size)
        assertEquals(CarBarItem.entries.size, CarBarItem.entries.map { it.id }.toSet().size)
    }

    @Test fun climateItemsOnlyOpenClimateScreen() {
        val climate = CarBarGroup.CLIMATE.items
        assertEquals(listOf(CarBarItem.CLIMATE_LOWER, CarBarItem.CLIMATE_TEMP, CarBarItem.CLIMATE_RAISE), climate)
        assertTrue(climate.all { it.opensClimate })
        assertTrue(CarBarItem.entries.filter { it.group != CarBarGroup.CLIMATE }.none { it.opensClimate })
    }

    @Test fun sevenStylesWithUniqueStableIds() {
        assertEquals(7, CarBarStyle.entries.size)
        assertEquals(7, CarBarStyle.entries.map { it.id }.toSet().size)
        CarBarStyle.entries.forEach { assertEquals(it, CarBarStyle.fromId(it.id)) }
        assertEquals(CarBarStyle.Default, CarBarStyle.fromId("nope"))
        assertEquals(CarBarStyle.Default, CarBarStyle.fromId(null))
        // Yalnız "Yüzen Adacıklar" ayrı cam adacık; yalnız "Minimal Metin" simgesiz.
        assertEquals(listOf(CarBarStyle.ISLANDS), CarBarStyle.entries.filter { it.island })
        assertEquals(listOf(CarBarStyle.MINIMAL_TEXT), CarBarStyle.entries.filter { it.textOnly })
    }

    @Test fun everyItemTouchTargetIsAtLeast64InEveryStyleAndDensity() {
        for (style in CarBarStyle.entries) for (dense in listOf(false, true)) for (item in CarBarItem.entries) {
            assertTrue("$style $item dense=$dense", CarBarLayout.itemWidth(item, style, dense) >= CarBarLayout.MIN_TARGET)
        }
        for (dense in listOf(false, true)) for (item in CarBarItem.entries) {
            assertTrue(CarBarLayout.itemWidth(item, CarBarStyle.BIG_TOUCH, dense) >= CarBarLayout.BIG_TARGET)
        }
    }

    @Test fun textOnlyWidthGrowsWithLabel() {
        val short = CarBarLayout.itemWidth(CarBarItem.FAN, CarBarStyle.MINIMAL_TEXT, false)
        val long = CarBarLayout.itemWidth(CarBarItem.APP_LIBRARY, CarBarStyle.MINIMAL_TEXT, false)
        assertTrue(long > short)
        // ‹ › oklar yazı tasarımında da simge kalır: sabit genişlik.
        assertEquals(CarBarStyle.MINIMAL_TEXT.itemWidth, CarBarLayout.itemWidth(CarBarItem.CLIMATE_LOWER, CarBarStyle.MINIMAL_TEXT, false))
    }

    // ---------------------------------------------------------------- yapılandırma

    @Test fun defaultHasEveryGroupOnceVisible() {
        val c = CarBarConfig.Default
        assertTrue(c.enabled)
        assertTrue(c.showInCockpit)
        assertEquals(72, c.heightDp)
        assertEquals(CarBarGroup.entries.toSet(), c.entries.map { it.group }.toSet())
        assertEquals(CarBarGroup.entries.size, c.entries.size)
        assertTrue(c.entries.all { it.visible })
    }

    @Test fun encodeDecodeRoundTrip() {
        val c = CarBarConfig.Default
            .withStyle(CarBarGroup.MEDIA, CarBarStyle.NEON_EDGE)
            .withVisible(CarBarGroup.APPS, false)
            .move(CarBarGroup.MEDIA, -2)
            .withHeight(84)
            .copy(showInCockpit = false, enabled = false)
        assertEquals(c, CarBarConfig.decode(c.encode()))
        CarBarStyle.entries.forEach { s ->
            val x = CarBarConfig.Default.withStyleForAll(s)
            assertEquals(x, CarBarConfig.decode(x.encode()))
        }
    }

    @Test fun decodeEmptyOrGarbageGivesDefault() {
        assertEquals(CarBarConfig.Default, CarBarConfig.decode(null))
        assertEquals(CarBarConfig.Default, CarBarConfig.decode(""))
        assertEquals(CarBarConfig.Default, CarBarConfig.decode("çöp"))
    }

    @Test fun decodeIsTolerant() {
        val c = CarBarConfig.decode("v=9;on=1;h=70;ck=0;g=media:0:neon,media:1:mono,ghost:1:strip,nav:1:wat,apps")
        // yinelenen grup ilk hâliyle; bilinmeyen grup atlanır; bilinmeyen tasarım → varsayılan; eksik alan → görünür + varsayılan
        assertEquals(CarBarGroup.MEDIA, c.entries[0].group)
        assertFalse(c.entries[0].visible)
        assertEquals(CarBarStyle.NEON_EDGE, c.entries[0].style)
        assertEquals(CarBarGroup.NAV, c.entries[1].group)
        assertEquals(CarBarStyle.Default, c.entries[1].style)
        assertEquals(CarBarGroup.APPS, c.entries[2].group)
        assertTrue(c.entries[2].visible)
        // eksik gruplar varsayılan sırayla sona eklenir
        assertEquals(listOf(CarBarGroup.CLIMATE, CarBarGroup.COMFORT), c.entries.drop(3).map { it.group })
        assertEquals(CarBarGroup.entries.size, c.entries.size)
        assertEquals(72, c.heightDp) // 70 → en yakın 72
        assertFalse(c.showInCockpit)
    }

    @Test fun moveStopsAtEnds() {
        val c = CarBarConfig.Default
        assertEquals(c, c.move(CarBarGroup.NAV, -1))
        assertEquals(c, c.move(CarBarGroup.APPS, 1))
        assertFalse(c.canMove(CarBarGroup.NAV, -1))
        assertTrue(c.canMove(CarBarGroup.NAV, 1))
        val moved = c.move(CarBarGroup.NAV, 1)
        assertEquals(listOf(CarBarGroup.CLIMATE, CarBarGroup.NAV), moved.entries.take(2).map { it.group })
        assertEquals(CarBarGroup.MEDIA, c.move(CarBarGroup.MEDIA, -10).entries.first().group)
    }

    @Test fun heightSnapsToAllowedValues() {
        assertEquals(64, CarBarLayout.snapHeight(10))
        assertEquals(64, CarBarLayout.snapHeight(67))
        assertEquals(72, CarBarLayout.snapHeight(69))
        assertEquals(84, CarBarLayout.snapHeight(79))
        assertEquals(84, CarBarLayout.snapHeight(400))
        assertEquals(64, CarBarConfig.Default.withHeight(60).heightDp)
    }

    @Test fun bigTouchRaisesBarTo72() {
        val low = CarBarConfig.Default.withHeight(64)
        assertEquals(64, CarBarLayout.effectiveHeight(low))
        assertEquals(72, CarBarLayout.effectiveHeight(low.withStyle(CarBarGroup.NAV, CarBarStyle.BIG_TOUCH)))
        // gizli grupta Büyük Dokunma çubuğu büyütmez
        assertEquals(64, CarBarLayout.effectiveHeight(low.withStyle(CarBarGroup.NAV, CarBarStyle.BIG_TOUCH).withVisible(CarBarGroup.NAV, false)))
        assertEquals(84, CarBarLayout.effectiveHeight(low.withHeight(84).withStyle(CarBarGroup.NAV, CarBarStyle.BIG_TOUCH)))
    }

    @Test fun islandInsetKeepsInnerTargetAt64() {
        CarBarLayout.Heights.forEach { h ->
            assertTrue(h - 2 * CarBarLayout.islandInset(h) >= CarBarLayout.MIN_TARGET)
        }
        assertEquals(0, CarBarLayout.islandInset(64))
        assertEquals(10, CarBarLayout.islandInset(84))
    }

    // ---------------------------------------------------------------- yerleşim planı

    @Test fun planFitsRoomyOnVeryWideScreen() {
        val plan = CarBarLayout.plan(CarBarConfig.Default, 1920)
        assertFalse(plan.dense)
        assertFalse(plan.scroll)
        assertEquals(CarBarLayout.EDGE, plan.edgeDp)
        assertTrue(plan.contentWidthDp <= 1920)
    }

    @Test fun plan1280LandscapeCompressesButDoesNotScroll() {
        // 1920×1080 ekran, yoğunluk 1.5 → 1280dp genişlik
        val plan = CarBarLayout.plan(CarBarConfig.Default, 1280)
        assertTrue(plan.dense)
        assertFalse(plan.scroll)
        assertTrue(plan.contentWidthDp <= 1280)
    }

    @Test fun planPortraitScrollsWhenNothingFits() {
        // 1080×1920 dikey, yoğunluk 1.5 → 720dp genişlik
        val plan = CarBarLayout.plan(CarBarConfig.Default, 720)
        assertTrue(plan.dense)
        assertTrue(plan.scroll)
        assertTrue(plan.contentWidthDp > 720)
        assertEquals(CarBarGroup.entries.size, plan.entries.size) // grup sessizce düşürülmez
    }

    @Test fun planWithFewGroupsFitsPortrait() {
        val c = CarBarConfig.Default
            .withVisible(CarBarGroup.MEDIA, false).withVisible(CarBarGroup.APPS, false).withVisible(CarBarGroup.COMFORT, false)
        val plan = CarBarLayout.plan(c, 720)
        assertFalse(plan.scroll)
        assertEquals(listOf(CarBarGroup.NAV, CarBarGroup.CLIMATE), plan.entries.map { it.group })
    }

    @Test fun planIsEmptyWhenAllGroupsHidden() {
        var c = CarBarConfig.Default
        CarBarGroup.entries.forEach { c = c.withVisible(it, false) }
        val plan = CarBarLayout.plan(c, 1280)
        assertTrue(plan.isEmpty)
        assertFalse(plan.scroll)
        assertEquals(0, c.barHeightDp(inCockpit = false))
    }

    @Test fun barHeightRespectsEnabledAndCockpit() {
        val c = CarBarConfig.Default
        assertEquals(72, c.barHeightDp(inCockpit = false))
        assertEquals(72, c.barHeightDp(inCockpit = true))
        assertEquals(0, c.copy(showInCockpit = false).barHeightDp(inCockpit = true))
        assertEquals(72, c.copy(showInCockpit = false).barHeightDp(inCockpit = false))
        assertEquals(0, c.copy(enabled = false).barHeightDp(inCockpit = false))
    }

    @Test fun groupWidthSumsItemsGapsAndPadding() {
        val dense = false
        val s = CarBarStyle.GRAPHITE_CLASSIC
        val expected = 4 * s.itemWidth + 3 * s.itemGap + 2 * s.groupPad
        assertEquals(expected, CarBarLayout.groupWidth(CarBarGroup.COMFORT, s, dense))
    }

    // ---------------------------------------------------------------- canlı değerler

    @Test fun temperatureReadoutNeverInventsValues() {
        assertNull(CarBarLive().temperatureReadout())
        assertEquals("12°" to "DIŞARI", CarBarLive(outsideTempC = 12).temperatureReadout())
        assertEquals("21°" to "KABİN", CarBarLive(cabinTempC = 21, outsideTempC = 12).temperatureReadout())
        assertEquals("-3°" to "DIŞARI", CarBarLive(outsideTempC = -3).temperatureReadout())
    }
}
