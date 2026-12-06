package com.bivaydi.premium.feature.media.iptv

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException

/** Tek adres denetiminin sonucu; [reason] günlük ve tanılama içindir (Türkçe, kısa). */
data class ProbeResult(val status: ProbeStatus, val reason: String)

/** HTTP yanıtı: [finalUrl] yönlendirmelerden sonraki adres (göreli adresler buna göre çözülür). */
class FetchResponse(val code: Int, val finalUrl: String, val body: ByteArray)

/** Denetçinin ağ katmanı (testte sahte, uygulamada [UrlConnectionFetcher]). */
fun interface HttpFetcher {
    /**
     * GET; gövdenin en çok [maxBytes] baytı okunur. [range] → `Range: bytes=0-(maxBytes-1)` gönderilir.
     * @throws IOException bağlantı / zaman aşımı / TLS hatası
     */
    fun get(url: String, headers: Map<String, String>, maxBytes: Int, range: Boolean): FetchResponse
}

/** HLS oynatma listesi türü (denetim için yeterli kadar ayrıştırılır). */
sealed interface HlsDoc {
    /** Ana liste: ilk varyantın mutlak adresi. */
    data class Master(val firstVariant: String) : HlsDoc
    /** Medya listesi: denetlenecek bölüm (canlıda en yenisi, VOD'da ilki), bölüm sayısı. */
    data class Media(val segment: String?, val live: Boolean, val segmentCount: Int) : HlsDoc
    data class Invalid(val reason: String) : HlsDoc
}

object HlsProbe {
    /**
     * `#EXTM3U` ile başlamayan metin geçersizdir (ExoPlayer da reddeder). `#EXT-X-STREAM-INF` varsa ana liste
     * (ilk varyant), yoksa medya listesi. Canlı listede (ENDLIST yok) son bölüm seçilir: kayan pencerenin başındaki
     * bölüm sunucudan silinmek üzere olabilir, en yenisi her zaman oradadır.
     */
    fun parse(text: String, baseUrl: String): HlsDoc {
        val lines = text.removePrefix("\uFEFF").split("\r\n", "\n", "\r").map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return HlsDoc.Invalid("boş liste")
        if (!lines.first().startsWith("#EXTM3U")) return HlsDoc.Invalid("HLS listesi değil")
        var expectVariant = false
        var isMaster = false
        var live = true
        val segments = ArrayList<String>()
        for (line in lines) {
            if (line.startsWith("#")) {
                when {
                    line.startsWith("#EXT-X-STREAM-INF") -> { expectVariant = true; isMaster = true }
                    line.startsWith("#EXT-X-ENDLIST") -> live = false
                }
                continue
            }
            if (expectVariant) {
                val v = M3uParser.resolve(line, baseUrl) ?: return HlsDoc.Invalid("varyant adresi çözülemedi")
                return HlsDoc.Master(v)
            }
            if (!isMaster) segments += line
        }
        if (isMaster) return HlsDoc.Invalid("varyant adresi yok")
        val pick = if (live) segments.lastOrNull() else segments.firstOrNull()
        return HlsDoc.Media(pick?.let { M3uParser.resolve(it, baseUrl) }, live, segments.size)
    }
}

/**
 * Bir akış adresini oynatıcıyı açmadan denetler: ana listeyi alır (EXTVLCOPT başlıklarıyla), ana listeyse ilk varyantı,
 * sonra bir bölümün ilk ≤ 64 KB'ını. Sonuç: OK / DEAD (HTTP hatası, 403 bölge engeli, zaman aşımı, boş, geçersiz) /
 * UNKNOWN (429 gibi belirsiz). Engelleyici çağrıdır; arka plan iş parçacığında çalıştırılır. Saf JVM; birim test edilir.
 */
