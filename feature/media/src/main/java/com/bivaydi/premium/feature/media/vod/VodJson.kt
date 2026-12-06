package com.bivaydi.premium.feature.media.vod

import org.json.JSONArray
import org.json.JSONObject

/**
 * Film & Dizi JSON şeması (küratörlü katalog `assets/vod/curated.json`, kullanıcının yasal JSON listeleri ve önbellek dosyaları).
 *
 * ```json
 * {
 *   "version": 1,
 *   "items": [
 *     {
 *       "id": "sintel",                     // kaynak içinde benzersiz (zorunlu değil; yoksa addan üretilir)
 *       "title": "Sintel",                  // zorunlu
 *       "originalTitle": "Sintel",
 *       "kind": "movie",                    // "movie" | "series"
 *       "year": 2010,
 *       "overview": "Türkçe özet…",
 *       "genres": ["Animasyon", "Fantastik"],   // Türkçe ya da İngilizce serbest etiket
 *       "poster": "https://…/poster.jpg",   // 2:3
 *       "backdrop": "https://…/wide.jpg",   // 16:9
 *       "rating": 7.4, "runtime": 15,       // 0–10, dakika
 *       "cast": ["Halina Reijn"],
 *       "license": "CC BY 3.0", "credit": "© Blender Foundation",
 *       "featured": 1,                      // öne çıkanlar sırası (isteğe bağlı)
 *       "added": "2024-05-01",              // ya da ms sayısı
 *       "streams": [{"url": "https://…/sintel.mp4", "label": "720p", "format": "mp4", "headers": {"Authorization": "…"}}],
 *       "subtitles": [{"url": "https://…/sintel_tr.srt", "lang": "tr", "label": "Türkçe"}],
 *       "intro": {"start": 0, "end": 42},  // saniye
 *       "archive": {"id": "night_of_the_living_dead", "query": "title:(…) AND year:1968"},  // adresler Internet Archive'dan
 *       "seasons": [
 *         {"number": 1, "title": "1. Sezon", "episodes": [
 *           {"id": "s1e1", "number": 1, "title": "…", "overview": "…", "runtime": 10, "thumb": "https://…",
 *            "streams": [...], "subtitles": [...], "intro": {...}, "archive": {...}}
 *         ]}
 *       ]
 *     }
 *   ]
 * }
 * ```
 * Kök doğrudan dizi (`[ {...}, ... ]`) de olabilir. Bilinmeyen alanlar yok sayılır; bozuk öğe atlanır, listenin geri kalanı okunur.
 */
object VodJson {

