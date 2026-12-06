package com.bivaydi.premium.feature.media.vod

import com.bivaydi.premium.feature.media.iptv.IptvCatalog

enum class VodKind { MOVIE, SERIES }

/** Katalog türleri (Türkçe etiket, satır sırası). */
enum class VodGenre(val label: String) {
    AKSIYON("Aksiyon"),
    BILIM_KURGU("Bilim Kurgu"),
    KOMEDI("Komedi"),
    BELGESEL("Belgesel"),
    ANIMASYON("Animasyon"),
    KLASIK("Klasik"),
    KORKU("Korku"),
    GERILIM("Gerilim"),
    DRAM("Dram"),
    MACERA("Macera"),
    ROMANTIK("Romantik"),
    SUC("Suç"),
    FANTASTIK("Fantastik"),
    AILE("Aile"),
    WESTERN("Western"),
    MUZIK("Müzik"),
    SAVAS("Savaş"),
    TARIH("Tarih"),
    ;

    companion object {
        private val KEYWORDS: List<Pair<VodGenre, List<String>>> = listOf(
            BILIM_KURGU to listOf("bilim kurgu", "bilimkurgu", "sci-fi", "scifi", "science fiction", "sci fi", "science-fiction"),
            AKSIYON to listOf("aksiyon", "action"),
            KOMEDI to listOf("komedi", "comedy", "comedies", "sitcom"),
            BELGESEL to listOf("belgesel", "documentary", "documentaries", "docu", "nature", "doga"),
            ANIMASYON to listOf("animasyon", "animation", "animated", "cartoon", "cizgi", "anime"),
            KLASIK to listOf("klasik", "classic", "silent", "sessiz", "public domain", "film noir", "noir"),
            KORKU to listOf("korku", "horror"),
            GERILIM to listOf("gerilim", "thriller", "suspense", "mystery", "gizem"),
            DRAM to listOf("dram", "drama"),
            MACERA to listOf("macera", "adventure"),
            ROMANTIK to listOf("romantik", "romance", "romantic"),
            SUC to listOf("suc", "crime", "gangster", "polisiye"),
            FANTASTIK to listOf("fantastik", "fantasy"),
            AILE to listOf("aile", "family", "kids", "children", "cocuk"),
            WESTERN to listOf("western", "kovboy"),
            MUZIK to listOf("muzik", "music", "musical", "muzikal", "concert"),
            SAVAS to listOf("savas", "war"),
            TARIH to listOf("tarih", "history", "historical"),
        )

        /** TMDB tür kimlikleri (film + dizi). */
        private val TMDB = mapOf(
            28 to listOf(AKSIYON), 12 to listOf(MACERA), 16 to listOf(ANIMASYON), 35 to listOf(KOMEDI), 80 to listOf(SUC),
            99 to listOf(BELGESEL), 18 to listOf(DRAM), 10751 to listOf(AILE), 14 to listOf(FANTASTIK), 36 to listOf(TARIH),
            27 to listOf(KORKU), 10402 to listOf(MUZIK), 9648 to listOf(GERILIM), 10749 to listOf(ROMANTIK),
            878 to listOf(BILIM_KURGU), 53 to listOf(GERILIM), 10752 to listOf(SAVAS), 37 to listOf(WESTERN),
            10759 to listOf(AKSIYON, MACERA), 10765 to listOf(BILIM_KURGU, FANTASTIK), 10762 to listOf(AILE), 10768 to listOf(SAVAS),
        )

        /** Serbest tür etiketi ("Science Fiction", "Korku", "Horror Films", "Komedi; Aile") → türler (sıralı, tekrarsız). */
        fun fromLabel(label: String?): List<VodGenre> {
            if (label.isNullOrBlank()) return emptyList()
            val f = " " + IptvCatalog.fold(label).replace(Regex("[^a-z0-9-]+"), " ") + " "
            val out = LinkedHashSet<VodGenre>()
            for ((g, words) in KEYWORDS) {
                if (words.any { w -> f.contains(" $w ") || f.contains(" ${w}s ") || f.contains(" $w-") }) out += g
            }
            // "Sci-Fi & Fantasy" gibi bileşikler yukarıda yakalanır; "science fiction" "fiction" ile karışmaz.
            return out.toList()
        }

        fun fromLabels(labels: List<String>): List<VodGenre> = labels.flatMap { fromLabel(it) }.distinct()

        fun fromTmdbIds(ids: List<Int>): List<VodGenre> = ids.flatMap { TMDB[it].orEmpty() }.distinct()

        fun byName(name: String): VodGenre? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

/** Tek akış adresi. [headers] sunucuya gönderilecek ek başlıklar (ör. yetki). */
data class VodStream(
    val url: String,
    val label: String? = null,
    /** "hls", "mp4", "mkv" ya da null (adresten çıkarılır). */
    val format: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

data class VodSubtitle(
    val url: String,
    val language: String? = null,
    val label: String? = null,
    /** "srt", "vtt", "ass" ya da null (adresten çıkarılır). */
    val format: String? = null,
)

/** Giriş (jenerik) aralığı, ms. */
data class IntroRange(val startMs: Long, val endMs: Long) {
    val valid: Boolean get() = endMs > startMs && startMs >= 0
    fun contains(posMs: Long) = valid && posMs >= startMs && posMs < endMs - 1_000
}

/** Internet Archive kaydı: kimlik (biliniyorsa) ve yedek arama sorgusu (kimlik yanlışsa / dosya yoksa). */
data class ArchiveRef(val identifier: String?, val query: String? = null)

data class VodEpisode(
    /** Küresel kimlik: "kaynak:yerel". */
    val id: String,
    val seasonNumber: Int,
    val number: Int,
    val title: String,
    val overview: String? = null,
    val runtimeMin: Int? = null,
    val thumbUrl: String? = null,
    val streams: List<VodStream> = emptyList(),
    val subtitles: List<VodSubtitle> = emptyList(),
    val intro: IntroRange? = null,
    val archive: ArchiveRef? = null,
)

data class VodSeason(
    val id: String,
    val number: Int,
    val title: String,
    /** Satır içi bölümler (küratörlü/liste); sunucu kaynaklarında boş → sağlayıcıdan istenir. */
    val episodes: List<VodEpisode> = emptyList(),
)

/** Katalog öğesi (film ya da dizi). */
data class VodItem(
    /** Küresel kimlik: "kaynak:yerel". */
    val id: String,
    val sourceId: String,
    val title: String,
    val kind: VodKind = VodKind.MOVIE,
    val originalTitle: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val genres: List<VodGenre> = emptyList(),
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    /** 0–10. */
    val rating: Double? = null,
    val runtimeMin: Int? = null,
    val cast: List<String> = emptyList(),
    /** Lisans satırı (ör. "Kamu malı (Public Domain)", "CC BY 3.0"). */
    val license: String? = null,
    /** Emek / kaynak satırı (ör. "© Blender Foundation · durian.blender.org"). */
    val credit: String? = null,
    val streams: List<VodStream> = emptyList(),
    val subtitles: List<VodSubtitle> = emptyList(),
    val seasons: List<VodSeason> = emptyList(),
    /** Eklenme zamanı (ms; bilinmiyorsa 0) → "Yeni Eklenenler". */
    val addedAt: Long = 0L,
    /** Öne çıkanlar sırası (küçük = önde; null = yok). TMDB trend ya da küratör sırası. */
    val featured: Int? = null,
    /** Popülerlik (ör. Archive indirme sayısı) — öne çıkan yoksa ikincil sıra. */
    val popularity: Long = 0L,
    val intro: IntroRange? = null,
    val archive: ArchiveRef? = null,
    val tmdbId: Int? = null,
) {
    /** Kaynaklar arası tekilleştirme anahtarı: katlanmış ad + yıl. */
    val matchKey: String get() = VodText.matchKey(title, year)
}

object VodText {
    private val NON_WORD = Regex("[^a-z0-9]+")
    private val ARTICLES = setOf("the", "a", "an")

    /** "The Night of the Living Dead (1968)" → "night of the living dead"; Türkçe harfler katlanır. */
    fun normTitle(s: String): String {
        val w = IptvCatalog.fold(s.replace(Regex("""\(\s*\d{4}\s*\)"""), " ")).replace(NON_WORD, " ").trim().split(' ')
            .filter { it.isNotEmpty() }
        return (if (w.size > 1 && w.first() in ARTICLES) w.drop(1) else w).joinToString(" ")
    }

    fun matchKey(title: String, year: Int?): String = normTitle(title) + "|" + (year ?: "")

    /** Aynı içerik mi: ad eşit ve yıl ±1 (biri bilinmiyorsa yalnız ad). */
    fun sameWork(aTitle: String, aYear: Int?, bTitle: String, bYear: Int?): Boolean {
        if (normTitle(aTitle) != normTitle(bTitle)) return false
        if (aYear == null || bYear == null) return true
        return kotlin.math.abs(aYear - bYear) <= 1
    }

    private val TAG = Regex("<[^>]+>")
    private val ENTITY = mapOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&nbsp;" to " ")

    /** Archive açıklamaları HTML olabilir: etiketleri ve fazla boşluğu atar. */
    fun stripHtml(s: String?): String? {
        if (s.isNullOrBlank()) return null
        var t = s.replace(Regex("(?i)<br\\s*/?>|</p>"), "\n").replace(TAG, "")
        ENTITY.forEach { (k, v) -> t = t.replace(k, v) }
        return t.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n").trim().ifEmpty { null }
    }

    /** "1968-10-01" / "1968" → 1968. */
    fun year(s: String?): Int? = s?.let { Regex("""(18|19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
}

/** Akış/altyazı biçimi tahmini (adres uzantısından). */
object VodFormats {
    fun streamFormat(s: VodStream): String {
        s.format?.lowercase()?.let { return it }
        val path = s.url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".m3u8") || path.endsWith("/master.m3u8") -> "hls"
            path.endsWith(".mkv") || path.endsWith(".webm") -> "mkv"
            path.endsWith(".mpd") -> "dash"
            else -> "mp4"
        }
    }

    fun subtitleFormat(s: VodSubtitle): String {
        s.format?.lowercase()?.let { return it.removePrefix(".") }
        val path = s.url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".vtt") -> "vtt"
            path.endsWith(".ass") || path.endsWith(".ssa") -> "ass"
            else -> "srt"
        }
    }
}
