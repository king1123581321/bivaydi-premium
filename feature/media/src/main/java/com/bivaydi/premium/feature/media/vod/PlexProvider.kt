package com.bivaydi.premium.feature.media.vod

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Kullanıcının kendi Plex Media Server'ı (yerel ağ adresi, ör. http://192.168.1.20:32400). Yetki: `X-Plex-Token`.
 * Uç noktalar: `/library/sections` (film/dizi kitaplıkları), `/library/sections/{key}/all`, `/library/metadata/{id}/children`
 * (sezon → bölüm), `/library/metadata/{id}` (dosya parçası + altyazılar). Oynatma: parça anahtarı `/library/parts/…` (özgün dosya),
 * yedek: `/video/:/transcode/universal/start.m3u8` (sunucuda HLS'e dönüştürme).
 */
class PlexProvider(
    override val config: VodSourceConfig,
    private val http: HttpFetcher,
) : VodProvider {
    private val server = normalizeServer(config.url)
    private val headers = mapOf(
        "X-Plex-Token" to config.token,
        "Accept" to "application/json",
        "X-Plex-Client-Identifier" to CLIENT_ID,
        "X-Plex-Product" to "bivaydi premium",
    )

    private fun get(path: String): String = http.get(server + path, headers)

    override suspend fun catalog(): List<VodItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<VodItem>()
        for ((key, type) in parseSections(get("/library/sections"))) {
            if (type != "movie" && type != "show") continue
            out += parseMetadataList(get("/library/sections/$key/all"), config.id, server, config.token)
        }
        out
    }

    override suspend fun seasons(item: VodItem): List<VodSeason> = withContext(Dispatchers.IO) {
        parseSeasons(get("/library/metadata/${local(item.id)}/children"))
    }

    override suspend fun episodes(item: VodItem, season: VodSeason): List<VodEpisode> = withContext(Dispatchers.IO) {
        parseEpisodes(get("/library/metadata/${season.id}/children"), config.id, server, config.token, season.number)
    }

    override suspend fun streamUrls(item: VodItem, episode: VodEpisode?): List<VodStream> = withContext(Dispatchers.IO) {
        val rk = local(episode?.id ?: item.id)
        val part = runCatching { parsePart(get("/library/metadata/$rk")) }.getOrNull()
        buildList {
            part?.let { p -> p.key?.let { k -> add(VodStream(withToken("$server$k", config.token), "Özgün dosya", p.container)) } }
            add(VodStream(transcodeUrl(server, rk, config.token), "Sunucuda dönüştürülmüş (HLS)", "hls"))
        }
    }

    override suspend fun subtitles(item: VodItem, episode: VodEpisode?): List<VodSubtitle> = withContext(Dispatchers.IO) {
        val rk = local(episode?.id ?: item.id)
        runCatching { parsePart(get("/library/metadata/$rk"))?.subtitles?.map { s -> s.copy(url = withToken(server + s.url, config.token)) } }
            .getOrNull().orEmpty()
    }

    override suspend fun test(): String = withContext(Dispatchers.IO) {
        val mc = JSONObject(get("/identity")).optJSONObject("MediaContainer")
        val ver = mc?.str("version")
        val libs = parseSections(get("/library/sections")).count { it.second == "movie" || it.second == "show" }
        listOfNotNull("Plex", ver, "$libs kitaplık").joinToString(" · ")
    }

    /** Dosya parçası: anahtar (`/library/parts/…`), kap (mkv/mp4) ve harici altyazılar (göreli adres). */
    data class PlexPart(val key: String?, val container: String?, val subtitles: List<VodSubtitle>)

    companion object {
        const val CLIENT_ID = "bivaydi-premium-dilink"

        fun local(globalId: String) = globalId.substringAfter(':')

        fun withToken(url: String, token: String) = url + (if ('?' in url) "&" else "?") + "X-Plex-Token=" + enc(token)

        fun imageUrl(server: String, path: String?, token: String, w: Int, h: Int): String? {
            val p = path?.takeIf { it.isNotBlank() } ?: return null
            return "$server/photo/:/transcode?width=$w&height=$h&minSize=1&upscale=1&url=${enc(p)}&X-Plex-Token=${enc(token)}"
        }

        fun transcodeUrl(server: String, ratingKey: String, token: String): String =
            "$server/video/:/transcode/universal/start.m3u8?path=${enc("/library/metadata/$ratingKey")}" +
                "&mediaIndex=0&partIndex=0&protocol=hls&fastSeek=1&directPlay=0&directStream=1&videoQuality=100" +
                "&maxVideoBitrate=8000&location=lan&X-Plex-Platform=Android&X-Plex-Product=${enc("bivaydi premium")}" +
                "&X-Plex-Client-Identifier=$CLIENT_ID&X-Plex-Token=${enc(token)}"

        /** `/library/sections` → (anahtar, tür) çiftleri. */
        fun parseSections(json: String): List<Pair<String, String>> =
            JSONObject(json).optJSONObject("MediaContainer")?.optJSONArray("Directory").objects()
                .mapNotNull { d -> d.str("key")?.let { k -> k to (d.str("type") ?: "") } }

        private fun JSONObject.metadata() = optJSONObject("MediaContainer")?.optJSONArray("Metadata").objects()

        private fun tags(o: JSONObject, k: String) = o.optJSONArray(k).objects().mapNotNull { it.str("tag") }

        fun parseMetadataList(json: String, sourceId: String, server: String, token: String): List<VodItem> =
            JSONObject(json).metadata().mapNotNull { m ->
                val rk = m.str("ratingKey") ?: return@mapNotNull null
                val title = m.str("title") ?: return@mapNotNull null
                val kind = when (m.str("type")) {
                    "movie" -> VodKind.MOVIE
                    "show" -> VodKind.SERIES
                    else -> return@mapNotNull null
                }
                VodItem(
                    id = "$sourceId:$rk",
                    sourceId = sourceId,
                    title = title,
                    kind = kind,
                    originalTitle = m.str("originalTitle")?.takeIf { it != title },
                    year = m.optIntOrNull("year"),
                    overview = m.str("summary"),
                    genres = VodGenre.fromLabels(tags(m, "Genre")),
                    posterUrl = imageUrl(server, m.str("thumb"), token, 400, 600),
                    backdropUrl = imageUrl(server, m.str("art"), token, 1280, 720),
                    rating = (m.optDoubleOrNull("audienceRating") ?: m.optDoubleOrNull("rating"))?.takeIf { it in 0.0..10.0 },
                    runtimeMin = m.optLongOrNull("duration")?.let { (it / 60_000L).toInt() }?.takeIf { it > 0 },
                    cast = tags(m, "Role").take(10),
                    credit = "Kendi arşivin · Plex",
                    addedAt = (m.optLongOrNull("addedAt") ?: 0L) * 1000L,
                )
            }

        fun parseSeasons(json: String): List<VodSeason> =
            JSONObject(json).metadata().filter { it.str("type") == "season" }.mapIndexedNotNull { i, m ->
                val rk = m.str("ratingKey") ?: return@mapIndexedNotNull null
                val n = m.optIntOrNull("index") ?: (i + 1)
                VodSeason(id = rk, number = n, title = m.str("title") ?: "$n. Sezon")
            }.sortedBy { it.number }

        fun parseEpisodes(json: String, sourceId: String, server: String, token: String, seasonNumber: Int): List<VodEpisode> =
            JSONObject(json).metadata().filter { it.str("type") == "episode" }.mapIndexedNotNull { i, m ->
                val rk = m.str("ratingKey") ?: return@mapIndexedNotNull null
                val n = m.optIntOrNull("index") ?: (i + 1)
                VodEpisode(
                    id = "$sourceId:$rk",
                    seasonNumber = m.optIntOrNull("parentIndex") ?: seasonNumber,
                    number = n,
                    title = m.str("title") ?: "$n. Bölüm",
                    overview = m.str("summary"),
                    runtimeMin = m.optLongOrNull("duration")?.let { (it / 60_000L).toInt() }?.takeIf { it > 0 },
                    thumbUrl = imageUrl(server, m.str("thumb"), token, 480, 270),
                )
            }.sortedBy { it.number }

        /** `/library/metadata/{id}` → ilk ortamın ilk parçası. Altyazı adresleri göreli döner (belirteç çağıranda eklenir). */
        fun parsePart(json: String): PlexPart? {
            val m = JSONObject(json).metadata().firstOrNull() ?: return null
            val part = m.optJSONArray("Media").objects().firstOrNull()?.optJSONArray("Part").objects().firstOrNull() ?: return null
            val subs = part.optJSONArray("Stream").objects()
                .filter { it.optInt("streamType", 0) == 3 && it.str("key") != null }
                .map { s ->
                    VodSubtitle(
                        url = s.str("key")!!,
                        language = s.str("languageCode") ?: s.str("language"),
                        label = s.str("displayTitle") ?: s.str("title"),
                        format = s.str("codec")?.lowercase()?.let { if (it == "subrip") "srt" else it },
                    )
                }
            return PlexPart(part.str("key"), part.str("container"), subs)
        }
    }
}
