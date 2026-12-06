package com.bivaydi.premium.feature.media.iptv

/**
 * Ücretsiz, herkese açık iptv-org listeleri (https://github.com/iptv-org/iptv). Sıra önemlidir: önce gelen listenin
 * kanalları önce gelir, sonrakilerden aynı adlı kanalların adresleri yedek olarak eklenir.
 */
data class IptvSource(
    val url: String,
    /** Kayıt ülke taşımıyorsa kategori için varsayılan ülke (ör. tr.m3u → "tr"). */
    val defaultCountry: String? = null,
    /** Bu listeden hangi kayıtlar alınır (ör. haber listesinden yalnız TR/İngilizce). */
    val accept: (M3uEntry) -> Boolean = { true },
    /** false ise liste alınamazsa yenileme başarısız sayılmaz (ikincil kaynak). */
    val required: Boolean = false,
)

object IptvSources {
    const val TR_COUNTRY = "https://iptv-org.github.io/iptv/countries/tr.m3u"
    const val TR_LANGUAGE = "https://iptv-org.github.io/iptv/languages/tur.m3u"
    const val NEWS = "https://iptv-org.github.io/iptv/categories/news.m3u"

    /** Haber listesinden alınan ülkeler (iptv-org tvg-id soneki): Türkiye + İngilizce yayın yapan başlıcalar. */
    private val NEWS_COUNTRIES = setOf("tr", "cy", "us", "uk", "gb", "ie", "ca", "au", "int")

    /** Yalnız Latin + Türkçe harfler (Kiril/Arap/… alfabeli adlar haber listesinden alınmaz). */
    private val LATIN_NAME = Regex("^[\\u0000-\\u024F\\u2000-\\u206F]+$")

    fun newsFilter(e: M3uEntry): Boolean {
        val c = IptvCatalog.countryOf(e)
        return c != null && c in NEWS_COUNTRIES && LATIN_NAME.matches(e.rawName)
    }

    val DEFAULT: List<IptvSource> = listOf(
        IptvSource(TR_COUNTRY, defaultCountry = "tr", required = true),
        IptvSource(TR_LANGUAGE, defaultCountry = null),
        IptvSource(NEWS, accept = ::newsFilter),
    )
}
