package com.bivaydi.premium.feature.media.vod

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Kullanıcının kendi Jellyfin (ya da aynı API'yi konuşan Emby) sunucusu. Yetki: `X-Emby-Token` başlığı (Pano → API Anahtarları
 * ya da kullanıcı erişim belirteci). Kullanıcı: ayardaki ad/kimlik; boşsa ilk etkin kullanıcı.
 *
 * Uç noktalar: `/Users/{id}/Items` (katalog), `/Shows/{id}/Seasons`, `/Shows/{id}/Episodes?seasonId=` ,
 * oynatma `/Videos/{id}/stream?static=true` (özgün dosya) ve yedek `/Videos/{id}/master.m3u8` (sunucuda H.264/AAC'ye dönüştürme).
 * Giriş işaretleri: Jellyfin 10.10+ `/MediaSegments/{id}` ya da intro-skipper eklentisi `/Episode/{id}/IntroTimestamps` (isteğe bağlı).
 */
class JellyfinProvider(
    override val config: VodSourceConfig,
    private val http: HttpFetcher,
) : VodProvider {
    private val server = normalizeServer(config.url)
    private val headers = mapOf(
        "X-Emby-Token" to config.token,
        "Accept" to "application/json",
        "X-Emby-Authorization" to "MediaBrowser Client=\"bivaydi premium\", Device=\"DiLink\", DeviceId=\"bivaydi-dilink\", Version=\"2\", Token=\"${config.token}\"",
    )
    @Volatile private var userId: String? = null

    private fun get(path: String): String = http.get(server + path, headers)

    private fun uid(): String {
        userId?.let { return it }
        val want = config.user.trim()
        val id = when {
            HEX_ID.matches(want) -> want
            else -> runCatching { pickUser(get("/Users"), want) }.getOrNull()
                ?: runCatching { JSONObject(get("/Users/Me")).str("Id") }.getOrNull()
                ?: error("Kullanıcı bulunamadı")
        }
        userId = id
        return id
    }

    override suspend fun catalog(): List<VodItem> = withContext(Dispatchers.IO) {
        val u = uid()
        val json = get(
            "/Users/$u/Items?IncludeItemTypes=Movie,Series&Recursive=true" +
                "&Fields=Overview,Genres,ProductionYear,CommunityRating,RunTimeTicks,DateCreated,People,OriginalTitle" +
                "&EnableImageTypes=Primary,Backdrop&ImageTypeLimit=1&SortBy=DateCreated&SortOrder=Descending&Limit=3000",
        )
        parseItems(json, config.id, server, typeLabel())
    }

    override suspend fun seasons(item: VodItem): List<VodSeason> = withContext(Dispatchers.IO) {
        parseSeasons(get("/Shows/${local(item.id)}/Seasons?userId=${uid()}"))
    }

    override suspend fun episodes(item: VodItem, season: VodSeason): List<VodEpisode> = withContext(Dispatchers.IO) {
        parseEpisodes(
            get("/Shows/${local(item.id)}/Episodes?seasonId=${enc(season.id)}&userId=${uid()}&Fields=Overview"),
            config.id, server, season.number,
        )
    }

    override suspend fun streamUrls(item: VodItem, episode: VodEpisode?): List<VodStream> {
        val id = local(episode?.id ?: item.id)
        return streamsFor(server, id, config.token)
    }

    override suspend fun subtitles(item: VodItem, episode: VodEpisode?): List<VodSubtitle> = withContext(Dispatchers.IO) {
        val id = local(episode?.id ?: item.id)
        runCatching { parseExternalSubtitles(get("/Users/${uid()}/Items/$id"), server, id, config.token) }.getOrDefault(emptyList())
    }

    override suspend fun intro(item: VodItem, episode: VodEpisode?): IntroRange? = withContext(Dispatchers.IO) {
        val id = local(episode?.id ?: item.id)
        runCatching { parseMediaSegments(get("/MediaSegments/$id?includeSegmentTypes=Intro")) }.getOrNull()
            ?: runCatching { parseIntroSkipper(get("/Episode/$id/IntroTimestamps")) }.getOrNull()
    }

    override suspend fun test(): String = withContext(Dispatchers.IO) {
        val info = JSONObject(get("/System/Info/Public"))
        val name = info.str("ServerName") ?: typeLabel()
        val ver = info.str("Version")
        val u = uid()
        val count = runCatching {
            JSONObject(get("/Users/$u/Items?IncludeItemTypes=Movie,Series&Recursive=true&Limit=0")).optInt("TotalRecordCount", -1)
        }.getOrDefault(-1)
        listOfNotNull(name, ver?.let { "${typeLabel()} $it" }, if (count >= 0) "$count içerik" else null).joinToString(" · ")
    }

    private fun typeLabel() = if (config.type == VodSourceType.EMBY) "Emby" else "Jellyfin"

    companion object {
        private val HEX_ID = Regex("^[0-9a-fA-F]{32}$|^[0-9a-fA-F-]{36}$")
        private const val TICKS_PER_MIN = 600_000_000L
        private const val TICKS_PER_MS = 10_000L

        fun local(globalId: String) = globalId.substringAfter(':')

        /** `/Users` → ada uyan (büyük/küçük harf duyarsız) ya da ilk etkin, gizli olmayan kullanıcı. */
        fun pickUser(json: String, wanted: String): String? {
            val users = org.json.JSONArray(json).objects()
            val active = users.filter { u -> u.optJSONObject("Policy")?.optBoolean("IsDisabled", false) != true }
            return (active.firstOrNull { wanted.isNotEmpty() && it.str("Name").equals(wanted, ignoreCase = true) }
                ?: active.firstOrNull { it.optJSONObject("Policy")?.optBoolean("IsHidden", false) != true }
                ?: active.firstOrNull())?.str("Id")
        }

        fun imageUrl(server: String, id: String, type: String, tag: String?, maxWidth: Int? = null, maxHeight: Int? = null): String =
            buildString {
                append(server).append("/Items/").append(id).append("/Images/").append(type)
                if (type == "Backdrop") append("/0")
                append("?quality=85")
                maxWidth?.let { append("&maxWidth=").append(it) }
                maxHeight?.let { append("&maxHeight=").append(it) }
                tag?.let { append("&tag=").append(enc(it)) }
            }

        fun streamsFor(server: String, id: String, token: String): List<VodStream> = listOf(
            VodStream("$server/Videos/$id/stream?static=true&api_key=${enc(token)}", "Özgün dosya"),
            VodStream(
                "$server/Videos/$id/master.m3u8?api_key=${enc(token)}&MediaSourceId=$id&VideoCodec=h264&AudioCodec=aac,mp3" +
                    "&VideoBitrate=8000000&AudioBitrate=192000&MaxAudioChannels=2&TranscodingMaxAudioChannels=2&SegmentContainer=ts",
                "Sunucuda dönüştürülmüş (HLS)", "hls",
            ),
        )

        fun parseItems(json: String, sourceId: String, server: String, label: String = "Jellyfin"): List<VodItem> =
            JSONObject(json).optJSONArray("Items").objects().mapNotNull { o ->
                val id = o.str("Id") ?: return@mapNotNull null
                val name = o.str("Name") ?: return@mapNotNull null
                val kind = when (o.str("Type")) {
                    "Movie" -> VodKind.MOVIE
                    "Series" -> VodKind.SERIES
                    else -> return@mapNotNull null
                }
                val primaryTag = o.optJSONObject("ImageTags")?.str("Primary")
                val backdropTag = o.optJSONArray("BackdropImageTags")?.strings()?.firstOrNull()
                val genres = o.optJSONArray("Genres")?.strings().orEmpty()
                VodItem(
                    id = "$sourceId:$id",
                    sourceId = sourceId,
                    title = name,
                    kind = kind,
                    originalTitle = o.str("OriginalTitle")?.takeIf { it != name },
                    year = o.optIntOrNull("ProductionYear"),
                    overview = o.str("Overview"),
                    genres = VodGenre.fromLabels(genres),
                    posterUrl = if (primaryTag != null) imageUrl(server, id, "Primary", primaryTag, maxHeight = 600) else null,
                    backdropUrl = if (backdropTag != null) imageUrl(server, id, "Backdrop", backdropTag, maxWidth = 1280) else null,
                    rating = o.optDoubleOrNull("CommunityRating")?.takeIf { it in 0.0..10.0 },
                    runtimeMin = o.optLongOrNull("RunTimeTicks")?.let { (it / TICKS_PER_MIN).toInt() }?.takeIf { it > 0 },
                    cast = o.optJSONArray("People").objects().filter { it.str("Type") == "Actor" }.mapNotNull { it.str("Name") }.take(10),
                    credit = "Kendi arşivin · $label",
                    addedAt = o.str("DateCreated")?.let { VodJson.parseIsoDate(it) } ?: 0L,
                )
            }

        fun parseSeasons(json: String): List<VodSeason> =
            JSONObject(json).optJSONArray("Items").objects().mapIndexedNotNull { i, o ->
                val id = o.str("Id") ?: return@mapIndexedNotNull null
                val n = o.optIntOrNull("IndexNumber") ?: (i + 1)
                VodSeason(id = id, number = n, title = o.str("Name") ?: "$n. Sezon")
            }.sortedBy { it.number }

        fun parseEpisodes(json: String, sourceId: String, server: String, seasonNumber: Int): List<VodEpisode> =
            JSONObject(json).optJSONArray("Items").objects().mapIndexedNotNull { i, o ->
                val id = o.str("Id") ?: return@mapIndexedNotNull null
                val n = o.optIntOrNull("IndexNumber") ?: (i + 1)
                val tag = o.optJSONObject("ImageTags")?.str("Primary")
                VodEpisode(
                    id = "$sourceId:$id",
                    seasonNumber = o.optIntOrNull("ParentIndexNumber") ?: seasonNumber,
                    number = n,
                    title = o.str("Name") ?: "$n. Bölüm",
                    overview = o.str("Overview"),
                    runtimeMin = o.optLongOrNull("RunTimeTicks")?.let { (it / TICKS_PER_MIN).toInt() }?.takeIf { it > 0 },
                    thumbUrl = if (tag != null) imageUrl(server, id, "Primary", tag, maxWidth = 480) else null,
                )
            }.sortedBy { it.number }

        /** Öğe ayrıntısındaki harici metin altyazıları → WebVTT uç noktası. */
        fun parseExternalSubtitles(json: String, server: String, id: String, token: String): List<VodSubtitle> {
            val o = JSONObject(json)
            val source = o.optJSONArray("MediaSources").objects().firstOrNull()
            val msId = source?.str("Id") ?: id
            val streams = (source?.optJSONArray("MediaStreams") ?: o.optJSONArray("MediaStreams")).objects()
            return streams.filter { it.str("Type") == "Subtitle" && it.optBoolean("IsExternal", false) && it.optBoolean("IsTextSubtitleStream", true) }
                .mapNotNull { s ->
                    val idx = s.optIntOrNull("Index") ?: return@mapNotNull null
                    VodSubtitle(
                        url = "$server/Videos/$id/$msId/Subtitles/$idx/0/Stream.vtt?api_key=${enc(token)}",
                        language = s.str("Language"),
                        label = s.str("DisplayTitle") ?: s.str("Title"),
                        format = "vtt",
                    )
                }
        }

        /** Jellyfin 10.10 `/MediaSegments` → ilk Intro aralığı. */
        fun parseMediaSegments(json: String): IntroRange? =
            JSONObject(json).optJSONArray("Items").objects().firstOrNull { it.str("Type").equals("Intro", ignoreCase = true) }?.let {
                IntroRange((it.optLongOrNull("StartTicks") ?: 0L) / TICKS_PER_MS, (it.optLongOrNull("EndTicks") ?: 0L) / TICKS_PER_MS)
            }?.takeIf { it.valid }

        /** intro-skipper eklentisi: `{"Valid":true,"IntroStart":12.5,"IntroEnd":74.0}` (saniye). */
        fun parseIntroSkipper(json: String): IntroRange? {
            val o = JSONObject(json)
            if (!o.optBoolean("Valid", true)) return null
            val s = o.optDoubleOrNull("IntroStart") ?: return null
            val e = o.optDoubleOrNull("IntroEnd") ?: return null
            return IntroRange((s * 1000).toLong(), (e * 1000).toLong()).takeIf { it.valid }
        }
    }
}