class ChannelProber(
    private val fetcher: HttpFetcher,
    private val defaultUserAgent: String = DEFAULT_UA,
) {
    fun probe(stream: IptvStream): ProbeResult {
        val headers = headersFor(stream)
        return try {
            val first = fetcher.get(stream.url, headers, MAX_PLAYLIST_BYTES, range = false)
            httpVerdict(first.code)?.let { return it }
            if (first.body.isEmpty()) return ProbeResult(ProbeStatus.DEAD, "boş yanıt")
            if (IptvStreamKind.isProgressive(stream.url)) return ProbeResult(ProbeStatus.OK, "düz akış veri gönderiyor")

            var doc = HlsProbe.parse(first.body.toString(Charsets.UTF_8), first.finalUrl)
            var depth = 0
            while (doc is HlsDoc.Master) {
                if (++depth > MAX_MASTER_DEPTH) return ProbeResult(ProbeStatus.UNKNOWN, "iç içe ana liste")
                val v = fetcher.get(doc.firstVariant, headers, MAX_PLAYLIST_BYTES, range = false)
                httpVerdict(v.code)?.let { return it.copy(reason = "varyant: ${it.reason}") }
                if (v.body.isEmpty()) return ProbeResult(ProbeStatus.DEAD, "varyant boş")
                doc = HlsProbe.parse(v.body.toString(Charsets.UTF_8), v.finalUrl)
            }
            when (doc) {
                is HlsDoc.Invalid -> ProbeResult(ProbeStatus.DEAD, doc.reason)
                is HlsDoc.Media -> {
                    if (doc.segmentCount == 0) return ProbeResult(ProbeStatus.DEAD, "listede bölüm yok")
                    val seg = doc.segment ?: return ProbeResult(ProbeStatus.UNKNOWN, "bölüm adresi desteklenmiyor")
                    val r = fetcher.get(seg, headers, MAX_SEGMENT_BYTES, range = true)
                    if (r.code == 416) return ProbeResult(ProbeStatus.UNKNOWN, "bölüm: HTTP 416")
                    httpVerdict(r.code)?.let { return it.copy(reason = "bölüm: ${it.reason}") }
                    if (r.body.isEmpty()) ProbeResult(ProbeStatus.DEAD, "bölüm boş") else ProbeResult(ProbeStatus.OK, "bölüm alındı")
                }
                is HlsDoc.Master -> ProbeResult(ProbeStatus.UNKNOWN, "iç içe ana liste") // döngüden çıkılmışsa olmaz
            }
        } catch (e: SocketTimeoutException) {
            ProbeResult(ProbeStatus.DEAD, "zaman aşımı")
        } catch (e: UnknownHostException) {
            ProbeResult(ProbeStatus.DEAD, "alan adı çözülemedi")
        } catch (e: SSLException) {
            ProbeResult(ProbeStatus.DEAD, "TLS hatası")
        } catch (e: IOException) {
            ProbeResult(ProbeStatus.DEAD, "bağlantı hatası: ${e.message ?: e.javaClass.simpleName}")
        } catch (e: Exception) {
            ProbeResult(ProbeStatus.UNKNOWN, "beklenmeyen: ${e.javaClass.simpleName}")
        }
    }

    /** Oynatıcıyla aynı başlıklar: User-Agent (M3U'dan ya da varsayılan), varsa Referer + Origin. */
    fun headersFor(stream: IptvStream): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["User-Agent"] = stream.userAgent ?: defaultUserAgent
        stream.referrer?.let { ref ->
            h["Referer"] = ref
            originOf(ref)?.let { h["Origin"] = it }
        }
        return h
    }

    companion object {
        const val TIMEOUT_MS = 6_000
        const val MAX_PLAYLIST_BYTES = 512 * 1024
        const val MAX_SEGMENT_BYTES = 64 * 1024
        private const val MAX_MASTER_DEPTH = 2
        const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

        /** 2xx → null (devam); 403 bölge/erişim engeli, 404/410/5xx… → DEAD; 429 → UNKNOWN. */
        fun httpVerdict(code: Int): ProbeResult? = when {
            code in 200..299 -> null
            code == 403 -> ProbeResult(ProbeStatus.DEAD, "HTTP 403 (bölge/erişim engeli)")
            code == 429 -> ProbeResult(ProbeStatus.UNKNOWN, "HTTP 429 (çok fazla istek)")
            else -> ProbeResult(ProbeStatus.DEAD, "HTTP $code")
        }

        fun originOf(url: String): String? = runCatching {
            val u = java.net.URI(url)
            if (u.scheme == null || u.host == null) null
            else u.scheme + "://" + u.host + (if (u.port > 0) ":${u.port}" else "")
        }.getOrNull()
    }
}

/**
 * HttpURLConnection ile GET: yönlendirmeler elle izlenir (http ↔ https dahil, en çok 5), bağlantı + okuma zaman aşımı
 * [ChannelProber.TIMEOUT_MS]; okuma toplamda da bu süreyle sınırlı (yavaş damlayan sunucu). En çok [maxBytes] okunur.
 */
class UrlConnectionFetcher(private val timeoutMs: Int = ChannelProber.TIMEOUT_MS) : HttpFetcher {
    override fun get(url: String, headers: Map<String, String>, maxBytes: Int, range: Boolean): FetchResponse {
        var current = url
        repeat(MAX_REDIRECTS) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = false
                useCaches = false
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (range) setRequestProperty("Range", "bytes=0-${maxBytes - 1}")
                else setRequestProperty("Accept-Encoding", "gzip")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399 && code != 304) {
                    val loc = conn.getHeaderField("Location") ?: return FetchResponse(code, current, ByteArray(0))
                    current = URL(URL(current), loc).toString()
                    return@repeat
                }
                if (code !in 200..299) return FetchResponse(code, current, ByteArray(0))
                val raw = conn.inputStream
                val input = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) GZIPInputStream(raw) else raw
                return FetchResponse(code, current, input.use { readUpTo(it, maxBytes) })
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("çok fazla yönlendirme")
    }

    private fun readUpTo(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (out.size() < max) {
            val r = input.read(buf, 0, minOf(buf.size, max - out.size()))
            if (r < 0) break
            out.write(buf, 0, r)
            if (System.nanoTime() > deadline) {
                if (out.size() == 0) throw SocketTimeoutException("okuma süresi doldu")
                break
            }
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_REDIRECTS = 5
    }
}
