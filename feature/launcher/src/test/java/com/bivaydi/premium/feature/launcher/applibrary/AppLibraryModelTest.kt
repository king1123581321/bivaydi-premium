package com.bivaydi.premium.feature.launcher.applibrary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLibraryModelTest {

    private fun app(
        pkg: String, label: String, cat: Int = AppCategorizer.CATEGORY_UNDEFINED, installed: Long = 0L, system: Boolean = false,
    ) = AppEntry(pkg, "$pkg.Main", label, cat, installed, system)

    // ---------------------------------------------------------------- arama

    @Test
    fun normalizeIsTurkishAwareAndIgnoresDiacritics() {
        assertEquals("istanbul", SearchText.normalize("İSTANBUL"))
        assertEquals("isik", SearchText.normalize("IŞIK"))
        assertEquals("cagri sogus", SearchText.normalize("  Çağrı   Söğüş "))
        assertEquals("uretkenlik", SearchText.normalize("Üretkenlik"))
    }

    @Test
    fun matchRankPrefersPrefixThenWordThenContains() {
        assertEquals(0, SearchText.matchRank("Müzik", "muz"))
        assertEquals(1, SearchText.matchRank("YouTube Music", "mus"))
        assertEquals(2, SearchText.matchRank("Spotify", "tif"))
        assertNull(SearchText.matchRank("Spotify", "xyz"))
    }

    @Test
    fun filterMatchesWithoutTurkishLettersAndOrdersByRank() {
        val apps = listOf(app("a", "Haritalar"), app("b", "Şarj İstasyonları"), app("c", "Basarj"), app("d", "Takvim"))
        val r = SearchText.filter(apps, "sarj").map { it.label }
        assertEquals(listOf("Şarj İstasyonları", "Basarj"), r)
        assertEquals(4, SearchText.filter(apps, "  ").size)
    }

    // ---------------------------------------------------------------- alfabe

    @Test
    fun sectionsUseTurkishLettersAndHashLast() {
        val apps = listOf(app("1", "Zoom"), app("2", "çiçek"), app("3", "9GAG"), app("4", "ileri"), app("5", "Chrome"))
        val sections = Alphabet.sections(apps).map { it.first }
        assertEquals(listOf("C", "Ç", "İ", "Z", "#"), sections)
    }

    // ---------------------------------------------------------------- kategori

    @Test
    fun vehicleHeuristicsWinOverDeclaredCategory() {
        assertEquals(LibraryCategory.VEHICLE, AppCategorizer.categorize(app("com.byd.music", "Müzik", AppCategorizer.CATEGORY_AUDIO)))
        assertEquals(LibraryCategory.VEHICLE, AppCategorizer.categorize(app("com.shihab.diplay", "DiPlay")))
        assertEquals(LibraryCategory.VEHICLE, AppCategorizer.categorize(app("app.example.obd", "OverDrive")))
    }

    @Test
    fun declaredAndroidCategoriesMapToTurkishGroups() {
        assertEquals(LibraryCategory.GAMES, AppCategorizer.categorize(app("x.y", "Bir Oyun", AppCategorizer.CATEGORY_GAME)))
        assertEquals(LibraryCategory.NAVIGATION, AppCategorizer.categorize(app("x.y", "Y", AppCategorizer.CATEGORY_MAPS)))
        assertEquals(LibraryCategory.PRODUCTIVITY, AppCategorizer.categorize(app("x.y", "Y", AppCategorizer.CATEGORY_PRODUCTIVITY)))
        assertEquals("Navigasyon & Seyahat", LibraryCategory.NAVIGATION.title)
    }

    @Test
    fun packageHintsFillUndefinedCategories() {
        assertEquals(LibraryCategory.UTILITIES, AppCategorizer.categorize(app("com.android.settings", "Ayarlar", system = true)))
        assertEquals(LibraryCategory.AUDIO, AppCategorizer.categorize(app("com.spotify.music", "Spotify")))
        assertEquals(LibraryCategory.SOCIAL, AppCategorizer.categorize(app("com.whatsapp", "WhatsApp")))
        assertEquals(LibraryCategory.SOCIAL, AppCategorizer.categorize(app("com.turkcell.bip", "BiP")))
        assertEquals(LibraryCategory.NAVIGATION, AppCategorizer.categorize(app("com.waze", "Waze")))
        assertEquals(LibraryCategory.PRODUCTIVITY, AppCategorizer.categorize(app("com.google.android.gm", "Gmail")))
        assertEquals(LibraryCategory.IMAGE, AppCategorizer.categorize(app("com.vendor.cam", "Kamera")))
        // "navi" kısa ipucu yalnız paket parçasıyla eşleşir (ör. "navigator" içinde değil)
        assertEquals(LibraryCategory.OTHER, AppCategorizer.categorize(app("org.navigatorx.tool", "Tool")))
        assertEquals(LibraryCategory.UTILITIES, AppCategorizer.categorize(app("com.vendor.unknown", "Bilinmez", system = true)))
    }

    // ---------------------------------------------------------------- başlatma puanı

    @Test
    fun scoreHalvesEveryHalfLife() {
        val s = LaunchScore(4.0, 0L)
        assertEquals(2.0, LaunchRanking.decayed(s, LaunchRanking.HALF_LIFE_MS), 1e-9)
        assertEquals(4.0, LaunchRanking.decayed(s, -5L), 1e-9)
    }

    @Test
    fun bumpAddsOneToDecayedScore() {
        val b = LaunchRanking.bump(LaunchScore(2.0, 0L), LaunchRanking.HALF_LIFE_MS)
        assertEquals(2.0, b.score, 1e-9)
        assertEquals(LaunchRanking.HALF_LIFE_MS, b.lastMs)
        assertEquals(1.0, LaunchRanking.bump(null, 10L).score, 1e-9)
    }

    @Test
    fun encodeDecodeRoundTripAndRejectsGarbage() {
        val s = LaunchScore(3.25, 1_700_000_000_000L)
        assertEquals(s, LaunchRanking.decode(LaunchRanking.encode(s)))
        assertNull(LaunchRanking.decode("abc"))
        assertNull(LaunchRanking.decode("1.0;x"))
        assertNull(LaunchRanking.decode("-1;5"))
        assertNull(LaunchRanking.decode(null))
    }

    @Test
    fun suggestionsRankRecentHeavyUseAndRespectHiddenAndInstalled() {
        val now = 100L * LaunchRanking.HALF_LIFE_MS
        val stats = mapOf(
            "old" to LaunchScore(50.0, now - 10 * LaunchRanking.HALF_LIFE_MS), // ≈0.05
            "fresh" to LaunchScore(3.0, now),
            "mid" to LaunchScore(4.0, now - LaunchRanking.HALF_LIFE_MS), // 2.0
            "gone" to LaunchScore(9.0, now),
            "hidden" to LaunchScore(9.0, now),
        )
        val r = LaunchRanking.suggestions(stats, setOf("old", "fresh", "mid", "hidden"), setOf("hidden"), now, limit = 10)
        assertEquals(listOf("fresh", "mid", "old"), r)
        assertEquals(listOf("fresh"), LaunchRanking.suggestions(stats, setOf("fresh", "mid"), emptySet(), now, limit = 1))
    }

    // ---------------------------------------------------------------- arşiv

    @Test
    fun buildOrdersCategoriesAndHidesEmpty() {
        val now = 1_000L
        val apps = listOf(
            app("com.byd.ac", "Klima", system = true, installed = 1),
            app("com.spotify.music", "Spotify", installed = 500),
            app("com.waze", "Waze", installed = 900),
            app("com.android.settings", "Ayarlar", system = true, installed = 1),
        )
        val groups = AppLibraryBuilder.build(apps, mapOf("com.waze" to LaunchScore(1.0, now)), emptySet(), now)
        assertEquals(
            listOf(
                LibraryCategory.SUGGESTIONS, LibraryCategory.RECENT, LibraryCategory.VEHICLE,
                LibraryCategory.NAVIGATION, LibraryCategory.AUDIO, LibraryCategory.UTILITIES,
            ),
            groups.map { it.category },
        )
        assertEquals(listOf("Waze", "Spotify"), groups.first { it.category == LibraryCategory.RECENT }.apps.map { it.label })
        assertTrue(AppLibraryBuilder.build(emptyList(), emptyMap(), emptySet(), now).isEmpty())
    }

    @Test
    fun noSuggestionsOrRecentWhenNoHistoryAndOnlySystemApps() {
        val groups = AppLibraryBuilder.build(listOf(app("com.android.settings", "Ayarlar", system = true, installed = 5)), emptyMap(), emptySet(), 10L)
        assertEquals(listOf(LibraryCategory.UTILITIES), groups.map { it.category })
    }

    @Test
    fun appsInsideCategorySortedByUsageThenName() {
        val now = 10L
        val apps = listOf(app("a.music", "Zeta Müzik"), app("b.music", "Alfa Müzik"), app("c.music", "Beta Müzik"))
        val g = AppLibraryBuilder.build(apps, mapOf("a.music" to LaunchScore(2.0, now)), setOf("a.music"), now)
        assertFalse(g.any { it.category == LibraryCategory.SUGGESTIONS })
        assertEquals(listOf("Zeta Müzik", "Alfa Müzik", "Beta Müzik"), g.first { it.category == LibraryCategory.AUDIO }.apps.map { it.label })
    }

    // ---------------------------------------------------------------- kart ve rozet

    @Test
    fun cardSplitThreeLargePlusClusterOfFour() {
        val apps = (1..9).map { app("p$it", "A$it") }
        val (large, mini) = CardLayout.split(apps)
        assertEquals(3, large.size)
        assertEquals(listOf("p4", "p5", "p6", "p7"), mini.map { it.packageName })
        val (four, none) = CardLayout.split(apps.take(4))
        assertEquals(4, four.size)
        assertTrue(none.isEmpty())
    }

    @Test
    fun badgeTextCapsAt99() {
        assertNull(BadgeText.format(0))
        assertEquals("7", BadgeText.format(7))
        assertEquals("99", BadgeText.format(99))
        assertEquals("99+", BadgeText.format(598))
    }
}
