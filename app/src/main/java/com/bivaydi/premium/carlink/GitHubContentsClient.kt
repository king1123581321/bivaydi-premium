package com.bivaydi.premium.carlink

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * İKİNCİL taşıyıcı (varsayılan Apps Script'tir; yalnız CARLINK_URL boş ve CARLINK_TOKEN doluysa kullanılır).
 * GitHub REST Contents API istemcisi (yalnız HttpURLConnection; yeni bağımlılık yok). Gelen bağlantı/port açılmaz:
 * araç yalnız dışarı HTTPS isteği yapar.
 *
 * Belirteç (token) HİÇBİR ZAMAN günlüğe, hata mesajına ya da yüklenen dosyalara yazılmaz; yalnız Authorization başlığında
 * gider. Hata mesajları GitHub yanıtının `message` alanından (en çok 120 karakter) üretilir.
 */
class GitHubContentsClient(
    private val repo: String,
    private val token: String,
    private val branch: String = "main",
    private val apiBase: String = "https://api.github.com",
) : CarLinkTransport {
    override val label: String get() = "GitHub · $repo"
    override val secrets: List<String> get() = listOf(token)

    private val shaCache = ConcurrentHashMap<String, String>()
    @Volatile private var rateAttempt = 0

    init {
        require(CarLinkPaths.isValidRepo(repo)) { "geçersiz depo" }
    }

    /** Dosyayı oluşturur ya da günceller (tek commit). Engelleyicidir: IO iş parçacığında çağırın. */
    override fun put(path: String, bytes: ByteArray, contentType: String, message: String) {
        var sha: String? = shaCache[path]
        for (attempt in 0..2) {
            val body = JSONObject()
                .put("message", message.take(200))
                .put("content", Base64.getEncoder().encodeToString(bytes))
                .put("branch", branch)
            if (sha != null) body.put("sha", sha)
            val r = request("PUT", CarLinkPaths.contentsApiPath(repo, path), body.toString().toByteArray(Charsets.UTF_8), null, JSON)
            when (r.code) {
                200, 201 -> {
                    runCatching { JSONObject(r.body ?: "").getJSONObject("content").getString("sha") }
                        .getOrNull()?.let { shaCache[path] = it }
                    return
                }
                // 409: sha eskidi; 422: dosya var ama sha verilmedi → güncel sha'yı alıp yeniden dene.
                409, 422 -> {
                    shaCache.remove(path)
                    sha = fetchSha(path)
                    if (sha == null && r.code == 422 && attempt > 0) throw HttpFailureException(r.code, describe(r))
                }
                else -> throw HttpFailureException(r.code, describe(r))
            }
        }
        throw HttpFailureException(409, "dosya güncellenemedi (çakışma)")
    }

    /** Ham içerik (ETag ile koşullu). 304 → değişmedi, 404 → dosya yok. */
    override fun getRaw(path: String, etag: String?): RawResult {
        val r = request("GET", CarLinkPaths.contentsApiPath(repo, path) + "?ref=" + branch, null, etag, RAW)
        return when (r.code) {
            200, 304, 404 -> RawResult(r.code, if (r.code == 200) r.body else null, r.etag ?: etag)
            else -> throw HttpFailureException(r.code, describe(r))
        }
    }

    private fun fetchSha(path: String): String? {
        val r = request("GET", CarLinkPaths.contentsApiPath(repo, path) + "?ref=" + branch, null, null, JSON)
        return when (r.code) {
            200 -> runCatching { JSONObject(r.body ?: "").getString("sha") }.getOrNull()
            404 -> null
            else -> throw HttpFailureException(r.code, describe(r))
        }
    }

    private data class Response(val code: Int, val body: String?, val etag: String?)

    private fun request(method: String, apiPath: String, body: ByteArray?, ifNoneMatch: String?, accept: String): Response {
        val c = URL(apiBase + apiPath).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.useCaches = false
            c.instanceFollowRedirects = true
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            c.setRequestProperty("User-Agent", "bivaydi-carlink")
            if (ifNoneMatch != null) c.setRequestProperty("If-None-Match", ifNoneMatch)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else runCatching { c.inputStream }.getOrNull()
            val text = stream?.use { s -> s.readBytes().toString(Charsets.UTF_8) }
            val headers = mapOf(
                "retry-after" to c.getHeaderField("Retry-After"),
                "x-ratelimit-remaining" to c.getHeaderField("X-RateLimit-Remaining"),
                "x-ratelimit-reset" to c.getHeaderField("X-RateLimit-Reset"),
            )
            BackoffPolicy.rateLimitDelayMs(code, headers, text, System.currentTimeMillis(), rateAttempt)?.let {
                rateAttempt++
                throw RateLimitedException(it)
            }
            if (code in 200..399) rateAttempt = 0
            return Response(code, text, c.getHeaderField("ETag"))
        } finally {
            c.disconnect()
        }
    }

    private fun describe(r: Response): String {
        val msg = runCatching { JSONObject(r.body ?: "").optString("message") }.getOrNull().orEmpty()
        val hint = when (r.code) {
            401 -> "belirteç geçersiz ya da süresi dolmuş"
            403 -> "belirtecin bu depoya yazma izni yok"
            404 -> "depo/dal bulunamadı ya da belirteç erişemiyor"
            else -> null
        }
        return listOfNotNull("HTTP ${r.code}", hint, msg.take(120).ifBlank { null }).joinToString(" · ")
    }

    private companion object {
        const val JSON = "application/vnd.github+json"
        const val RAW = "application/vnd.github.raw+json"
    }
}
