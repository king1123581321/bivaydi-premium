package com.bivaydi.premium.feature.media

import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

/**
 * Spotify'ın "Cihaz yayın durumu" (Device Broadcast Status) yayınlarından türetilen çalan parça.
 * Bildirim erişimi GEREKMEZ; Spotify bu yayınları yalnız kullanıcı Spotify → Ayarlar → "Cihaz yayın durumu"nu
 * açtıysa gönderir. Saatler [positionAtMs] için `SystemClock.elapsedRealtime()` tabanlıdır (MediaController ile aynı).
 */
data class SpotifyNowPlaying(
    /** `spotify:track:…` (boş olabilir: yalnız oynatma durumu gelmiş, parça bilgisi henüz yok). */
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val playing: Boolean,
    val positionMs: Long,
    val positionAtMs: Long,
)

/** Saf (Android'siz) ayrıştırma + birleştirme; birim testli. */
object SpotifyBroadcast {
    const val PACKAGE = "com.spotify.music"
    const val ACTION_METADATA = "com.spotify.music.metadatachanged"
    const val ACTION_PLAYBACK = "com.spotify.music.playbackstatechanged"
    const val ACTION_QUEUE = "com.spotify.music.queuechanged"
    val ACTIONS = listOf(ACTION_METADATA, ACTION_PLAYBACK, ACTION_QUEUE)

    /**
     * `length` belgede saniye, pratikte milisaniye gelir. 15 000'den küçük değer saniye kabul edilir
     * (15 sn'den kısa parça pek yok; 15 000 sn ≈ 4 sa ise parça süresi olamaz).
     */
    internal const val SECONDS_THRESHOLD = 15_000L
    /** `timeSent` düzeltmesi yalnız bu kadar gecikmeye kadar uygulanır (saat kayması koruması). */
    internal const val MAX_SEND_DELAY_MS = 10_000L

    fun normalizeLengthMs(v: Long?): Long = when {
        v == null || v <= 0L -> 0L
        v < SECONDS_THRESHOLD -> v * 1000L
        else -> v
    }

    /**
     * Bir yayını önceki duruma uygular. [extras] intent ekleri (anahtar → değer).
     * Tanınmayan eylemde önceki durum döner.
     */
    fun reduce(prev: SpotifyNowPlaying?, action: String?, extras: Map<String, Any?>, nowElapsedMs: Long, nowWallMs: Long): SpotifyNowPlaying? =
        when (action) {
            ACTION_METADATA -> onMetadata(prev, extras, nowElapsedMs, nowWallMs)
            ACTION_PLAYBACK -> onPlayback(prev, extras, nowElapsedMs, nowWallMs)
            ACTION_QUEUE -> prev
            else -> prev
        }

    private fun onMetadata(prev: SpotifyNowPlaying?, x: Map<String, Any?>, now: Long, wall: Long): SpotifyNowPlaying? {
        val id = x.str("id").orEmpty()
        val title = x.str("track").orEmpty()
        if (id.isEmpty() && title.isEmpty()) return prev
        val sameTrack = prev != null && prev.trackId.isNotEmpty() && (prev.trackId == id || (id.isEmpty() && prev.title == title))
        // Parça bilgisinden önce gelen "yalnız oynatma durumu" (boş trackId) yeni parçaya devredilir.
        val inherit = prev != null && (sameTrack || (prev.trackId.isEmpty() && prev.title.isEmpty()))
        // Parça değişince (sonraki şarkı) çalma sürer: ek yoksa önceki çalma durumu korunur.
        val playing = x.bool("playing") ?: (prev?.playing ?: false)
        val reportedPos = x.num("playbackPosition")
        val (pos, at) = when {
            reportedPos != null -> corrected(reportedPos, playing, x, wall) to now
            inherit && prev != null -> PlaybackClock.positionAt(prev.positionMs, prev.positionAtMs, prev.playing, 1f, 0L, now) to now
            else -> 0L to now
        }
        val length = normalizeLengthMs(x.num("length"))
        val duration = when {
            length > 0L -> length
            sameTrack && prev != null -> prev.durationMs
            else -> 0L
        }
        return SpotifyNowPlaying(
            trackId = id.ifEmpty { if (sameTrack && prev != null) prev.trackId else "" },
            title = title.ifEmpty { if (sameTrack && prev != null) prev.title else "" },
            artist = x.str("artist") ?: if (sameTrack && prev != null) prev.artist else "",
            album = x.str("album") ?: if (sameTrack && prev != null) prev.album else "",
            durationMs = duration,
            playing = playing,
            positionMs = clampPos(pos, duration),
            positionAtMs = at,
        )
    }

    private fun onPlayback(prev: SpotifyNowPlaying?, x: Map<String, Any?>, now: Long, wall: Long): SpotifyNowPlaying {
        val base = prev ?: SpotifyNowPlaying("", "", "", "", 0L, false, 0L, now)
        val playing = x.bool("playing") ?: base.playing
        val reported = x.num("playbackPosition")
        val pos = if (reported != null) corrected(reported, playing, x, wall)
        else PlaybackClock.positionAt(base.positionMs, base.positionAtMs, base.playing, 1f, base.durationMs, now)
        return base.copy(playing = playing, positionMs = clampPos(pos, base.durationMs), positionAtMs = now)
    }

    /** Oynat/Duraklat tuşuna basıldığında, Spotify'ın onay yayını gelene kadar arayüzü hemen çevirir. */
    fun toggled(prev: SpotifyNowPlaying, nowElapsedMs: Long): SpotifyNowPlaying {
        val pos = PlaybackClock.positionAt(prev.positionMs, prev.positionAtMs, prev.playing, 1f, prev.durationMs, nowElapsedMs)
        return prev.copy(playing = !prev.playing, positionMs = pos, positionAtMs = nowElapsedMs)
    }

