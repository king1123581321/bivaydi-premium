package com.bivaydi.premium.feature.media.iptv

import java.net.URI

/**
 * Saf Kotlin M3U / M3U8 (IPTV oynatma listesi) ayrıştırıcı. Android bağımlılığı yok; birim test edilir.
 *
 * Desteklenenler: UTF-8 BOM, CRLF/CR/LF, isteğe bağlı `#EXTM3U` başlığı, `#EXTINF` öznitelikleri (tvg-id, tvg-name,
 * tvg-logo, group-title — `;` ile çoklu grup — tvg-country; çift/tek tırnaklı ya da tırnaksız değerler, tırnak içi
 * virgüller), adda virgül, `#EXTGRP`, `#EXTVLCOPT:http-user-agent / http-referrer`, Kodi tarzı `adres|User-Agent=…&Referer=…`,
 * göreli adresler (liste adresine göre çözülür). `#KODIPROP` ve diğer yorumlar yok sayılır. Yalnız http/https akışlar alınır.
 */
object M3uParser {

    fun parse(text: String, baseUrl: String? = null): List<M3uEntry> {
        val out = ArrayList<M3uEntry>()
        var info: ExtInf? = null
        var extGroup: String? = null
        var ua: String? = null
        var ref: String? = null
        val body = text.removePrefix("﻿")
        for (rawLine in body.split("\r\n", "\n", "\r")) {
            val line = rawLine.trim().removePrefix("﻿")
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                when {
                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        // Önceki kaydın adresi gelmediyse onun seçenekleri de bırakılır.
                        info = parseExtInf(line)
                        extGroup = null; ua = null; ref = null
                    }
                    line.startsWith("#EXTGRP:", ignoreCase = true) -> extGroup = line.substringAfter(':').trim().ifEmpty { null }
                    line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val opt = line.substringAfter(':').trim()
                        val key = opt.substringBefore('=').trim().lowercase()
                        val value = unquote(opt.substringAfter('=', "").trim()).ifEmpty { null }
                        when (key) {
                            "http-user-agent" -> ua = value
                            "http-referrer", "http-referer" -> ref = value
                        }
                    }
                    else -> Unit // #EXTM3U, #KODIPROP, #EXT-X-…, yorumlar
                }
                continue
            }
            // Adres satırı
            var url = line
            var pipeUa: String? = null
            var pipeRef: String? = null
            val pipe = url.indexOf('|')
            if (pipe >= 0) {
                val headers = url.substring(pipe + 1)
                url = url.substring(0, pipe).trim()
                for (pair in headers.split('&')) {
                    val k = pair.substringBefore('=').trim().lowercase()
                    val rawV = pair.substringAfter('=', "").trim()
                    val v = (runCatching { java.net.URLDecoder.decode(rawV, "UTF-8") }.getOrNull() ?: rawV).ifEmpty { null }
                    when (k) {
                        "user-agent" -> pipeUa = v
                        "referer", "referrer" -> pipeRef = v
                    }
                }
            }
            val resolved = resolve(url, baseUrl)
            val cur = info
            info = null
            if (resolved == null) { extGroup = null; ua = null; ref = null; continue }
            val attrs = cur?.attrs.orEmpty()
            val groups = (attrs["group-title"]?.split(';') ?: listOfNotNull(extGroup))
                .map { it.trim() }.filter { it.isNotEmpty() }
            val name = cur?.title?.takeIf { it.isNotBlank() }
                ?: attrs["tvg-name"]?.takeIf { it.isNotBlank() }
                ?: nameFromUrl(resolved)
            out += M3uEntry(
                rawName = name.trim(),
                url = resolved,
                tvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
                tvgName = attrs["tvg-name"]?.takeIf { it.isNotBlank() },
                logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }?.let { resolve(it, baseUrl) ?: it },
                groups = groups,
                country = attrs["tvg-country"]?.takeIf { it.isNotBlank() },
                userAgent = pipeUa ?: ua,
                referrer = pipeRef ?: ref,
            )
            extGroup = null; ua = null; ref = null
        }
        return out
    }

    private class ExtInf(val attrs: Map<String, String>, val title: String)

    /** `#EXTINF:-1 key="v" key2=v2,Başlık, virgüllü` → öznitelikler + başlık (ilk tırnak dışı virgülden sonrası). */
    internal fun parseExtInfAttributes(line: String): Pair<Map<String, String>, String> =
        parseExtInf(line).let { it.attrs to it.title }

    private fun parseExtInf(line: String): ExtInf {
        val s = line.substringAfter(':', "")
        val attrs = LinkedHashMap<String, String>()
        var i = 0
        val n = s.length
        // Süre (-1, 0, 123.4); boşluk ya da virgülde biter
        while (i < n && s[i] != ' ' && s[i] != '\t' && s[i] != ',') i++
        while (i < n) {
            val c = s[i]
            when {
                c == ',' -> return ExtInf(attrs, s.substring(i + 1).trim())
                c == ' ' || c == '\t' -> i++
                else -> {
                    // anahtar
                    val keyStart = i
                    while (i < n && s[i] != '=' && s[i] != ' ' && s[i] != '\t' && s[i] != ',') i++
                    val key = s.substring(keyStart, i).trim().lowercase()
                    if (i < n && s[i] == '=') {
                        i++
                        if (i < n && (s[i] == '"' || s[i] == '\'')) {
                            val q = s[i]
                            val end = s.indexOf(q, i + 1)
                            if (end < 0) {
                                // Kapanmayan tırnak: satırın kalanı; başlık yok.
                                attrs[key] = s.substring(i + 1).trim()
                                return ExtInf(attrs, "")
                            }
                            attrs[key] = s.substring(i + 1, end).trim()
                            i = end + 1
                        } else {
                            val vStart = i
                            while (i < n && s[i] != ' ' && s[i] != '\t' && s[i] != ',') i++
                            attrs[key] = s.substring(vStart, i).trim()
                        }
                    }
                    // '=' yoksa tek başına sözcük (ör. bozuk öznitelik) → atla
                }
            }
        }
        return ExtInf(attrs, "")
    }

    private fun unquote(v: String): String =
        if (v.length >= 2 && ((v.first() == '"' && v.last() == '"') || (v.first() == '\'' && v.last() == '\''))) v.substring(1, v.length - 1) else v

    /** Mutlak http(s) adres; göreli ise [base]'e göre çözülür; desteklenmeyen şema (rtmp, udp, rtsp…) → null. */
    internal fun resolve(url: String, base: String?): String? {
        val u = url.trim()
        if (u.isEmpty()) return null
        val abs = when {
            u.startsWith("http://", true) || u.startsWith("https://", true) -> u
            u.startsWith("//") -> "https:$u"
            Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(u) -> return null
            base != null -> runCatching { URI(base.trim()).resolve(u.replace(" ", "%20")).toString() }.getOrNull() ?: return null
            else -> return null
        }
        return abs.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    private fun nameFromUrl(url: String): String {
        val path = url.substringBefore('?').trimEnd('/')
        val seg = path.substringAfterLast('/')
        return seg.substringBeforeLast('.').ifBlank { runCatching { URI(url).host }.getOrNull() ?: url }
    }
}
