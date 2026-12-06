package com.bivaydi.premium.core.vehicle.extras

import java.net.HttpURLConnection
import java.net.URL

/**
 * Home Assistant "eve varış" webhook'u: kullanıcının KENDİ sunucusuna tek bir giden POST.
 * Araçla hiçbir ilgisi yoktur (araç verisi okunmaz/yazılmaz); yalnız `{"event":"arriving_home"}` gönderilir.
 * Ağ çağrısı — ana iş parçacığında çağırmayın.
 */
object HomeAssistantWebhook {
    const val PAYLOAD = """{"event":"arriving_home"}"""

    /** Yalnız http/https ve bir ana makine adı. */
    fun isValidUrl(url: String): Boolean {
        val u = runCatching { URL(url.trim()) }.getOrNull() ?: return false
        return (u.protocol == "http" || u.protocol == "https") && !u.host.isNullOrBlank()
    }

    /** @return HTTP durum kodu; ağ hatasında hata. */
    fun post(url: String, payload: String = PAYLOAD): Result<Int> = runCatching {
        require(isValidUrl(url)) { "Geçersiz adres" }
        val c = URL(url.trim()).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 5_000
            c.readTimeout = 5_000
            c.doOutput = true
            c.instanceFollowRedirects = false
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            c.responseCode
        } finally {
            c.disconnect()
        }
    }
}
