package com.bivaydi.premium.feature.media.music

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.bivaydi.premium.feature.media.web.BrowserRequests
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * İsteğe bağlı Spotify Web API (kitaplık, çalma listeleri, arama, "Spotify'da çal").
 * Kullanıcı kendi Client ID'sini girer (Ayarlar → Müzik → Kaynaklar → Spotify); Authorization Code + PKCE,
 * yönlendirme `bivaydi://spotify` uygulama içi oturum penceresinde yakalanır ([SpotifyAuthDialog]).
 * Client ID ve jetonlar yalnız bu cihazda (özel tercih dosyası); koda hiçbir anahtar gömülmez, günlüğe yazılmaz.
 */
object SpotifyWeb {
    private const val PREFS = "bivaydi_spotify_web"
    private const val API = "https://api.spotify.com/v1"
    private const val TOKEN_URL = "https://accounts.spotify.com/api/token"

    data class Status(val clientId: String = "", val connected: Boolean = false, val user: String? = null)

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()
    @Volatile private var loaded = false

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(ctx)
        _status.value = Status(p.getString("client_id", "").orEmpty(), !p.getString("refresh", null).isNullOrEmpty(), p.getString("user", null))
    }

    fun setClientId(ctx: Context, id: String) {
        val t = id.trim()
        // Kimlik değişirse eski jetonlar geçersiz.
        prefs(ctx).edit().putString("client_id", t).remove("access").remove("refresh").remove("expires").remove("user").apply()
        _status.value = Status(t, false, null)
    }

    fun disconnect(ctx: Context) {
        prefs(ctx).edit().remove("access").remove("refresh").remove("expires").remove("user").apply()
        _status.value = _status.value.copy(connected = false, user = null)
    }

    /** Yeni oturum açma: PKCE doğrulayıcısı + durum kaydedilir, yetkilendirme adresi döner. Client ID yoksa null. */
    fun beginAuth(ctx: Context): String? {
        load(ctx)
        val id = _status.value.clientId.takeIf { SpotifyLinks.isValidClientId(it) } ?: return null
        val verifier = SpotifyLinks.newVerifier()
        val state = UUID.randomUUID().toString()
        prefs(ctx).edit().putString("verifier", verifier).putString("state", state).apply()
        return SpotifyLinks.authorizeUrl(id, SpotifyLinks.challenge(verifier), state)
    }

    /** Yönlendirme adresi geldi: kodu jetona çevirir. Başarısızsa kullanıcıya gösterilecek kısa neden. */
    suspend fun completeAuth(ctx: Context, redirectUrl: String): String? = withContext(Dispatchers.IO) {
        val params = SpotifyLinks.parseRedirect(redirectUrl) ?: return@withContext "Geçersiz yönlendirme"
        params["error"]?.let { return@withContext if (it == "access_denied") "İzin verilmedi" else "Spotify: $it" }
        val p = prefs(ctx)
        if (params["state"] != p.getString("state", null)) return@withContext "Oturum doğrulanamadı, yeniden deneyin"
        val code = params["code"] ?: return@withContext "Kod alınamadı"
        val verifier = p.getString("verifier", null) ?: return@withContext "Oturum süresi doldu, yeniden deneyin"
        val form = SpotifyLinks.tokenForm(
            mapOf(
                "grant_type" to "authorization_code", "code" to code, "redirect_uri" to SpotifyLinks.REDIRECT_URI,
                "client_id" to _status.value.clientId, "code_verifier" to verifier,
            ),
        )
        val (http, body) = runCatching { request("POST", TOKEN_URL, null, form, "application/x-www-form-urlencoded") }
            .getOrElse { return@withContext "Ağ hatası" }
        val tok = SpotifyWebParse.token(body)
        if (http !in 200..299 || tok == null) return@withContext "Jeton alınamadı (HTTP $http) — Redirect URI'nin ${SpotifyLinks.REDIRECT_URI} olduğundan emin olun"
        save(ctx, tok)
        p.edit().remove("verifier").remove("state").apply()
        val me = runCatching { get(ctx, "/me") }.getOrNull()
        val user = me?.let { SpotifyWebParse.displayName(it) }
        p.edit().putString("user", user).apply()
        _status.value = _status.value.copy(connected = true, user = user)
        null
    }

    private fun save(ctx: Context, t: SpotifyToken) {
        val e = prefs(ctx).edit()
            .putString("access", t.access)
            .putLong("expires", System.currentTimeMillis() + (t.expiresInSec - 60).coerceAtLeast(60) * 1000)
        if (t.refresh != null) e.putString("refresh", t.refresh)
        e.apply()
    }

    /** Geçerli erişim jetonu (gerekirse yenilenir). Bağlı değilse null. */
    private fun accessToken(ctx: Context, forceRefresh: Boolean = false): String? {
        load(ctx)
        val p = prefs(ctx)
        val access = p.getString("access", null)
        if (!forceRefresh && access != null && System.currentTimeMillis() < p.getLong("expires", 0L)) return access
        val refresh = p.getString("refresh", null) ?: return null
        val form = SpotifyLinks.tokenForm(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to _status.value.clientId))
        val (http, body) = request("POST", TOKEN_URL, null, form, "application/x-www-form-urlencoded")
        val tok = SpotifyWebParse.token(body)
        if (http == 400) { disconnect(ctx); return null } // yenileme jetonu iptal edilmiş
        if (http !in 200..299 || tok == null) return null
        save(ctx, tok)
        return tok.access
    }

    /** Kimlik doğrulamalı GET (401'de bir kez yenileyip tekrar dener). Hata → istisna. */
    private fun get(ctx: Context, path: String): String {
        var token = accessToken(ctx) ?: error("bağlı değil")
        var (http, body) = request("GET", API + path, token, null, null)
        if (http == 401) {
            token = accessToken(ctx, forceRefresh = true) ?: error("oturum süresi doldu")
            val r = request("GET", API + path, token, null, null)
            http = r.first; body = r.second
        }
        if (http !in 200..299) error("HTTP $http")
        return body
    }

    suspend fun playlists(ctx: Context): List<SpotifyItem> = withContext(Dispatchers.IO) {
        runCatching { SpotifyWebParse.playlists(get(ctx, "/me/playlists?limit=50")) }.getOrDefault(emptyList())
    }

    suspend fun likedTracks(ctx: Context): List<SpotifyItem> = withContext(Dispatchers.IO) {
        runCatching { SpotifyWebParse.savedTracks(get(ctx, "/me/tracks?limit=50")) }.getOrDefault(emptyList())
    }

    suspend fun recent(ctx: Context): List<SpotifyItem> = withContext(Dispatchers.IO) {
        runCatching { SpotifyWebParse.savedTracks(get(ctx, "/me/player/recently-played?limit=30")) }.getOrDefault(emptyList())
    }

    suspend fun albums(ctx: Context): List<SpotifyItem> = withContext(Dispatchers.IO) {
        runCatching { SpotifyWebParse.savedAlbums(get(ctx, "/me/albums?limit=50")) }.getOrDefault(emptyList())
    }

    suspend fun search(ctx: Context, q: String): Result<List<SpotifyItem>> = withContext(Dispatchers.IO) {
        runCatching {
            SpotifyWebParse.search(get(ctx, "/search?type=track,artist,album,playlist&limit=12&q=" + SpotifyLinks.enc(q)))
        }
    }

    /**
     * "Spotify'da çal": Web API ile etkin (ya da ilk uygun) cihazda başlatır (Premium gerekir). Olmazsa öğe Spotify
     * uygulamasında açılır (derin bağlantı) ve 2,5 sn sonra bir kez daha denenir. Kullanıcıya gösterilecek sonuç döner.
     */
    suspend fun play(ctx: Context, uri: String): String = withContext(Dispatchers.IO) {
        if (!_status.value.connected) {
            withContext(Dispatchers.Main) { SpotifyApp.open(ctx, uri) }
            return@withContext "Spotify'da açıldı"
        }
        val first = runCatching { tryPlay(ctx, uri) }.getOrDefault(-1)
        if (first in 200..299) return@withContext "Spotify'da çalıyor"
        if (first == 403) {
            withContext(Dispatchers.Main) { SpotifyApp.open(ctx, uri) }
            return@withContext "Uzaktan başlatma Premium ister — Spotify'da açıldı"
        }
        withContext(Dispatchers.Main) { SpotifyApp.open(ctx, uri) }
        delay(2_500)
        val second = runCatching { tryPlay(ctx, uri) }.getOrDefault(-1)
        if (second in 200..299) "Spotify'da çalıyor" else "Spotify'da açıldı — oynatmak için dokunun"
    }

    private fun tryPlay(ctx: Context, uri: String): Int {
        val token = accessToken(ctx) ?: return 401
        val body = SpotifyWebParse.playBody(uri)
        val (http, _) = request("PUT", "$API/me/player/play", token, body, "application/json")
        if (http != 404) return http
        // Etkin cihaz yok: listeden uygun cihazı seçip ona çal.
        val (dh, devices) = request("GET", "$API/me/player/devices", token, null, null)
        val id = if (dh in 200..299) SpotifyWebParse.pickDevice(devices) else null
        id ?: return 404
        return request("PUT", "$API/me/player/play?device_id=" + SpotifyLinks.enc(id), token, body, "application/json").first
    }

    /** Basit HTTP (yanıt ≤ 2 MB). (durum kodu, gövde) */
    private fun request(method: String, url: String, bearer: String?, body: String?, contentType: String?): Pair<Int, String> {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = 12_000
            bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", contentType ?: "application/json")
            } else if (method == "PUT") {
                doOutput = true
                setRequestProperty("Content-Length", "0")
            }
        }
        try {
            if (body != null) c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val out = ByteArrayOutputStream()
            stream?.use { s ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = s.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                    if (out.size() > 2 * 1024 * 1024) break
                }
            }
            return code to out.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }
}

/** Yüklü Spotify uygulaması: açma ve `spotify:` derin bağlantıları. Kurulu değilse web (uygulama içi tarayıcı). */
object SpotifyApp {
    fun installed(ctx: Context): Boolean =
        runCatching { ctx.packageManager.getLaunchIntentForPackage(SpotifyLinks.PACKAGE) != null }.getOrDefault(false)

    /** [uri] `spotify:…` (null → yalnız uygulamayı aç). */
    fun open(ctx: Context, uri: String? = null): Boolean {
        if (installed(ctx)) {
            val i = if (uri == null) ctx.packageManager.getLaunchIntentForPackage(SpotifyLinks.PACKAGE)
            else Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(SpotifyLinks.PACKAGE)
                .putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://" + ctx.packageName))
            if (i != null && runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return true
        }
        val web = uri?.let { SpotifyLinks.webUrlOf(it) } ?: "https://open.spotify.com/"
        BrowserRequests.open(web)
        return false
    }

    fun search(ctx: Context, q: String): Boolean =
        if (installed(ctx)) open(ctx, SpotifyLinks.searchUri(q)) else { BrowserRequests.open(SpotifyLinks.searchWebUrl(q)); false }
}
