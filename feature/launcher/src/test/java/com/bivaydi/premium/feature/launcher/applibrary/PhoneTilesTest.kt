package com.bivaydi.premium.feature.launcher.applibrary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneTilesTest {
    private fun app(pkg: String) = AppEntry(pkg, "", pkg)

    @Test
    fun tilesAreInternalTargets() {
        val t = PhoneTiles.tiles()
        assertEquals(listOf("Telefon", "Rehber"), t.map { it.label })
        assertTrue(t.all { it.isWeb && PhoneTiles.isPhoneTile(it.webTarget) })
    }

    @Test
    fun prependedToVehicleGroup() {
        val groups = listOf(
            CategoryGroup(LibraryCategory.SUGGESTIONS, listOf(app("a"))),
            CategoryGroup(LibraryCategory.VEHICLE, listOf(app("com.byd.car"))),
        )
        val out = PhoneTiles.decorate(groups, emptySet())
        assertEquals(2, out.size)
        assertEquals(listOf(PhoneTiles.PHONE, PhoneTiles.CONTACTS, "com.byd.car"), out[1].apps.map { it.packageName })
    }

    @Test
    fun createsVehicleGroupAfterInternetAndRespectsHidden() {
        val groups = listOf(
            CategoryGroup(LibraryCategory.SUGGESTIONS, listOf(app("a"))),
            CategoryGroup(LibraryCategory.INTERNET, listOf(app("b"))),
            CategoryGroup(LibraryCategory.OTHER, listOf(app("c"))),
        )
        val out = PhoneTiles.decorate(groups, setOf(PhoneTiles.CONTACTS))
        assertEquals(listOf(LibraryCategory.SUGGESTIONS, LibraryCategory.INTERNET, LibraryCategory.VEHICLE, LibraryCategory.OTHER), out.map { it.category })
        assertEquals(listOf(PhoneTiles.PHONE), out[2].apps.map { it.packageName })
        assertEquals(groups, PhoneTiles.decorate(groups, setOf(PhoneTiles.PHONE, PhoneTiles.CONTACTS)))
    }
}
