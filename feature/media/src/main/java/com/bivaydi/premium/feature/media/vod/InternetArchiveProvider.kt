package com.bivaydi.premium.feature.media.vod

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Internet Archive (archive.org) — YALNIZ kamu malı ya da Creative Commons lisanslı filmler. Arama advancedsearch API'siyle
 * `licenseurl` alanı publicdomain / creativecommons olan kayıtlarla sınırlanır ve sonuçlar ayrıca kodda süzülür (lisanssız kayıt
 * kataloğa girmez). Oynatma adresleri `/metadata/<kimlik>` dosya listesinden seçilen MP4 (h.264) türevleridir.
 */
class InternetArchiveProvider(
    override val config: VodSourceConfig,
    private val http: HttpFetcher,
    private val rows: Int = 250,
    private val shelves: List<ArchiveShelf> = SHELVES,
) : VodProvider {

    private val resolved = ConcurrentHashMap<String, ArchiveFiles>()

    /**
     * Ana koleksiyon (feature_films) + tematik raflar (sessiz sinema, klasik çizgi film, kara film, bilim kurgu/korku, belgesel)
     * paralel çekilir; her raf kendi tür ipuçlarını ekler. Bir raf düşerse diğerleri yine gelir; hepsi düşerse hata fırlar.
     * Aynı kimlik birden çok rafta çıkarsa türler birleştirilir. Lisans süzgeci her sorguda ve kodda ayrıca uygulanır.
     */
    override suspend fun catalog(): List<VodItem> = withContext(Dispatchers.IO) {
        val all = listOf(ArchiveShelf(DEFAULT_QUERY, rows)) + shelves
        val results = coroutineScope {
            all.map { shelf ->
                async {
                    runCatching {
                        parseSearch(http.get(searchUrl(shelf.query, shelf.rows), JSON_HEADERS), config.id)
                            .map { if (shelf.genres.isEmpty()) it else it.copy(genres = (it.genres + shelf.genres).distinct()) }
                    }
                }
            }.awaitAll()
        }
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        mergeShelves(results.mapNotNull { it.getOrNull() })
    }

    override suspend fun streamUrls(item: VodItem, episode: VodEpisode?): List<VodStream> {
        val ref = episode?.archive ?: item.archive ?: return episode?.streams ?: item.streams
        return resolve(ref)?.streams.orEmpty()
    }

    override suspend fun subtitles(item: VodItem, episode: VodEpisode?): List<VodSubtitle> {
        val ref = episode?.archive ?: item.archive ?: return emptyList()
        return resolve(ref)?.subtitles.orEmpty()
    }

    override suspend fun test(): String = withContext(Dispatchers.IO) {
        val n = parseSearch(http.get(searchUrl(DEFAULT_QUERY, 5), JSON_HEADERS), config.id).size
        if (n == 0) error("Sonuç yok") else "archive.org erişilebilir"
    }

    /**
     * Kimlikten dosyaları çözer; kimlik yoksa / oynatılabilir dosya yoksa [ArchiveRef.query] ile (lisans süzgeciyle) arar.
     * Sonuç bellekte tutulur.
     */
    suspend fun resolve(ref: ArchiveRef): ArchiveFiles? = withContext(Dispatchers.IO) {
        val cacheKey = "${ref.identifier}|${ref.query}"
        resolved[cacheKey]?.let { return@withContext it }
        var files: ArchiveFiles? = null
        ref.identifier?.let { id ->
            files = runCatching { parseMetadata(http.get("$BASE/metadata/${enc(id)}", JSON_HEADERS), id) }.getOrNull()
                ?.takeIf { it.streams.isNotEmpty() && it.licensed }
        }
        if (files == null && ref.query != null) {
            val q = "(${ref.query}) AND mediatype:movies AND $LICENSE_CLAUSE"
            val ids = runCatching { parseSearch(http.get(searchUrl(q, 5), JSON_HEADERS), config.id) }.getOrDefault(emptyList())
                .mapNotNull { it.archive?.identifier }
            for (id in ids) {
                val f = runCatching { parseMetadata(http.get("$BASE/metadata/${enc(id)}", JSON_HEADERS), id) }.getOrNull()
                if (f != null && f.streams.isNotEmpty() && f.licensed) { files = f; break }
            }
        }
        files?.also { resolved[cacheKey] = it }
    }

    /** Lisans süzgeçli aramayla ilk uygun kimlik (küratörlü öğelere afiş/kimlik bulmak için). */
    suspend fun findIdentifier(query: String): String? = withContext(Dispatchers.IO) {
        val q = "($query) AND mediatype:movies AND $LICENSE_CLAUSE"
        runCatching { parseSearch(http.get(searchUrl(q, 3), JSON_HEADERS), config.id) }.getOrNull()
            ?.firstNotNullOfOrNull { it.archive?.identifier }
    }

    /** Tematik raf: Archive sorgusu (lisans süzgeci dahil), satır sayısı ve eklenecek tür ipuçları. */
    data class ArchiveShelf(val query: String, val rows: Int, val genres: List<VodGenre> = emptyList())

    /** Çözülmüş Archive kaydı. [licensed] = metadata'daki licenseurl kamu malı/CC (ya da arama zaten süzdü). */
    data class ArchiveFiles(
        val identifier: String,
        val streams: List<VodStream>,
        val subtitles: List<VodSubtitle>,
        val licensed: Boolean,
        val license: String?,
    )

    companion object {
        const val BASE = "https://archive.org"
        private val JSON_HEADERS = mapOf("Accept" to "application/json")
        const val LICENSE_CLAUSE = "(licenseurl:*publicdomain* OR licenseurl:*creativecommons*)"
        const val DEFAULT_QUERY = "collection:(feature_films) AND mediatype:(movies) AND $LICENSE_CLAUSE"

        private fun shelf(collection: String, rows: Int, vararg genres: VodGenre) =
            ArchiveShelf("collection:($collection) AND mediatype:(movies) AND $LICENSE_CLAUSE", rows, genres.toList())

        /** Ek raflar (Internet Archive koleksiyonları). */
        val SHELVES: List<ArchiveShelf> = listOf(
            shelf("silent_films", 100, VodGenre.KLASIK),
            shelf("classic_cartoons", 100, VodGenre.ANIMASYON, VodGenre.AILE),
            shelf("Film_Noir", 80, VodGenre.SUC, VodGenre.GERILIM, VodGenre.KLASIK),
            shelf("SciFi_Horror", 80, VodGenre.BILIM_KURGU, VodGenre.KORKU),
            shelf("documentaries", 80, VodGenre.BELGESEL),
            shelf("comedy_films", 60, VodGenre.KOMEDI),
            shelf("Western_Movies", 60, VodGenre.WESTERN),
        )

        /** Raf sonuçlarını kimliğe göre birleştirir (ilk geliş sırası korunur, türler birleşir). */
        fun mergeShelves(lists: List<List<VodItem>>): List<VodItem> {
            val out = LinkedHashMap<String, VodItem>()
            for (list in lists) for (v in list) {
                val prev = out[v.id]
                out[v.id] = if (prev == null) v else prev.copy(genres = (prev.genres + v.genres).distinct())
            }
            return out.values.toList()
        }
        private val FIELDS = listOf(
            "identifier", "title", "year", "date", "description", "subject", "licenseurl", "downloads", "addeddate", "runtime", "creator",
        )

        fun searchUrl(query: String, rows: Int): String = buildString {
            append(BASE).append("/advancedsearch.php?q=").append(enc(query))
            FIELDS.forEach { append("&fl%5B%5D=").append(it) }
            append("&sort%5B%5D=").append(enc("downloads desc"))
            append("&rows=").append(rows).append("&page=1&output=json")
        }

        fun posterUrl(identifier: String) = "$BASE/services/img/${enc(identifier)}"

        fun downloadUrl(identifier: String, name: String): String =
            "$BASE/download/${enc(identifier)}/" + name.split('/').joinToString("/") { enc(it).replace("+", "%20") }

        /** Kamu malı / Creative Commons lisansı mı. */
        fun isOpenLicense(url: String?): Boolean {
            val u = url?.lowercase() ?: return false
            return "publicdomain" in u || "creativecommons.org" in u
        }

        /** "http://creativecommons.org/licenses/by-nc-sa/3.0/" → "CC BY-NC-SA 3.0"; publicdomain/mark → "Kamu malı (Public Domain)". */
        fun licenseLabel(url: String?): String? {
            val u = url?.lowercase()?.trim() ?: return null
            return when {
                "publicdomain/zero" in u -> "CC0 · Kamu malı"
                "publicdomain" in u -> "Kamu malı (Public Domain)"
                "creativecommons.org/licenses/" in u -> {
                    val parts = u.substringAfter("/licenses/").trim('/').split('/')
                    val kind = parts.getOrNull(0)?.uppercase()?.takeIf { it.isNotEmpty() } ?: return "Creative Commons"
                    val ver = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }
                    "CC $kind" + (ver?.let { " $it" } ?: "")
                }
                else -> null
            }
        }

        /** "1:36:00" / "01:36:23" / "96 min" / "96" → dakika. */
        fun parseRuntime(s: String?): Int? {
            val t = s?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            val hms = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""").find(t)
            if (hms != null) {
                val g = hms.groupValues
                val a = g[1].toInt()
                val b = g[2].toInt()
                return when {
                    g[3].isNotEmpty() -> a * 60 + b + (if (g[3].toInt() >= 30) 1 else 0) // h:mm:ss
                    a <= 3 -> a * 60 + b // h:mm ("1:36")
                    else -> a + (if (b >= 30) 1 else 0) // mm:ss ("7:45")
                }
            }
            val min = Regex("""(\d{1,3})\s*(m|min|mins|minutes|dk)?\b""").find(t)?.groupValues?.get(1)?.toIntOrNull()
            return min?.takeIf { it in 1..600 }
        }

        private fun JSONObject.firstString(k: String): String? = when (val v = opt(k)) {
            is String -> v.trim().ifEmpty { null }
            is JSONArray -> v.strings().firstOrNull()
            is Number -> v.toString()
            else -> null
        }

        private fun JSONObject.allStrings(k: String): List<String> = when (val v = opt(k)) {
            is String -> v.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            is JSONArray -> v.strings().flatMap { s -> s.split(';').map { it.trim() } }.filter { it.isNotEmpty() }
            else -> emptyList()
        }

        /** advancedsearch yanıtı → öğeler (lisanssız kayıtlar atlanır). */
        fun parseSearch(json: String, sourceId: String): List<VodItem> {
            val docs = JSONObject(json).optJSONObject("response")?.optJSONArray("docs").objects()
            return docs.mapNotNull { d ->
                val id = d.firstString("identifier") ?: return@mapNotNull null
                val lic = d.firstString("licenseurl")
                if (!isOpenLicense(lic)) return@mapNotNull null
                val title = d.firstString("title") ?: return@mapNotNull null
                val year = VodText.year(d.firstString("year")) ?: VodText.year(d.firstString("date"))
                val subjects = d.allStrings("subject")
                val genres = (VodGenre.fromLabels(subjects) + if (year != null && year < 1970) listOf(VodGenre.KLASIK) else emptyList()).distinct()
                val creator = d.firstString("creator")
                VodItem(
                    id = "$sourceId:$id",
                    sourceId = sourceId,
                    title = title,
                    year = year,
                    overview = VodText.stripHtml(d.firstString("description"))?.take(1_200),
                    genres = genres,
                    posterUrl = posterUrl(id),
                    runtimeMin = parseRuntime(d.firstString("runtime")),
                    license = licenseLabel(lic),
                    credit = listOfNotNull(creator, "Internet Archive").joinToString(" · "),
                    addedAt = d.firstString("addeddate")?.let { VodJson.parseIsoDate(it) } ?: 0L,
                    popularity = d.optLong("downloads", 0L),
                    archive = ArchiveRef(id),
                )
            }
        }

        private val SUB_LANG = Regex("""[._\- ](en|eng|english|tr|tur|turkish|turkce|de|ger|fr|fre|es|spa|it|ita)\.(srt|vtt)$""", RegexOption.IGNORE_CASE)

        /**
         * `/metadata/<kimlik>` yanıtı → oynatılabilir dosyalar. Tercih: h.264 MP4 → MPEG4 → 512Kb MPEG4 → Matroska;
         * aynı türde büyük dosya önce (Ogg Theora / AVI / MPEG2 atlanır: Android'de güvenilir çözülmez).
         */
        fun parseMetadata(json: String, identifier: String): ArchiveFiles {
            val root = JSONObject(json)
            val lic = root.optJSONObject("metadata")?.firstString("licenseurl")
            data class Cand(val name: String, val score: Int, val size: Long, val label: String)
            val cands = ArrayList<Cand>()
            val subs = ArrayList<VodSubtitle>()
            for (f in root.optJSONArray("files").objects()) {
                val name = f.firstString("name") ?: continue
                val lower = name.lowercase()
                val format = f.firstString("format")?.lowercase().orEmpty()
                val size = f.firstString("size")?.toLongOrNull() ?: 0L
                if (lower.endsWith(".srt") || lower.endsWith(".vtt")) {
                    val lang = SUB_LANG.find(lower)?.groupValues?.get(1)?.let { normLang(it) }
                    subs += VodSubtitle(downloadUrl(identifier, name), lang, null, lower.substringAfterLast('.'))
                    continue
                }
                if ("trailer" in lower || "sample" in lower) continue
                val h = f.firstString("height")?.toIntOrNull()
                val res = h?.let { "${it}p" }
                val score = when {
                    lower.endsWith(".mp4") && "h.264" in format -> 0
                    lower.endsWith(".mp4") && "512kb" in format -> 2
                    lower.endsWith(".mp4") || lower.endsWith(".m4v") -> 1
                    lower.endsWith(".mkv") || "matroska" in format -> 3
                    lower.endsWith(".webm") -> 4
                    else -> -1
                }
                if (score < 0) continue
                val kindLabel = when (score) { 2 -> "MP4 (düşük)"; 3 -> "MKV"; 4 -> "WebM"; else -> "MP4" }
                cands += Cand(name, score, size, listOfNotNull(kindLabel, res).joinToString(" · "))
            }
            val streams = cands.sortedWith(compareBy<Cand>({ it.score }, { -it.size }))
                .distinctBy { it.name }.take(4)
                .map { VodStream(downloadUrl(identifier, it.name), it.label, if (it.score == 3) "mkv" else "mp4") }
            return ArchiveFiles(identifier, streams, subs, licensed = isOpenLicense(lic) || lic == null, license = licenseLabel(lic))
        }

        private fun normLang(s: String): String = when (s.lowercase()) {
            "en", "eng", "english" -> "en"
            "tr", "tur", "turkish", "turkce" -> "tr"
            "de", "ger" -> "de"
            "fr", "fre" -> "fr"
            "es", "spa" -> "es"
            "it", "ita" -> "it"
            else -> s.lowercase()
        }
    }
}
