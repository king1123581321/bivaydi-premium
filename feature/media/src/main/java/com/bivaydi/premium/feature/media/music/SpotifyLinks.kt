package com.bivaydi.premium.feature.media.music

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Spotify'ın saf yardımcıları (Android'siz; birim testli):
 *  - `spotify:` derin bağlantıları (uygulamada şarkı/albüm/liste/arama açma),
 *  - PKCE (Authorization Code + PKCE; istemci sırrı YOK),
 *  - Web API JSON → [SpotifyItem].
 * Client ID koda gömülmez; kullanıcı kendi uygulamasının kimliğini girer ([SpotifyWeb]).
 */
object SpotifyLinks {
    const val PACKAGE = "com.spotify.music"
    const val REDIRECT_URI = "bivaydi://spotify"
    const val SCOPES = "user-read-private user-library-read playlist-read-private playlist-read-collaborative " +
        "user-read-recently-played user-read-playback-state user-modify-playback-state"

    private val KINDS = setOf("track", "album", "playlist", "artist", "show", "episode")
    private val ID = Regex("^[A-Za-z0-9]{10,40}$")

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Uygulamada arama: `spotify:search:<sorgu>`. */
    fun searchUri(query: String): String = "spotify:search:" + enc(query.trim())

    /** Web'de arama (uygulama yoksa uygulama içi tarayıcı). */
    fun searchWebUrl(query: String): String = "https://open.spotify.com/search/" + enc(query.trim())

    /** `spotify:track:ID` → `https://open.spotify.com/track/ID` (uygulama yoksa web). */
    fun webUrlOf(uri: String): String? {
        val p = uri.split(':')
        if (p.size < 3 || p[0] != "spotify") return null
        if (p[1] == "search") return "https://open.spotify.com/search/" + p.drop(2).joinToString(":")
        if (p[1] !in KINDS || !ID.matches(p[2])) return null
        return "https://open.spotify.com/${p[1]}/${p[2]}"
    }

    /** `https://open.spotify.com/(intl-tr/)track/ID?si=…` ya da `spotify:track:ID` → `spotify:track:ID`; değilse null. */
    fun normalizeUri(input: String): String? {
        val t = input.trim()
        if (t.startsWith("spotify:")) {
            val p = t.split(':')
            return if (p.size >= 3 && p[1] in KINDS && ID.matches(p[2])) "spotify:${p[1]}:${p[2]}" else null
        }
        val m = Regex("^https?://open\\.spotify\\.com/(?:intl-[a-z]{2}/)?([a-z]+)/([A-Za-z0-9]+)").find(t) ?: return null
        val kind = m.groupValues[1]
        val id = m.groupValues[2]
        return if (kind in KINDS && ID.matches(id)) "spotify:$kind:$id" else null
    }

    // ------------------------------------------------------------------ PKCE

    private const val VERIFIER_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    fun newVerifier(random: SecureRandom = SecureRandom(), length: Int = 64): String =
        buildString(length) { repeat(length) { append(VERIFIER_CHARS[random.nextInt(VERIFIER_CHARS.length)]) } }

    /** S256: base64url(sha256(verifier)), dolgusuz. */
    fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun authorizeUrl(clientId: String, challenge: String, state: String): String =
        "https://accounts.spotify.com/authorize?response_type=code" +
            "&client_id=" + enc(clientId.trim()) +
            "&scope=" + enc(SCOPES) +
            "&redirect_uri=" + enc(REDIRECT_URI) +
            "&code_challenge_method=S256&code_challenge=" + enc(challenge) +
            "&state=" + enc(state)

    /** Yönlendirme adresinden (bivaydi://spotify?code=…&state=…) parametreler; bizim adresimiz değilse null. */
    fun parseRedirect(url: String): Map<String, String>? {
        if (!url.startsWith(REDIRECT_URI)) return null
        val q = url.substringAfter('?', "").substringBefore('#')
        if (q.isEmpty()) return emptyMap()
        return q.split('&').filter { it.contains('=') }.associate {
            val k = it.substringBefore('=')
            val v = java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8")
            k to v
        }
    }

    /** Client ID biçimi: 32 onaltılık karakter (Spotify geliştirici panosu). */
    fun isValidClientId(s: String): Boolean = Regex("^[0-9a-fA-F]{32}$").matches(s.trim())

    fun tokenForm(params: Map<String, String>): String = params.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
}

/** Spotify Web API'den listelenen öğe. [uri] `spotify:track:…` vb. */
data class SpotifyItem(
    val uri: String,
    val kind: String,
    val title: String,
    val subtitle: String,
    val imageUrl: String?,
    val durationMs: Long = 0L,
)

/** Jeton yanıtı (saf). */
data class SpotifyToken(val access: String, val refresh: String?, val expiresInSec: Long)

