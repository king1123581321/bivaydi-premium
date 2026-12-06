package com.bivaydi.premium.feature.media.vod

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

/** HTTP GET soyutlaması (testlerde sahte yanıt). */
fun interface HttpFetcher {
    /** Gövdeyi metin olarak döner; 2xx dışı yanıtta [HttpStatusException] fırlatır. */
    fun get(url: String, headers: Map<String, String>): String
}

class HttpStatusException(val code: Int, url: String) : RuntimeException("HTTP $code")

/** Varsayılan HttpURLConnection istemcisi (OkHttp yok → küçük APK). Yönlendirmeleri (http↔https dahil) izler, gzip açar. */
object VodHttp : HttpFetcher {
    private const val MAX_BYTES = 16 * 1024 * 1024

    override fun get(url: String, headers: Map<String, String>): String {
        var current = url
        repeat(5) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 25_000
                instanceFollowRedirects = true
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("User-Agent", "bivaydi-premium")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    current = conn.getHeaderField("Location")?.let { URL(URL(current), it).toString() } ?: throw HttpStatusException(code, current)
                    return@repeat
                }
                if (code !in 200..299) throw HttpStatusException(code, current)
                val raw = conn.inputStream
                val input = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) GZIPInputStream(raw) else raw
                return input.use { readLimited(it) }.toString(Charsets.UTF_8)
            } finally {
                conn.disconnect()
            }
        }
        error("çok fazla yönlendirme")
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            out.write(buf, 0, r)
            if (out.size() > MAX_BYTES) error("yanıt çok büyük")
        }
        return out.toByteArray()
    }
}

internal fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

/** "http://host:8096/" → "http://host:8096"; şemasız girilirse http:// eklenir. */
internal fun normalizeServer(url: String): String {
    val t = url.trim().trimEnd('/')
    return if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "http://$t"
}

/** Kaynak türleri ("Kaynaklar" ekranı). */
enum class VodSourceType(val label: String) {
    CURATED("Küratörlü (kamu malı / açık lisans)"),
    INTERNET_ARCHIVE("Internet Archive"),
    JELLYFIN("Jellyfin"),
    EMBY("Emby"),
    PLEX("Plex"),
    PLAYLIST("Liste (M3U / JSON)"),
}

/**
 * Kullanıcının kaynak ayarı. [url] sunucu ya da liste adresi; [token] Jellyfin/Emby API anahtarı ya da Plex X-Plex-Token;
 * [user] Jellyfin/Emby kullanıcı adı ya da kimliği (boşsa ilk kullanıcı). Uygulamanın özel dizininde saklanır.
 */
data class VodSourceConfig(
    val id: String,
    val type: VodSourceType,
    val name: String,
    val url: String = "",
    val token: String = "",
    val user: String = "",
    val enabled: Boolean = true,
) {
    val builtIn: Boolean get() = type == VodSourceType.CURATED || type == VodSourceType.INTERNET_ARCHIVE

    companion object {
        val DEFAULTS = listOf(
            VodSourceConfig("curated", VodSourceType.CURATED, "Seçkiler"),
            VodSourceConfig("archive", VodSourceType.INTERNET_ARCHIVE, "Internet Archive"),
        )

        fun encodeList(list: List<VodSourceConfig>): String {
            val arr = JSONArray()
            list.forEach { c ->
                arr.put(
                    JSONObject().put("id", c.id).put("type", c.type.name).put("name", c.name).put("url", c.url)
                        .put("token", c.token).put("user", c.user).put("enabled", c.enabled),
                )
            }
            return JSONObject().put("v", 1).put("sources", arr).toString()
        }

        /**
         * Kaynak listesi. Asset `vod/vod_sources.json` de aynı biçimdedir:
         * `{"sources":[{"type":"JELLYFIN","name":"Evdeki sunucu","url":"http://192.168.1.10:8096","token":"…","user":"yasir"}]}`
         * (`type`: CURATED, INTERNET_ARCHIVE, JELLYFIN, EMBY, PLEX, PLAYLIST; `id` yoksa üretilir).
         */
        fun decodeList(json: String?): List<VodSourceConfig> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val t = json.trim()
                val arr = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("sources") ?: JSONArray()
                arr.objects().mapIndexedNotNull { i, o ->
                    val type = runCatching { VodSourceType.valueOf(o.str("type")!!.uppercase()) }.getOrNull() ?: return@mapIndexedNotNull null
                    VodSourceConfig(
                        id = o.str("id") ?: "${type.name.lowercase()}-$i-${(o.str("url") ?: "").hashCode().toUInt().toString(36)}",
                        type = type,
                        name = o.str("name") ?: type.label,
                        url = o.str("url") ?: "",
                        token = o.str("token") ?: "",
                        user = o.str("user") ?: "",
                        enabled = o.optBoolean("enabled", true),
                    )
                }
            }.getOrDefault(emptyList())
        }
    }
}

/**
 * İçerik sağlayıcı. Yalnız yasal kaynaklar: kamu malı / açık lisanslı kataloglar ve kullanıcının KENDİ sunucuları / listeleri.
 * Korsan kaynak, kazıyıcı ya da üçüncü taraf "eklenti" yoktur.
 */
interface VodProvider {
    val config: VodSourceConfig
    val id: String get() = config.id

    /** Katalog (film + dizi). Ağ hatasında istisna fırlatır (depo önbellekteki son listeyi korur). */
    suspend fun catalog(): List<VodItem>

    /** Sezonlar; satır içi sezonu olan öğelerde onları döner. */
    suspend fun seasons(item: VodItem): List<VodSeason> = item.seasons

    /** Sezonun bölümleri; satır içi bölümler varsa onlar. */
    suspend fun episodes(item: VodItem, season: VodSeason): List<VodEpisode> = season.episodes

    /** Oynatılabilir adresler (ilk = tercih edilen; sonrakiler "Başka kaynak dene" seçenekleri). */
    suspend fun streamUrls(item: VodItem, episode: VodEpisode?): List<VodStream> = episode?.streams ?: item.streams

    /** Harici altyazılar (gömülü olanlar oynatıcıda otomatik görünür). */
    suspend fun subtitles(item: VodItem, episode: VodEpisode?): List<VodSubtitle> = episode?.subtitles ?: item.subtitles

    /** Giriş (jenerik) işaretleri; yoksa null. */
    suspend fun intro(item: VodItem, episode: VodEpisode?): IntroRange? = episode?.intro ?: item.intro

    /** Bağlantı testi: kısa açıklama ("Jellyfin 10.9 · 124 içerik") ya da istisna. */
    suspend fun test(): String = "${catalog().size} içerik"
}
