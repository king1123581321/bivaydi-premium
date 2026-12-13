package com.bivaydi.premium.feature.launcher.widgets

/**
 * Widget ana ekranı yapılandırmasının JSON biçimi (AppSettings `widget_layout`, dışa/içe aktarma):
 *
 * ```
 * {"format":"bivaydi-widgets","v":1,
 *  "pages":{"park":[{"id":"w1","kind":"nav","span":"4x2"},{"id":"w2","kind":"app","span":"1x1","arg":"com.spotify.music"}],
 *           "drive":[…],"charge":[…]},
 *  "strip":[{"item":"clock","side":"L"},{"item":"temp","side":"R"},{"item":"slope","side":"off"}],
 *  "dock":["navigation","carplay","app:com.spotify.music","recents"]}
 * ```
 * Okuma hoşgörülüdür: bilinmeyen tür/öğe atlanır, izinsiz kaplam en yakına yuvarlanır, eksik bölüm varsayılandan gelir.
 * Bağımlılıksız küçük bir ayrıştırıcı kullanılır (org.json birim testte taklit edilmez; APK büyümez).
 */
object WidgetJson {
    const val FORMAT = "bivaydi-widgets"
    const val VERSION = 1

    fun encode(cfg: WidgetHomeConfig): String = buildString {
        append("{\"format\":").append(q(FORMAT)).append(",\"v\":").append(VERSION)
        append(",\"pages\":{")
        WidgetMode.entries.forEachIndexed { i, mode ->
            if (i > 0) append(',')
            append(q(mode.id)).append(":[")
            cfg.page(mode).forEachIndexed { j, it ->
                if (j > 0) append(',')
                append("{\"id\":").append(q(it.id)).append(",\"kind\":").append(q(it.kind.id))
                append(",\"span\":").append(q("${it.span.w}x${it.span.h}"))
                if (it.arg.isNotEmpty()) append(",\"arg\":").append(q(it.arg))
                append('}')
            }
            append(']')
        }
        append("},\"strip\":[")
        cfg.strip.forEachIndexed { i, e ->
            if (i > 0) append(',')
            append("{\"item\":").append(q(e.item.id)).append(",\"side\":").append(q(e.side.id)).append('}')
        }
        append("],\"dock\":[")
        cfg.dock.forEachIndexed { i, d -> if (i > 0) append(','); append(q(d)) }
        append("]}")
    }

    /** Ayrıştırır; boş/bozuk girdide null (çağıran varsayılanı kullanır ya da hata gösterir). */
    fun decode(raw: String?): WidgetHomeConfig? {
        if (raw.isNullOrBlank()) return null
        val root = runCatching { Parser(raw).parseRoot() }.getOrNull() as? Map<*, *> ?: return null
        val fmt = root["format"] as? String
        if (fmt != null && fmt != FORMAT) return null
        val def = WidgetHomeConfig.Default

        val pagesObj = root["pages"] as? Map<*, *>
        val pages = WidgetMode.entries.associateWith { mode ->
            val arr = pagesObj?.get(mode.id) as? List<*> ?: return@associateWith def.page(mode)
            val items = ArrayList<WidgetItem>()
            for (o in arr) {
                val m = o as? Map<*, *> ?: continue
                val kind = WidgetKind.fromId(m["kind"] as? String) ?: continue
                if (!WidgetGrid.canAdd(items, kind)) continue
                val asked = WidgetSpan.parse(m["span"] as? String) ?: kind.defaultSpan
                val span = if (asked in kind.spans) asked else WidgetGrid.snapSpan(kind, asked.w, asked.h)
                val id = (m["id"] as? String)?.takeIf { it.isNotBlank() && items.none { x -> x.id == it } } ?: WidgetGrid.newId(items)
                items += WidgetItem(id, kind, span, (m["arg"] as? String).orEmpty())
            }
            items
        }

        val strip = (root["strip"] as? List<*>)?.mapNotNull { o ->
            val m = o as? Map<*, *> ?: return@mapNotNull null
            val item = StripItem.fromId(m["item"] as? String) ?: return@mapNotNull null
            StripEntry(item, StripSide.fromId(m["side"] as? String) ?: StripSide.OFF)
        }?.distinctBy { it.item }?.let { known ->
            // Yeni sürümde eklenen şerit öğeleri eski dosyada yoksa kapalı olarak sona eklenir.
            known + StripItem.entries.filter { s -> known.none { it.item == s } }.map { StripEntry(it, StripSide.OFF) }
        } ?: def.strip

        val dock = (root["dock"] as? List<*>)?.mapNotNull { (it as? String)?.takeIf(WidgetDock::isValid) }
            ?.distinct()?.take(WidgetDock.MAX) ?: def.dock

        return WidgetHomeConfig(pages, strip, dock)
    }

    /** Okur; olmazsa varsayılan. */
    fun decodeOrDefault(raw: String?): WidgetHomeConfig = decode(raw) ?: WidgetHomeConfig.Default

    private fun q(s: String): String = buildString {
        append('"')
        for (ch in s) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
        }
        append('"')
    }

    /** Küçük JSON ayrıştırıcı: nesne → Map, dizi → List, sayı → Double, true/false/null. */
    private class Parser(private val s: String) {
        private var i = 0

        fun parseRoot(): Any? {
            val v = value()
            ws()
            require(i == s.length) { "fazladan karakter" }
            return v
        }

        private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }

        private fun value(): Any? {
            ws()
            require(i < s.length) { "beklenmeyen son" }
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("beklenmeyen '$c'")
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            require(s.startsWith(word, i)) { "geçersiz değer" }
            i += word.length
            return v
        }

        private fun num(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDouble()
        }

        private fun str(): String {
            i++ // "
            val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "kapanmamış dizge" }
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "kaçış" }
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> { require(i + 4 <= s.length); sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> error("geçersiz kaçış")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun arr(): List<Any?> {
            i++ // [
            val out = ArrayList<Any?>()
            ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                out += value()
                ws()
                require(i < s.length)
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return out
                    else -> error("dizi")
                }
            }
        }

        private fun obj(): Map<String, Any?> {
            i++ // {
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                ws()
                require(i < s.length && s[i] == '"') { "anahtar" }
                val k = str()
                ws()
                require(i < s.length && s[i] == ':') { ":" }
                i++
                out[k] = value()
                ws()
                require(i < s.length)
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return out
                    else -> error("nesne")
                }
            }
        }
    }
}
