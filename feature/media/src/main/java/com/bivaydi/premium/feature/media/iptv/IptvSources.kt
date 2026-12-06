package com.bivaydi.premium.feature.media.iptv

/**
 * Ücretsiz, herkese açık kanal listeleri. Yalnız yayıncıların kendi (resmî) ücretsiz yayınlarını derleyen bakımlı
 * listeler kullanılır; ücretli kanal / izinsiz yeniden yayın içeren listeler eklenmez.
 *
 * Sıra önemlidir: önce gelen listenin kanalları önce gelir, sonrakilerden aynı adlı kanalların adresleri yedek olarak
 * eklenir (yedeklerin sırası sonra kanal denetçisinin sonucuna göre düzenlenir: çalışan önce).
 */
data class IptvSource(
    val url: String,
    /** Kayıt ülke taşımıyorsa kategori için varsayılan ülke (ör. tr.m3u → "tr"). */
    val defaultCountry: String? = null,
    /** Bu listeden hangi kayıtlar alınır (ör. haber listesinden yalnız TR/İngilizce). */
    val accept: (M3uEntry) -> Boolean = { true },
    /** Kabul edilen kayda uygulanan dönüşüm (ör. Free-TV'nin ülke grubunu ülke koduna çevirme). */
    val transform: (M3uEntry) -> M3uEntry = { it },
    /** false ise liste alınamazsa yenileme başarısız sayılmaz (ikincil kaynak). */
    val required: Boolean = false,
)

object IptvSources {
    /** iptv-org (https://github.com/iptv-org/iptv): herkese açık yayın adresleri, ülke / dil / kategori listeleri. */
    const val TR_COUNTRY = "https://iptv-org.github.io/iptv/countries/tr.m3u"
    const val TR_LANGUAGE = "https://iptv-org.github.io/iptv/languages/tur.m3u"
    const val NEWS = "https://iptv-org.github.io/iptv/categories/news.m3u"

    /**
     * Free-TV/IPTV (https://github.com/Free-TV/IPTV): yalnız ücretsiz (free-to-air) kanalları, yayıncının resmî
     * adresleriyle derleyen, elle bakımı yapılan liste. group-title = ülke adı ("Turkey"…); adlarda Ⓖ = bölge engelli,
     * Ⓨ = YouTube (oynatılamaz, atlanır), Ⓢ = SD.
     */
    const val FREE_TV = "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8"

    /** Haber listesinden alınan ülkeler (iptv-org tvg-id soneki): Türkiye + İngilizce yayın yapan başlıcalar. */
    private val NEWS_COUNTRIES = setOf("tr", "cy", "us", "uk", "gb", "ie", "ca", "au", "int")

    /** Yalnız Latin + Türkçe harfler (Kiril/Arap/… alfabeli adlar haber listesinden alınmaz). */
    private val LATIN_NAME = Regex("^[\\u0000-\\u024F\\u2000-\\u206F]+$")

    fun newsFilter(e: M3uEntry): Boolean {
        val c = IptvCatalog.countryOf(e)
        return c != null && c in NEWS_COUNTRIES && LATIN_NAME.matches(e.rawName)
    }

    // ---- Free-TV ----

    /** Free-TV ülke grubu (katlanmış) → ülke kodu. Türkiye grubunun tamamı alınır. */
    private val FREE_TV_TR_GROUPS = setOf("turkey", "turkiye", "northern cyprus", "kktc")

    /** Uluslararası haber için bakılan Free-TV grupları (katlanmış) → ülke kodu. */
    private val FREE_TV_NEWS_GROUPS = mapOf(
        "international" to "int", "united kingdom" to "uk", "uk" to "uk", "usa" to "us", "united states" to "us",
        "ireland" to "ie", "canada" to "ca", "australia" to "au", "germany" to "de", "france" to "fr", "qatar" to "qa",
        "cyprus" to "cy",
    )

    /** Yalnız Türkçe/İngilizce yayın yapan bilinen haber kanalları ya da adında "news"/"haber" geçenler. */
    private val NEWS_BRANDS = listOf(
        "news", "haber", "euronews", "france 24", "dw", "al jazeera", "bloomberg", "cnbc", "trt world", "sky news",
    )
    /** Haber markası olsa da İngilizce/Türkçe olmayan yayınlar. */
    private val NON_EN_TR = listOf(
        "francais", "french", "espanol", "spanish", "arabic", "arabi", "deutsch", "german", "russian", "persian",
        "portugues", "italiano", "hindi", "urdu", "chinese",
    )

    private val CIRCLED = Regex("[\\u24B6-\\u24E9]")

    private fun freeTvGroup(e: M3uEntry): String? = e.groups.firstOrNull()?.let { IptvCatalog.fold(it.trim()) }

    /** Katlanmış ad; aksanlar da atılır ("Español" → "espanol", "Français" → "francais"). */
    private fun foldedName(e: M3uEntry) =
        java.text.Normalizer.normalize(IptvCatalog.fold(e.rawName.replace(CIRCLED, " ")), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")

    private fun isYoutubeLike(e: M3uEntry) = 'Ⓨ' in e.rawName || IptvCatalog.isUnplayableUrl(e.url)

    fun freeTvFilter(e: M3uEntry): Boolean {
        if (isYoutubeLike(e)) return false
        val g = freeTvGroup(e) ?: return false
        if (g in FREE_TV_TR_GROUPS) return true
        if (g !in FREE_TV_NEWS_GROUPS) return false
        val nameNoMarks = e.rawName.replace(CIRCLED, "")
        if (!LATIN_NAME.matches(nameNoMarks)) return false
        val n = " " + foldedName(e).replace(Regex("[^a-z0-9]+"), " ").trim() + " "
        if (NON_EN_TR.any { " $it " in n }) return false
        return NEWS_BRANDS.any { " $it " in n }
    }

    /**
     * Free-TV kaydını iptv-org biçimine yaklaştırır: Ⓖ → "[Geo-blocked]" etiketi (adres sona alınır), diğer işaretler
     * atılır; ülke grubu ülke koduna çevrilir ve grup silinir (grup tür değil ülke olduğu için kategoriyi bozmasın);
     * uluslararası haber kayıtlarına "News" grubu verilir.
     */
    fun freeTvTransform(e: M3uEntry): M3uEntry {
        val geo = 'Ⓖ' in e.rawName
        val name = e.rawName.replace(CIRCLED, " ").replace(Regex("\\s+"), " ").trim() + if (geo) " [Geo-blocked]" else ""
        val g = freeTvGroup(e)
        val isTr = g != null && g in FREE_TV_TR_GROUPS
        val country = when {
            isTr -> if (g == "northern cyprus" || g == "kktc") "cy" else "tr"
            else -> g?.let { FREE_TV_NEWS_GROUPS[it] } ?: e.country
        }
        return e.copy(rawName = name, country = country, groups = if (isTr) emptyList() else listOf("News"))
    }

    val DEFAULT: List<IptvSource> = listOf(
        IptvSource(TR_COUNTRY, defaultCountry = "tr", required = true),
        IptvSource(FREE_TV, accept = ::freeTvFilter, transform = ::freeTvTransform),
        IptvSource(TR_LANGUAGE, defaultCountry = null),
        IptvSource(NEWS, accept = ::newsFilter),
    )
}
