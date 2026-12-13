package com.bivaydi.premium.feature.launcher.widgets

/** Son kullanılan uygulamaların kaynağı (panelde açıklama olarak gösterilir). */
enum class RecentSource {
    /** Android kullanım istatistikleri (Kullanım erişimi verilmiş). */
    SYSTEM,
    /** Yalnız bivaydi'den açılanlar (Uygulama Arşivi / widget / alt çubuk sayacı). */
    OWN,
}

/** Saf sıralama (birim testli). */
object RecentAppsRanking {
    const val LIMIT = 8

    /**
     * (paket, son kullanım ms) çiftlerinden en yeniden eskiye, yinelenmesiz, yalnız başlatılabilir ([launchable]) ve
     * [exclude] dışındaki paketler. Zamanı 0 ya da negatif olanlar (hiç kullanılmamış) atlanır.
     */
    fun rank(
        usage: List<Pair<String, Long>>,
        launchable: Set<String>,
        exclude: Set<String>,
        limit: Int = LIMIT,
    ): List<String> = usage.asSequence()
        .filter { (pkg, t) -> t > 0 && pkg in launchable && pkg !in exclude }
        .sortedByDescending { it.second }
        .map { it.first }
        .distinct()
        .take(limit)
        .toList()
}
