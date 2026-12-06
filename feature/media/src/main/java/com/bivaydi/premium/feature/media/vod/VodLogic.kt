package com.bivaydi.premium.feature.media.vod

import com.bivaydi.premium.feature.media.iptv.IptvCatalog

/** Yıl aralığı süzgeci. */
enum class YearRange(val label: String, val from: Int, val to: Int) {
    Y2020("2020+", 2020, 9999),
    Y2010("2010'lar", 2010, 2019),
    Y2000("2000'ler", 2000, 2009),
    Y1980("1980–99", 1980, 1999),
    Y1950("1950–79", 1950, 1979),
    OLD("1950 öncesi", 0, 1949),
    ;

    fun contains(year: Int?) = year != null && year in from..to
}

/** Arama + süzgeçler (tür, yıl aralığı, puan ≥, tür: film/dizi). */
data class VodFilter(
    val query: String = "",
    val genre: VodGenre? = null,
    val years: YearRange? = null,
    val minRating: Double? = null,
    val kind: VodKind? = null,
) {
    val active: Boolean get() = query.isNotBlank() || genre != null || years != null || minRating != null || kind != null

    fun matches(item: VodItem): Boolean {
        if (genre != null && genre !in item.genres) return false
        if (years != null && !years.contains(item.year)) return false
        if (minRating != null && (item.rating ?: -1.0) < minRating) return false
        if (kind != null && item.kind != kind) return false
        val q = IptvCatalog.fold(query.trim())
        if (q.isEmpty()) return true
        val hay = buildString {
            append(IptvCatalog.fold(item.title)).append(' ')
            item.originalTitle?.let { append(IptvCatalog.fold(it)).append(' ') }
            item.year?.let { append(it).append(' ') }
            item.cast.forEach { append(IptvCatalog.fold(it)).append(' ') }
            item.genres.forEach { append(IptvCatalog.fold(it.label)).append(' ') }
        }
        // Her sözcük bir yerde geçmeli ("night 1968", "keaton general").
        return q.split(' ').filter { it.isNotEmpty() }.all { hay.contains(it) }
    }

    /** Sonuçlar: ada tam/önek uyanlar önce, sonra öne çıkanlar ve puan. */
    fun apply(items: List<VodItem>): List<VodItem> {
        val q = IptvCatalog.fold(query.trim())
        return items.filter(::matches).sortedWith(
            compareBy<VodItem>(
                { if (q.isNotEmpty() && IptvCatalog.fold(it.title).startsWith(q)) 0 else 1 },
                { it.featured ?: Int.MAX_VALUE },
                { -(it.rating ?: 0.0) },
                { it.title },
            ),
        )
    }
}

/** Bölüm sırası: sonraki bölüm, "Oynat"ın açacağı bölüm. */
object EpisodeNavigator {
    fun ordered(seasons: List<VodSeason>): List<VodEpisode> =
        seasons.sortedBy { it.number }.flatMap { s -> s.episodes.sortedBy { it.number } }

    /** Aynı sezonda sonraki, yoksa sonraki sezonun ilki; son bölümse null. */
    fun next(seasons: List<VodSeason>, currentEpisodeId: String): VodEpisode? {
        val all = ordered(seasons)
        val i = all.indexOfFirst { it.id == currentEpisodeId }
        return if (i < 0) null else all.getOrNull(i + 1)
    }

    /**
     * Dizi için "Oynat": yarım kalan son bölüm; yoksa son izlenenin sonrakisi; o da yoksa ilk izlenmemiş; hepsi izlendiyse ilk bölüm.
     */
    fun resumeTarget(seasons: List<VodSeason>, book: ResumeBook): VodEpisode? {
        val all = ordered(seasons)
        if (all.isEmpty()) return null
        val touched = all.mapNotNull { e -> book.entries[e.id]?.let { e to it } }
        val latest = touched.maxByOrNull { it.second.updatedAt }
        if (latest != null) {
            if (book.inProgress(latest.second)) return latest.first
            if (latest.second.watched) {
                val idx = all.indexOf(latest.first)
                all.getOrNull(idx + 1)?.let { return it }
            }
        }
        return all.firstOrNull { !book.isWatched(it.id) } ?: all.first()
    }
}

/** Katalog satırı. */
data class VodRow(val id: String, val title: String, val items: List<VodItem>, val progress: Map<String, Float> = emptyMap())

