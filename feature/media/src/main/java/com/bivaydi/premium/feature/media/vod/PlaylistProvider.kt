package com.bivaydi.premium.feature.media.vod

import com.bivaydi.premium.feature.media.iptv.IptvCatalog
import com.bivaydi.premium.feature.media.iptv.M3uEntry
import com.bivaydi.premium.feature.media.iptv.M3uParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Kullanıcının yasal VOD listesi: M3U (group-title = kategori/tür; "Ad S01E02" adlar diziye toplanır) ya da [VodJson] şemasında
 * JSON. Liste adresi kullanıcının sorumluluğundadır; uygulama hiçbir liste önermez ya da aramaz.
 */
class PlaylistProvider(
    override val config: VodSourceConfig,
    private val http: HttpFetcher,
) : VodProvider {

    override suspend fun catalog(): List<VodItem> = withContext(Dispatchers.IO) {
        val headers = if (config.token.isNotBlank()) mapOf("Authorization" to "Bearer ${config.token}") else emptyMap()
        parse(http.get(config.url.trim(), headers), config.url.trim(), config.id)
    }

    override suspend fun test(): String {
        val items = catalog()
        if (items.isEmpty()) error("Listede oynatılabilir içerik yok")
        val series = items.count { it.kind == VodKind.SERIES }
        return "${items.size - series} film · $series dizi"
    }

    companion object {
        /** İçerik JSON mu M3U mu, kendiliğinden anlar. */
        fun parse(text: String, baseUrl: String?, sourceId: String): List<VodItem> {
            val t = text.trimStart().removePrefix("﻿")
            return if (t.startsWith("{") || t.startsWith("[")) VodJson.parseCatalog(t, sourceId)
            else fromM3u(M3uParser.parse(t, baseUrl), sourceId)
        }

        private val EPISODE = Regex("""^(.*?)[\s._\-:|]*\b[Ss](\d{1,2})\s*[._ ]?\s*[Ee](\d{1,3})\b[\s._\-:|]*(.*)$""")
        private val YEAR = Regex("""[(\[]\s*((?:18|19|20)\d{2})\s*[)\]]""")

        data class ParsedName(val title: String, val year: Int?, val season: Int?, val episode: Int?, val episodeTitle: String?)

        /** "Dizi Adı S01E02 Bölüm Adı" → dizi/sezon/bölüm; "Film (1968)" → ad + yıl. */
        fun parseName(raw: String): ParsedName {
            var name = IptvCatalog.displayName(raw)
            val year = YEAR.find(name)?.groupValues?.get(1)?.toIntOrNull()
            name = name.replace(YEAR, " ").replace(Regex("""\s+"""), " ").trim()
            val m = EPISODE.find(name)
            if (m != null) {
                val title = m.groupValues[1].trim().trim('-', ':', '|', '.', ' ')
                if (title.isNotEmpty()) {
                    return ParsedName(
                        title, year, m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                        m.groupValues[4].trim().trim('-', ':', '|', '.', ' ').ifEmpty { null },
                    )
                }
            }
            return ParsedName(name, year, null, null, null)
        }

        private fun headersOf(e: M3uEntry): Map<String, String> = buildMap {
            e.userAgent?.let { put("User-Agent", it) }
            e.referrer?.let { put("Referer", it) }
        }

        fun fromM3u(entries: List<M3uEntry>, sourceId: String): List<VodItem> {
            val movies = LinkedHashMap<String, VodItem>()
            data class SeriesAcc(val title: String, var logo: String?, val groups: LinkedHashSet<String>, val eps: ArrayList<VodEpisode>)
            val series = LinkedHashMap<String, SeriesAcc>()
            for (e in entries) {
                val p = parseName(e.rawName.takeIf { it.isNotBlank() } ?: e.tvgName.orEmpty())
                val stream = VodStream(e.url, headers = headersOf(e))
                if (p.season != null && p.episode != null) {
                    val sKey = VodJson.slug(p.title)
                    val acc = series.getOrPut(sKey) { SeriesAcc(p.title, e.logo, LinkedHashSet(), ArrayList()) }
                    if (acc.logo == null) acc.logo = e.logo
                    acc.groups += e.groups
                    val epId = "$sourceId:$sKey-s${p.season}e${p.episode}"
                    val existing = acc.eps.indexOfFirst { it.id == epId }
                    if (existing >= 0) {
                        // Aynı bölümün ikinci adresi → yedek
                        acc.eps[existing] = acc.eps[existing].let { it.copy(streams = it.streams + stream) }
                    } else {
                        acc.eps += VodEpisode(
                            id = epId, seasonNumber = p.season, number = p.episode,
                            title = p.episodeTitle ?: "${p.episode}. Bölüm", thumbUrl = e.logo, streams = listOf(stream),
                        )
                    }
                } else {
                    val key = VodText.matchKey(p.title, p.year)
                    val prev = movies[key]
                    movies[key] = prev?.copy(streams = prev.streams + stream) ?: VodItem(
                        id = "$sourceId:${VodJson.slug(p.title)}${p.year?.let { "-$it" } ?: ""}",
                        sourceId = sourceId,
                        title = p.title,
                        year = p.year,
                        genres = VodGenre.fromLabels(e.groups),
                        posterUrl = e.logo,
                        streams = listOf(stream),
                        credit = "Kendi listen",
                    )
                }
            }
            val seriesItems = series.map { (key, acc) ->
                val seasons = acc.eps.groupBy { it.seasonNumber }.toSortedMap().map { (n, eps) ->
                    VodSeason(id = "$key-s$n", number = n, title = "$n. Sezon", episodes = eps.sortedBy { it.number })
                }
                VodItem(
                    id = "$sourceId:$key",
                    sourceId = sourceId,
                    title = acc.title,
                    kind = VodKind.SERIES,
                    genres = VodGenre.fromLabels(acc.groups.toList()),
                    posterUrl = acc.logo,
                    seasons = seasons,
                    credit = "Kendi listen",
                )
            }
            return movies.values.toList() + seriesItems
        }
    }
}
