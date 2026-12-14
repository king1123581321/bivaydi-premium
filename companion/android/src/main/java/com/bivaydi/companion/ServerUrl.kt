package com.bivaydi.companion

/** Sunucu adresi doğrulama (saf; birim testli). Yalnız HTTPS köken: "https://host[:port]". */
object ServerUrl {
    private val HOST = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    /** "ornek.sslip.io", "https://ornek.sslip.io/", "HTTPS://Ornek.sslip.io/#durum" → "https://ornek.sslip.io"; geçersizse null. */
    fun normalize(raw: String?): String? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val lower = s.lowercase()
        s = when {
            lower.startsWith("https://") -> s.substring(8)
            lower.startsWith("http://") -> return null // düz HTTP: jeton ve sinyal açıkta gider
            "://" in s -> return null
            else -> s
        }
        val hostPort = s.substringBefore('/').substringBefore('#').substringBefore('?').lowercase()
        if ('@' in hostPort) return null
        val host = hostPort.substringBefore(':')
        val port = hostPort.substringAfter(':', "")
        if (!HOST.matches(host)) return null
        if (port.isNotEmpty()) {
            val p = port.toIntOrNull() ?: return null
            if (p !in 1..65535) return null
            if (p == 443) return "https://$host"
            return "https://$host:$p"
        }
        return "https://$host"
    }

    /** Aynı köken mi (WebView'de kalacak bağlantılar). */
    fun sameOrigin(origin: String, url: String?): Boolean {
        val u = url ?: return false
        return u == origin || u.startsWith("$origin/") || u.startsWith("$origin?") || u.startsWith("$origin#")
    }
}
