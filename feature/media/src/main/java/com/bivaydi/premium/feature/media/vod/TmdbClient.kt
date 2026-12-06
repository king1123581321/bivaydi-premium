package com.bivaydi.premium.feature.media.vod

import org.json.JSONObject

/** TMDB'den eşleşen eser bilgisi (Türkçe özet varsa). */
data class TmdbMatch(
    val id: Int,
    val kind: VodKind,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val overview: String?,
    val rating: Double?,
    val genres: List<VodGenre>,
    val cast: List<String> = emptyList(),
)

/** Trend listesindeki eser (katalogla ad+yıl üzerinden eşlenir). */
data class TmdbTrend(val title: String, val originalTitle: String?, val year: Int?, val kind: VodKind)

/**
 * TMDB v3 istemcisi (yalnız üst veri: afiş, arka plan, özet, oyuncular, trend). Anahtar: v3 "API Key" (`api_key=`) ya da
 * v4 "Read Access Token" (`Authorization: Bearer`, "eyJ" ile başlar). Anahtar yoksa hiç çağrılmaz.
 * Akış adresi SAĞLAMAZ; yalnız katalogdaki (yasal) öğeleri süsler. "This product uses the TMDB API but is not endorsed or certified by TMDB."
 */
class TmdbClient(private val key: String, private val http: HttpFetcher) {
    val enabled: Boolean get() = key.isNotBlank()
    private val bearer = key.trim().startsWith("eyJ")

    private fun get(path: String, params: Map<String, String>): String {
        val all = LinkedHashMap(params)
        all["language"] = all["language"] ?: "tr-TR"
        if (!bearer) all["api_key"] = key.trim()
        val q = all.entries.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }
        val headers = if (bearer) mapOf("Authorization" to "Bearer ${key.trim()}", "Accept" to "application/json") else mapOf("Accept" to "application/json")
        return http.get("$API$path?$q", headers)
    }

    /** Adı ve yılı tutan ilk sonuç (+ oyuncular); yoksa null. Ağ hatası istisna olarak yükselir. */
    fun lookup(title: String, originalTitle: String?, year: Int?, kind: VodKind): TmdbMatch? {
        val path = if (kind == VodKind.SERIES) "/search/tv" else "/search/movie"
        val params = buildMap {
            put("query", originalTitle ?: title)
            put("include_adult", "false")
            if (year != null) put(if (kind == VodKind.SERIES) "first_air_date_year" else "year", year.toString())
        }
        var match = parseSearch(get(path, params), listOfNotNull(title, originalTitle), year, kind)
        if (match == null && year != null) {
            // Yıl kayık olabilir (yeniden yayın tarihi): yılsız bir kez daha
            match = parseSearch(get(path, params - "year" - "first_air_date_year"), listOfNotNull(title, originalTitle), year, kind)
        }
        val found = match ?: return null
        val credits = runCatching {
            parseCast(get("/${if (kind == VodKind.SERIES) "tv" else "movie"}/${found.id}/credits", emptyMap()))
        }.getOrDefault(emptyList())
        return found.copy(cast = credits)
    }

    fun trending(): List<TmdbTrend> = parseTrending(get("/trending/all/week", emptyMap()))

    companion object {
        const val API = "https://api.themoviedb.org/3"
        const val IMG = "https://image.tmdb.org/t/p"

        fun parseSearch(json: String, titles: List<String>, year: Int?, kind: VodKind): TmdbMatch? {
            val results = JSONObject(json).optJSONArray("results").objects()
            for (r in results) {
                val names = listOfNotNull(r.str("title"), r.str("original_title"), r.str("name"), r.str("original_name"))
                val y = VodText.year(r.str("release_date") ?: r.str("first_air_date"))
                val ok = names.any { n -> titles.any { t -> VodText.sameWork(n, y, t, year) } }
                if (!ok) continue
                return toMatch(r, kind)
            }
            return null
        }

        private fun toMatch(r: org.json.JSONObject, kind: VodKind): TmdbMatch? {
            val id = r.optIntOrNull("id") ?: return null
            val ids = r.optJSONArray("genre_ids")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty()
            return TmdbMatch(
                id = id,
                kind = kind,
                title = r.str("title") ?: r.str("name") ?: "",
                year = VodText.year(r.str("release_date") ?: r.str("first_air_date")),
                posterUrl = r.str("poster_path")?.let { "$IMG/w500$it" },
                backdropUrl = r.str("backdrop_path")?.let { "$IMG/w1280$it" },
                overview = r.str("overview"),
                rating = r.optDoubleOrNull("vote_average")?.takeIf { it > 0.0 && (r.optIntOrNull("vote_count") ?: 0) >= 10 },
                genres = VodGenre.fromTmdbIds(ids),
            )
        }

        fun parseCast(json: String): List<String> =
            JSONObject(json).optJSONArray("cast").objects().mapNotNull { it.str("name") }.take(10)

        fun parseTrending(json: String): List<TmdbTrend> =
            JSONObject(json).optJSONArray("results").objects().mapNotNull { r ->
                val kind = when (r.str("media_type")) {
                    "movie" -> VodKind.MOVIE
                    "tv" -> VodKind.SERIES
                    else -> return@mapNotNull null
                }
                val title = r.str("title") ?: r.str("name") ?: return@mapNotNull null
                TmdbTrend(title, r.str("original_title") ?: r.str("original_name"), VodText.year(r.str("release_date") ?: r.str("first_air_date")), kind)
            }
    }
}
