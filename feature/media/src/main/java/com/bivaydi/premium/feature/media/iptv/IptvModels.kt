package com.bivaydi.premium.feature.media.iptv

/** Türkçe kanal kategorileri; sıra = liste ve çip sırası. */
enum class IptvCategory(val label: String) {
    ULUSAL("Ulusal"),
    HABER("Haber"),
    SPOR("Spor"),
    BELGESEL("Belgesel"),
    COCUK("Çocuk"),
    MUZIK("Müzik"),
    DINI("Dini"),
    YEREL("Yerel"),
    DIGER("Diğer"),
}

/**
 * Bir kanalın tek akış adresi. [userAgent]/[referrer] M3U'daki `#EXTVLCOPT` (ya da `url|User-Agent=…`) satırlarından gelir.
 * [geoBlocked]/[notAlwaysOn] iptv-org ad etiketlerinden ("[Geo-blocked]", "[Not 24/7]"); bu adresler sona alınır.
 */
data class IptvStream(
    val url: String,
    val userAgent: String? = null,
    val referrer: String? = null,
    val geoBlocked: Boolean = false,
    val notAlwaysOn: Boolean = false,
)

/** M3U'daki tek satır çifti (#EXTINF + adres); birleştirmeden önceki ham kayıt. */
data class M3uEntry(
    /** Etiketler dahil ham ad, ör. "TRT 1 (1080p) [Geo-blocked]". */
    val rawName: String,
    val url: String,
    val tvgId: String? = null,
    val tvgName: String? = null,
    val logo: String? = null,
    val groups: List<String> = emptyList(),
    val country: String? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
)

/**
 * Birleştirilmiş kanal: aynı ada sahip kayıtlar tek kanal olur, adresleri sırayla yedek olarak denenir.
 * [id] = katlanmış ad anahtarı (yenilemeler arasında kararlı → son kanal / favoriler / ölü işareti bununla tutulur).
 */
data class IptvChannel(
    val id: String,
    val name: String,
    val streams: List<IptvStream>,
    val logo: String? = null,
    val groups: List<String> = emptyList(),
    val country: String? = null,
    val tvgId: String? = null,
    val category: IptvCategory = IptvCategory.DIGER,
)
