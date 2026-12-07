package com.bivaydi.premium.feature.media.vod

/**
 * Türk dizi ve filmlerini hak sahiplerinin kendisi ücretsiz yayınladığı resmî platformlar. İçerik bizim katalogda
 * listelenmez; kutucuk uygulama içi tarayıcıda platformun kendi sitesini açar (sürüş kuralı orada da geçerli: video yalnız P'de).
 * Korsan / izinsiz yayın siteleri bu listeye eklenmez.
 */
object FreePlatforms {
    data class Platform(val name: String, val url: String, val note: String, val color: Long)

    val ALL: List<Platform> = listOf(
        Platform("tabii", "https://www.tabii.com/", "TRT dizileri ve filmleri · ücretsiz", 0xFF1F6FEB),
        Platform("puhutv", "https://puhutv.com/", "Diziler, filmler · ücretsiz (reklamlı)", 0xFF7A2BE2),
        Platform("Kanal D", "https://www.kanald.com.tr/", "Dizilerin tüm bölümleri", 0xFFD92B2B),
        Platform("Show TV", "https://www.showtv.com.tr/", "Dizilerin tüm bölümleri", 0xFFE0661A),
        Platform("atv", "https://www.atv.com.tr/", "Dizilerin tüm bölümleri", 0xFF0E8A5F),
        Platform("Star TV", "https://www.startv.com.tr/", "Dizilerin tüm bölümleri", 0xFFC9A227),
        Platform("NOW", "https://www.nowtv.com.tr/", "Dizilerin tüm bölümleri", 0xFF2D7DD2),
        Platform("TV8", "https://www.tv8.com.tr/", "Programlar ve diziler", 0xFF3A3F47),
        Platform("Kanal 7", "https://www.kanal7.com/", "Dizilerin tüm bölümleri", 0xFF8C1C3A),
    )
}