object SpotifyWebParse {
    fun token(json: String): SpotifyToken? = runCatching {
        val o = JSONObject(json)
        val a = o.optString("access_token")
        if (a.isNullOrEmpty()) null else SpotifyToken(a, o.optString("refresh_token").takeIf { it.isNotEmpty() }, o.optLong("expires_in", 3600L))
    }.getOrNull()

    private fun image(o: JSONObject?): String? {
        val arr = o?.optJSONArray("images") ?: return null
        if (arr.length() == 0) return null
        // En küçük ≥ 200px olanı seç (liste için yeterli, ağ dostu); yoksa ilki.
        var best: String? = null
        var bestW = Int.MAX_VALUE
        for (i in 0 until arr.length()) {
            val im = arr.optJSONObject(i) ?: continue
            val w = im.optInt("width", 0)
            val url = im.optString("url").takeIf { it.isNotEmpty() } ?: continue
            if (w in 200 until bestW) { best = url; bestW = w }
        }
        return best ?: arr.optJSONObject(0)?.optString("url")?.takeIf { it.isNotEmpty() }
    }

    private fun artists(o: JSONObject?): String {
        val arr = o?.optJSONArray("artists") ?: return ""
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotEmpty() } }.joinToString(", ")
    }

    fun track(o: JSONObject?): SpotifyItem? {
        o ?: return null
        val uri = o.optString("uri").takeIf { it.startsWith("spotify:track:") } ?: return null
        val album = o.optJSONObject("album")
        return SpotifyItem(uri, "track", o.optString("name"), artists(o), image(album), o.optLong("duration_ms", 0L))
    }

    fun album(o: JSONObject?): SpotifyItem? {
        o ?: return null
        val uri = o.optString("uri").takeIf { it.startsWith("spotify:album:") } ?: return null
        return SpotifyItem(uri, "album", o.optString("name"), artists(o), image(o))
    }

    fun playlist(o: JSONObject?): SpotifyItem? {
        o ?: return null
        val uri = o.optString("uri").takeIf { it.startsWith("spotify:playlist:") } ?: return null
        val owner = o.optJSONObject("owner")?.optString("display_name").orEmpty()
        val count = o.optJSONObject("tracks")?.optInt("total", -1) ?: -1
        val sub = listOfNotNull(owner.takeIf { it.isNotEmpty() }, if (count >= 0) "$count şarkı" else null).joinToString(" · ")
        return SpotifyItem(uri, "playlist", o.optString("name"), sub, image(o))
    }

    fun artist(o: JSONObject?): SpotifyItem? {
        o ?: return null
        val uri = o.optString("uri").takeIf { it.startsWith("spotify:artist:") } ?: return null
        return SpotifyItem(uri, "artist", o.optString("name"), "Sanatçı", image(o))
    }

    private fun items(json: String, key: String?, map: (JSONObject) -> SpotifyItem?): List<SpotifyItem> = runCatching {
        val root = JSONObject(json)
        val holder = if (key == null) root else root.optJSONObject(key) ?: return emptyList()
        val arr: JSONArray = holder.optJSONArray("items") ?: return emptyList()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(map) }
    }.getOrDefault(emptyList())

    /** GET /v1/me/playlists */
    fun playlists(json: String): List<SpotifyItem> = items(json, null) { playlist(it) }

    /** GET /v1/me/tracks ve /v1/me/player/recently-played: öğe { track: … } */
    fun savedTracks(json: String): List<SpotifyItem> = items(json, null) { track(it.optJSONObject("track")) }.distinctBy { it.uri }

    /** GET /v1/me/albums: öğe { album: … } */
    fun savedAlbums(json: String): List<SpotifyItem> = items(json, null) { album(it.optJSONObject("album")) }

    /** GET /v1/search?type=track,album,playlist,artist */
    fun search(json: String): List<SpotifyItem> =
        items(json, "tracks") { track(it) } + items(json, "artists") { artist(it) } +
            items(json, "albums") { album(it) } + items(json, "playlists") { playlist(it) }

    /** GET /v1/me → görünen ad. */
    fun displayName(json: String): String? = runCatching { JSONObject(json).optString("display_name").takeIf { it.isNotEmpty() } }.getOrNull()

    /** GET /v1/me/player/devices → kısıtsız ilk cihaz kimliği (etkin olan öncelikli). */
    fun pickDevice(json: String): String? = runCatching {
        val arr = JSONObject(json).optJSONArray("devices") ?: return null
        val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { !it.optBoolean("is_restricted", false) }
        (list.firstOrNull { it.optBoolean("is_active") } ?: list.firstOrNull())?.optString("id")?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** PUT /v1/me/player/play gövdesi: parça → uris, albüm/liste/sanatçı → context_uri. */
    fun playBody(uri: String): String = if (uri.startsWith("spotify:track:") || uri.startsWith("spotify:episode:")) {
        JSONObject().put("uris", JSONArray().put(uri)).toString()
    } else JSONObject().put("context_uri", uri).toString()
}