    /** Çalıyorsa yayının gönderilme anından (`timeSent`, duvar saati) bu yana geçen süreyi ekler. */
    private fun corrected(pos: Long, playing: Boolean, x: Map<String, Any?>, wall: Long): Long {
        if (!playing) return pos.coerceAtLeast(0L)
        val sent = x.num("timeSent") ?: return pos.coerceAtLeast(0L)
        val delay = wall - sent
        return if (delay in 0..MAX_SEND_DELAY_MS) pos + delay else pos.coerceAtLeast(0L)
    }

    private fun clampPos(pos: Long, durationMs: Long): Long =
        if (durationMs > 0) pos.coerceIn(0L, durationMs) else pos.coerceAtLeast(0L)

    /** Arayüz modeline eşler (kaynak rozeti: "Spotify"; sanatçı yoksa albüm). */
    fun toNowPlaying(s: SpotifyNowPlaying, art: android.graphics.Bitmap?): NowPlayingState = NowPlayingState(
        title = s.title,
        artist = s.artist.ifBlank { s.album },
        appLabel = "Spotify",
        art = art,
        playing = s.playing,
        durationMs = s.durationMs,
        positionMs = s.positionMs,
        positionAtMs = s.positionAtMs,
        speed = 1f,
        album = s.album,
        source = NowPlayingSource.SPOTIFY_BROADCAST,
        packageName = PACKAGE,
    )

    // ---- Kapak (oEmbed, kimlik doğrulamasız) ----

    private val URI_RE = Regex("""^spotify:(track|episode):([A-Za-z0-9]{10,40})$""")

    /** `spotify:track:ID` → `https://open.spotify.com/track/ID`; yerel dosya / reklam vb. → null. */
    fun webUrl(uri: String?): String? {
        val m = URI_RE.matchEntire(uri?.trim().orEmpty()) ?: return null
        return "https://open.spotify.com/${m.groupValues[1]}/${m.groupValues[2]}"
    }

    /** oEmbed istek adresi; geçersiz kimlikte null. */
    fun oembedUrl(uri: String?): String? = webUrl(uri)?.let { "https://open.spotify.com/oembed?url=" + URLEncoder.encode(it, "UTF-8") }

    /**
     * oEmbed yanıtından `thumbnail_url`. Yalnız https ve Spotify görsel sunucuları (`*.scdn.co`, `*.spotifycdn.com`)
     * kabul edilir: yayın başka bir uygulamadan taklit edilse bile rastgele adres indirilmez.
     */
    fun thumbnailFrom(json: String?): String? {
        val url = runCatching { JSONObject(json ?: return null).optString("thumbnail_url", "") }.getOrNull()
            ?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val u = runCatching { URI(url) }.getOrNull() ?: return null
        val host = u.host?.lowercase() ?: return null
        if (u.scheme?.lowercase() != "https") return null
        val ok = host == "scdn.co" || host.endsWith(".scdn.co") || host == "spotifycdn.com" || host.endsWith(".spotifycdn.com")
        return if (ok) url else null
    }

    // ---- ek okuyucular ----

    private fun Map<String, Any?>.str(k: String): String? = (this[k] as? CharSequence)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    private fun Map<String, Any?>.bool(k: String): Boolean? = when (val v = this[k]) {
        is Boolean -> v
        is String -> v.toBooleanStrictOrNull()
        else -> null
    }
    private fun Map<String, Any?>.num(k: String): Long? = when (val v = this[k]) {
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull()
        else -> null
    }
}

/** Çalan parçanın anlık konumu (yerel sayaç). */
object PlaybackClock {
    /**
     * [positionMs] konumu [positionAtMs] anında (elapsedRealtime) ölçüldü; çalıyorsa geçen süre × hız eklenir.
     * [durationMs] > 0 ise [0, süre] aralığına sıkıştırılır. [positionAtMs] ≤ 0 (bilinmiyor) ise ilerletilmez.
     */
    fun positionAt(positionMs: Long, positionAtMs: Long, playing: Boolean, speed: Float, durationMs: Long, nowMs: Long): Long {
        val raw = if (playing && positionAtMs > 0L) {
            positionMs + ((nowMs - positionAtMs).coerceAtLeast(0L) * speed.coerceAtLeast(0f)).toLong()
        } else positionMs
        return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw.coerceAtLeast(0L)
    }
}

/** Oturum (bildirim erişimi), Spotify yayını ve yerel Müzik oynatıcısı arasında gösterilecek olanı seçer. */
object NowPlayingMerge {
    /**
     * Yerel oynatıcı çalıyorsa o; başka biri çalıyorsa o; hiçbiri çalmıyorsa yerel (son kullanılan). Bu uygulamanın
     * kendi medya oturumu (bildirim erişimiyle görünen [ownPackage]) yerel durum varken yinelenmez.
     */
    fun pick(session: NowPlayingState?, spotify: NowPlayingState?, local: NowPlayingState?, ownPackage: String?): NowPlayingState? {
        val l = local?.takeIf { it.title.isNotBlank() }
        val s = if (session != null && ownPackage != null && session.packageName == ownPackage && l != null) null else session
        val other = pick(s, spotify)
        return when {
            l == null -> other
            l.playing -> l
            other?.playing == true -> other
            else -> l
        }
    }

    fun pick(session: NowPlayingState?, spotify: NowPlayingState?): NowPlayingState? {
        val s = session?.takeIf { it.title.isNotBlank() }
        val b = spotify?.takeIf { it.title.isNotBlank() }
        return when {
            s == null -> b ?: session
            b == null -> s
            s.playing -> s
            b.playing -> b
            else -> s
        }
    }
}