    fun parseCatalog(json: String, sourceId: String): List<VodItem> {
        val text = json.trim().removePrefix("﻿")
        val arr = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).optJSONArray("items") ?: JSONArray()
        val out = ArrayList<VodItem>(arr.length())
        val usedIds = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val item = runCatching { parseItem(o, sourceId, i) }.getOrNull() ?: continue
            if (usedIds.add(item.id)) out += item
        }
        return out
    }

    private fun parseItem(o: JSONObject, sourceId: String, index: Int): VodItem? {
        val title = o.str("title")?.trim() ?: return null
        val localId = o.str("id") ?: slug(title).ifEmpty { "item$index" }
        val seasons = o.optJSONArray("seasons")?.let { parseSeasons(it, sourceId, localId) }.orEmpty()
        val kind = when (o.str("kind")?.lowercase()) {
            "series", "show", "tv", "dizi" -> VodKind.SERIES
            "movie", "film" -> VodKind.MOVIE
            else -> if (seasons.isNotEmpty()) VodKind.SERIES else VodKind.MOVIE
        }
        val genreLabels = o.optJSONArray("genres")?.strings().orEmpty()
        val genres = genreLabels.flatMap { g -> VodGenre.byName(g)?.let { listOf(it) } ?: VodGenre.fromLabel(g) }.distinct()
        return VodItem(
            id = "$sourceId:$localId",
            sourceId = sourceId,
            title = title,
            kind = kind,
            originalTitle = o.str("originalTitle"),
            year = o.optIntOrNull("year"),
            overview = o.str("overview"),
            genres = genres,
            posterUrl = o.str("poster"),
            backdropUrl = o.str("backdrop"),
            rating = o.optDoubleOrNull("rating")?.takeIf { it in 0.0..10.0 },
            runtimeMin = o.optIntOrNull("runtime"),
            cast = o.optJSONArray("cast")?.strings().orEmpty(),
            license = o.str("license"),
            credit = o.str("credit"),
            streams = o.optJSONArray("streams")?.let(::parseStreams).orEmpty(),
            subtitles = o.optJSONArray("subtitles")?.let(::parseSubtitles).orEmpty(),
            seasons = seasons,
            addedAt = parseAdded(o.opt("added")),
            featured = o.optIntOrNull("featured"),
            popularity = o.optLong("popularity", 0L),
            intro = o.optJSONObject("intro")?.let(::parseIntro),
            archive = o.optJSONObject("archive")?.let(::parseArchive),
            tmdbId = o.optIntOrNull("tmdbId"),
        )
    }

    private fun parseSeasons(arr: JSONArray, sourceId: String, itemLocalId: String): List<VodSeason> {
        val out = ArrayList<VodSeason>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val number = s.optIntOrNull("number") ?: (i + 1)
            val eps = ArrayList<VodEpisode>()
            val ea = s.optJSONArray("episodes") ?: JSONArray()
            for (j in 0 until ea.length()) {
                val e = ea.optJSONObject(j) ?: continue
                val n = e.optIntOrNull("number") ?: (j + 1)
                val title = e.str("title") ?: "$n. Bölüm"
                val epLocal = e.str("id") ?: "$itemLocalId-s${number}e$n"
                eps += VodEpisode(
                    id = "$sourceId:$epLocal",
                    seasonNumber = number,
                    number = n,
                    title = title,
                    overview = e.str("overview"),
                    runtimeMin = e.optIntOrNull("runtime"),
                    thumbUrl = e.str("thumb"),
                    streams = e.optJSONArray("streams")?.let(::parseStreams).orEmpty(),
                    subtitles = e.optJSONArray("subtitles")?.let(::parseSubtitles).orEmpty(),
                    intro = e.optJSONObject("intro")?.let(::parseIntro),
                    archive = e.optJSONObject("archive")?.let(::parseArchive),
                )
            }
            out += VodSeason(
                id = s.str("id") ?: "$itemLocalId-s$number",
                number = number,
                title = s.str("title") ?: "$number. Sezon",
                episodes = eps.sortedBy { it.number },
            )
        }
        return out.sortedBy { it.number }
    }

    fun parseStreams(arr: JSONArray): List<VodStream> {
        val out = ArrayList<VodStream>()
        for (i in 0 until arr.length()) {
            val v = arr.opt(i)
            when (v) {
                is String -> if (isHttp(v)) out += VodStream(v)
                is JSONObject -> {
                    val url = v.str("url") ?: continue
                    if (!isHttp(url)) continue
                    val headers = v.optJSONObject("headers")?.let { h -> h.keys().asSequence().associateWith { h.optString(it) } }.orEmpty()
                    out += VodStream(url, v.str("label"), v.str("format"), headers)
                }
            }
        }
        return out
    }

    fun parseSubtitles(arr: JSONArray): List<VodSubtitle> {
        val out = ArrayList<VodSubtitle>()
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i) ?: continue
            val url = v.str("url") ?: continue
            if (!isHttp(url)) continue
            out += VodSubtitle(url, v.str("lang") ?: v.str("language"), v.str("label"), v.str("format"))
        }
        return out
    }

    private fun parseIntro(o: JSONObject): IntroRange? {
        val s = o.optDoubleOrNull("start") ?: return null
        val e = o.optDoubleOrNull("end") ?: return null
        return IntroRange((s * 1000).toLong(), (e * 1000).toLong()).takeIf { it.valid }
    }

    private fun parseArchive(o: JSONObject): ArchiveRef? {
        val id = o.str("id")
        val q = o.str("query")
        return if (id == null && q == null) null else ArchiveRef(id, q)
    }

    private fun parseAdded(v: Any?): Long = when (v) {
        is Number -> v.toLong()
        is String -> parseIsoDate(v)
        else -> 0L
    }

    /** "2024-05-01" / "2024-05-01T10:00:00Z" → ms (UTC); okunamazsa 0. */
    fun parseIsoDate(s: String): Long = runCatching {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?)?""").find(s.trim()) ?: return 0L
        val g = m.groupValues
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        cal.clear()
        cal.set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].toIntOrNull() ?: 0, g[5].toIntOrNull() ?: 0, g[6].toIntOrNull() ?: 0)
        cal.timeInMillis
    }.getOrDefault(0L)

    // ---- yazma (önbellek) ----

    fun encodeCatalog(items: List<VodItem>): String {
        val arr = JSONArray()
        items.forEach { arr.put(encodeItem(it)) }
        return JSONObject().put("version", 1).put("items", arr).toString()
    }

    private fun encodeItem(it: VodItem): JSONObject {
        val o = JSONObject()
        o.put("id", it.id.substringAfter(':'))
        o.put("title", it.title)
        o.put("kind", if (it.kind == VodKind.SERIES) "series" else "movie")
        it.originalTitle?.let { v -> o.put("originalTitle", v) }
        it.year?.let { v -> o.put("year", v) }
        it.overview?.let { v -> o.put("overview", v) }
        if (it.genres.isNotEmpty()) o.put("genres", JSONArray(it.genres.map { g -> g.name }))
        it.posterUrl?.let { v -> o.put("poster", v) }
        it.backdropUrl?.let { v -> o.put("backdrop", v) }
        it.rating?.let { v -> o.put("rating", v) }
        it.runtimeMin?.let { v -> o.put("runtime", v) }
        if (it.cast.isNotEmpty()) o.put("cast", JSONArray(it.cast))
        it.license?.let { v -> o.put("license", v) }
        it.credit?.let { v -> o.put("credit", v) }
        it.featured?.let { v -> o.put("featured", v) }
        if (it.addedAt > 0) o.put("added", it.addedAt)
        if (it.popularity > 0) o.put("popularity", it.popularity)
        it.tmdbId?.let { v -> o.put("tmdbId", v) }
        if (it.streams.isNotEmpty()) o.put("streams", encodeStreams(it.streams))
        if (it.subtitles.isNotEmpty()) o.put("subtitles", encodeSubs(it.subtitles))
        it.intro?.let { v -> o.put("intro", encodeIntro(v)) }
        it.archive?.let { v -> o.put("archive", encodeArchive(v)) }
        if (it.seasons.isNotEmpty()) {
            val sa = JSONArray()
            it.seasons.forEach { s ->
                val ea = JSONArray()
                s.episodes.forEach { e ->
                    val eo = JSONObject().put("id", e.id.substringAfter(':')).put("number", e.number).put("title", e.title)
                    e.overview?.let { v -> eo.put("overview", v) }
                    e.runtimeMin?.let { v -> eo.put("runtime", v) }
                    e.thumbUrl?.let { v -> eo.put("thumb", v) }
                    if (e.streams.isNotEmpty()) eo.put("streams", encodeStreams(e.streams))
                    if (e.subtitles.isNotEmpty()) eo.put("subtitles", encodeSubs(e.subtitles))
                    e.intro?.let { v -> eo.put("intro", encodeIntro(v)) }
                    e.archive?.let { v -> eo.put("archive", encodeArchive(v)) }
                    ea.put(eo)
                }
                sa.put(JSONObject().put("id", s.id).put("number", s.number).put("title", s.title).put("episodes", ea))
            }
            o.put("seasons", sa)
        }
        return o
    }

    private fun encodeStreams(list: List<VodStream>) = JSONArray().apply {
        list.forEach { s ->
            val o = JSONObject().put("url", s.url)
            s.label?.let { o.put("label", it) }
            s.format?.let { o.put("format", it) }
            if (s.headers.isNotEmpty()) o.put("headers", JSONObject(s.headers))
            put(o)
        }
    }

    private fun encodeSubs(list: List<VodSubtitle>) = JSONArray().apply {
        list.forEach { s ->
            val o = JSONObject().put("url", s.url)
            s.language?.let { o.put("lang", it) }
            s.label?.let { o.put("label", it) }
            s.format?.let { o.put("format", it) }
            put(o)
        }
    }

    private fun encodeIntro(r: IntroRange) = JSONObject().put("start", r.startMs / 1000.0).put("end", r.endMs / 1000.0)

    private fun encodeArchive(a: ArchiveRef) = JSONObject().apply {
        a.identifier?.let { put("id", it) }
        a.query?.let { put("query", it) }
    }

    // ---- yardımcılar ----

    fun slug(s: String): String = VodText.normTitle(s).replace(' ', '-')

    private fun isHttp(u: String) = u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true)
}