object VodRows {
    /** Satır sırası: türler (yalnız en az [MIN_GENRE] öğesi olanlar). */
    val GENRE_ORDER = listOf(
        VodGenre.AKSIYON, VodGenre.BILIM_KURGU, VodGenre.KOMEDI, VodGenre.BELGESEL, VodGenre.ANIMASYON, VodGenre.KLASIK,
        VodGenre.KORKU, VodGenre.GERILIM, VodGenre.DRAM, VodGenre.MACERA, VodGenre.SUC, VodGenre.ROMANTIK, VodGenre.FANTASTIK,
        VodGenre.AILE, VodGenre.WESTERN, VodGenre.MUZIK, VodGenre.SAVAS, VodGenre.TARIH,
    )
    private const val MIN_GENRE = 3
    private const val ROW_MAX = 30

    /**
     * Kaynaklar arası tekilleştirme: aynı ad+yıl tek kart olur; ilk gelen (kaynak önceliği) kalır, eksik alanları diğerlerinden
     * tamamlanır. Alternatif adresler oynatıcının "Başka kaynak dene" listesinde ([alternatesOf]).
     */
    fun dedupe(items: List<VodItem>): List<VodItem> {
        val byKey = LinkedHashMap<String, VodItem>()
        for (x in items) {
            val k = x.matchKey
            val prev = byKey[k]
            byKey[k] = if (prev == null) x else prev.copy(
                posterUrl = prev.posterUrl ?: x.posterUrl,
                backdropUrl = prev.backdropUrl ?: x.backdropUrl,
                overview = prev.overview ?: x.overview,
                rating = prev.rating ?: x.rating,
                runtimeMin = prev.runtimeMin ?: x.runtimeMin,
                genres = prev.genres.ifEmpty { x.genres },
                cast = prev.cast.ifEmpty { x.cast },
                featured = listOfNotNull(prev.featured, x.featured).minOrNull(),
                addedAt = maxOf(prev.addedAt, x.addedAt),
            )
        }
        return byKey.values.toList()
    }

    /** Aynı eserin diğer kaynaklardaki kopyaları. */
    fun alternatesOf(item: VodItem, all: List<VodItem>): List<VodItem> =
        all.filter { it.id != item.id && it.kind == item.kind && VodText.sameWork(it.title, it.year, item.title, item.year) }

    /** Öne çıkanlar sırası: önce [VodItem.featured], sonra popülerlik, puan. */
    fun featuredOrder(items: List<VodItem>): List<VodItem> =
        items.sortedWith(compareBy<VodItem>({ it.featured ?: Int.MAX_VALUE }, { -it.popularity }, { -(it.rating ?: 0.0) }))

    /** Kahraman afişi: görseli olan ilk 6 öne çıkan. */
    fun hero(items: List<VodItem>): List<VodItem> =
        featuredOrder(items).filter { it.backdropUrl != null || it.posterUrl != null }.take(6)

    fun build(items: List<VodItem>, book: ResumeBook): List<VodRow> {
        val rows = ArrayList<VodRow>()
        val byId = items.associateBy { it.id }

        val cont = book.continueWatching().mapNotNull { e -> byId[e.itemId]?.let { it to e.progress } }
        if (cont.isNotEmpty()) {
            rows += VodRow("continue", "Kaldığın Yerden Devam Et", cont.map { it.first }, cont.associate { it.first.id to it.second })
        }
        val featured = featuredOrder(items).filter { it.featured != null || it.popularity > 0 }.take(ROW_MAX)
        if (featured.isNotEmpty()) rows += VodRow("featured", "Öne Çıkanlar", featured)

        val recent = items.filter { it.addedAt > 0 }.sortedByDescending { it.addedAt }.take(ROW_MAX)
        if (recent.size >= MIN_GENRE) rows += VodRow("recent", "Yeni Eklenenler", recent)

        val movies = featuredOrder(items.filter { it.kind == VodKind.MOVIE }).take(ROW_MAX)
        if (movies.isNotEmpty()) rows += VodRow("movies", "Filmler", movies)
        val series = featuredOrder(items.filter { it.kind == VodKind.SERIES }).take(ROW_MAX)
        if (series.isNotEmpty()) rows += VodRow("series", "Diziler", series)

        for (g in GENRE_ORDER) {
            val inG = featuredOrder(items.filter { g in it.genres }).take(ROW_MAX)
            if (inG.size >= MIN_GENRE) rows += VodRow("genre:${g.name}", g.label, inG)
        }
        return rows
    }
}
