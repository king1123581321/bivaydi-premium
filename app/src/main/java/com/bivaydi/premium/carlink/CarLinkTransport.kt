package com.bivaydi.premium.carlink

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** Hız sınırı / kota: [retryInMs] sonra yeniden denenmeli. */
class RateLimitedException(val retryInMs: Long) : IOException("hız sınırı / kota")

/** Kalıcı hata (401/403/404/422…): aynı istek tekrarlanırsa yine başarısız olur. 5xx: geçici. */
class HttpFailureException(val code: Int, message: String) : IOException(message)

/** Koşullu okuma sonucu: 200 (gövde dolu), 304 (değişmedi), 404 (dosya yok). */
data class RawResult(val code: Int, val body: String?, val etag: String?)

/**
 * CarLink taşıyıcısı: araç yalnız DIŞARI HTTPS isteği yapar (gelen port yok). Gerçekleştirimler engelleyicidir;
 * IO iş parçacığında çağrılır. Gizli değerler (anahtar/belirteç) günlüğe, hata mesajına ya da dosyalara yazılmaz.
 */
interface CarLinkTransport {
    /** Ayarlar ekranında gösterilecek hedef adı (gizli değer içermez). */
    val label: String
    /** Günlük maskelemesi için gizli değerler. */
    val secrets: List<String>
    fun put(path: String, bytes: ByteArray, contentType: String, message: String)
    fun getRaw(path: String, etag: String?): RawResult
}

/**
 * VARSAYILAN taşıyıcı: sahibinin Google Apps Script web uygulaması (tools/carlink/Code.gs) dosyaları Drive'daki
 * "bivaydi car-link" klasörüne yazar.
 *
 * - `POST {url}?op=put&path=car/<id>/…&k=<anahtar>[&enc=b64&ct=<tür>]` → gövde: metin dosyaları ham bayt,
 *   ikili dosyalar (webp/jpg) base64 (Apps Script gövdeyi dize olarak okur; ikili bayt bozulur).
 * - `GET {url}?op=get&path=car/<id>/commands.json&k=<anahtar>[&etag=…]` → JSON zarf ([AppsScriptProtocol]).
 * - Apps Script önce 302 ile script.googleusercontent.com'a yönlendirir; sonuç oradan GET ile alınır. Yönlendirme
 *   elle izlenir (POST → GET), en çok 5 adım; Location adresi günlüğe yazılmaz.
 * - Anahtar başlıkta değil sorgudadır (Apps Script başlık okuyamaz): bu yüzden adres hiçbir yere yazdırılmaz.
 */
class AppsScriptTransport(private val baseUrl: String, private val key: String) : CarLinkTransport {

    init {
        require(AppsScriptProtocol.isValidBaseUrl(baseUrl)) { "geçersiz CARLINK_URL" }
    }

    override val label: String get() = "Google Drive (Apps Script)"
    override val secrets: List<String> get() = listOf(key)
    @Volatile private var rateAttempt = 0

    override fun put(path: String, bytes: ByteArray, contentType: String, message: String) {
        CarLinkPaths.requireSafePath(path)
        val text = CarLinkContentTypes.isText(contentType)
        val params = mutableListOf("op" to "put", "path" to path, "k" to key)
        val body: ByteArray
        val sendType: String
        if (text) {
            body = bytes
            sendType = "$contentType; charset=utf-8"
        } else {
            params += "enc" to "b64"
            params += "ct" to contentType
            body = Base64.getEncoder().encode(bytes)
            sendType = "text/plain; charset=utf-8"
        }
        val env = call("POST", AppsScriptProtocol.buildUrl(baseUrl, params), body, sendType)
        when (env.status) {
            200, 201 -> return
            else -> throw failure(env)
        }
    }

    override fun getRaw(path: String, etag: String?): RawResult {
        CarLinkPaths.requireSafePath(path)
        val params = mutableListOf("op" to "get", "path" to path, "k" to key)
        if (etag != null) params += "etag" to etag
        val env = call("GET", AppsScriptProtocol.buildUrl(baseUrl, params), null, null)
        return when (env.status) {
            200 -> RawResult(200, env.content ?: "", env.etag)
            304 -> RawResult(304, null, env.etag ?: etag)
            404 -> RawResult(404, null, etag)
            else -> throw failure(env)
        }
    }

    private fun failure(env: AppsScriptProtocol.Envelope): IOException {
        if (env.status == 429) return RateLimitedException(((env.retryAfterS ?: 600L) * 1000L).coerceIn(1_000L, BackoffPolicy.MAX_RATE_WAIT_MS))
        val hint = when (env.status) {
            401, 403 -> "anahtar reddedildi (CARLINK_KEY betikteki ile aynı mı?)"
            404 -> "yol bulunamadı"
            413 -> "dosya çok büyük"
            else -> null
        }
        return HttpFailureException(env.status, listOfNotNull("Apps Script ${env.status}", hint, env.error).joinToString(" · "))
    }

    /** İsteği yapar, yönlendirmeleri elle izler, JSON zarfı döndürür. */
    private fun call(method: String, url: String, body: ByteArray?, contentType: String?): AppsScriptProtocol.Envelope {
        var target = url
        var m = method
        var payload = body
        repeat(6) {
            val c = URL(target).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.requestMethod = m
                c.connectTimeout = 15_000
                c.readTimeout = 45_000 // Apps Script soğuk başlangıcı birkaç saniye sürebilir
                c.useCaches = false
                c.setRequestProperty("User-Agent", "bivaydi-carlink")
                val p = payload
                if (p != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", contentType ?: "application/octet-stream")
                    c.setFixedLengthStreamingMode(p.size)
                    c.outputStream.use { it.write(p) }
                }
                val code = c.responseCode
                if (AppsScriptProtocol.isRedirect(code)) {
                    val loc = c.getHeaderField("Location") ?: throw HttpFailureException(502, "yönlendirme adresi yok")
                    target = URL(URL(target), loc).toString()
                    // Apps Script: POST'un sonucu yönlendirilen adresten GET ile okunur.
                    m = "GET"; payload = null
                    return@repeat
                }
                val stream = if (code >= 400) c.errorStream else runCatching { c.inputStream }.getOrNull()
                val text = stream?.use { s -> s.readBytes().toString(Charsets.UTF_8) }
                if (code == 429 || code == 403) {
                    val headers = mapOf("retry-after" to c.getHeaderField("Retry-After"))
                    BackoffPolicy.rateLimitDelayMs(code, headers, text, System.currentTimeMillis(), rateAttempt)?.let {
                        rateAttempt++
                        throw RateLimitedException(it)
                    }
                }
                if (code >= 500) throw HttpFailureException(code, "Google sunucu hatası $code")
                val env = AppsScriptProtocol.parseEnvelope(text)
                    ?: throw HttpFailureException(if (code in 200..299) 502 else code,
                        "Apps Script yanıtı JSON değil (HTTP $code; dağıtım \"Herkes\" erişimine açık mı?)")
                if (env.status in 200..399) rateAttempt = 0
                return env
            } finally {
                c.disconnect()
            }
        }
        throw HttpFailureException(502, "çok fazla yönlendirme")
    }
}
