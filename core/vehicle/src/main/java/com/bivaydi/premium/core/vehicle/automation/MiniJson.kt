package com.bivaydi.premium.core.vehicle.automation

/**
 * Otomasyon şeması için küçük, bağımsız JSON okuyucu/yazıcı (org.json'a bağlı değil → saf JVM testleri).
 * Değerler: Map<String, Any?> (sıra korunur), List<Any?>, String, Double, Long, Boolean, null.
 * Hata konumu satır:sütun olarak verilir (yapay zekâdan yapıştırılan metinde kullanıcıya gösterilir).
 */
object MiniJson {
    class ParseError(message: String) : IllegalArgumentException(message)

    /** En çok bu kadar karakter okunur (yapıştırılan dev metinler belleği şişirmesin). */
    const val MAX_CHARS = 256 * 1024
    private const val MAX_DEPTH = 32

    fun parse(text: String): Any? {
        if (text.length > MAX_CHARS) throw ParseError("Metin çok uzun (${text.length} karakter)")
        val p = Parser(text)
        p.ws()
        val v = p.value(0)
        p.ws()
        if (!p.end()) p.fail("Fazladan metin")
        return v
    }

    /**
     * Yapay zekâ yanıtındaki JSON'u ayıklar: ```json çitleri, öncesi/sonrası açıklama metni atılır;
     * ilk `{`/`[` ile eşleşen son `}`/`]` arası alınır.
     */
    fun extract(raw: String): String {
        var s = raw.trim()
        val fence = Regex("```(?:json|JSON)?\\s*([\\s\\S]*?)```").find(s)
        if (fence != null) s = fence.groupValues[1].trim()
        val start = s.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return s
        val close = if (s[start] == '{') '}' else ']'
        val end = s.lastIndexOf(close)
        return if (end > start) s.substring(start, end + 1) else s.substring(start)
    }

    fun write(v: Any?, pretty: Boolean = false): String = StringBuilder().also { writeTo(it, v, if (pretty) 0 else -1) }.toString()

    private fun writeTo(sb: StringBuilder, v: Any?, indent: Int) {
        fun nl(level: Int) { if (indent >= 0) { sb.append('\n'); repeat(level) { sb.append("  ") } } }
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v)
            is Int, is Long, is Short, is Byte -> sb.append(v.toString())
            is Number -> {
                val d = v.toDouble()
                require(d.isFinite()) { "JSON sonlu olmayan sayı yazamaz" }
                if (d == Math.rint(d) && kotlin.math.abs(d) < 1e15) sb.append(d.toLong()) else sb.append(d.toString())
            }
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                sb.append('{')
                var first = true
                for ((k, value) in v) {
                    if (!first) sb.append(',')
                    first = false
                    nl(indent + 1)
                    quote(sb, k.toString())
                    sb.append(if (indent >= 0) ": " else ":")
                    writeTo(sb, value, if (indent >= 0) indent + 1 else -1)
                }
                nl(indent)
                sb.append('}')
            }
            is Iterable<*> -> {
                val list = v.toList()
                if (list.isEmpty()) { sb.append("[]"); return }
                // Kısa sayı/dize listeleri tek satırda (ör. "days": [1, 2, 3]).
                val inline = list.all { it == null || it is Number || it is Boolean || (it is String && it.length < 12) }
                sb.append('[')
                list.forEachIndexed { i, item ->
                    if (i > 0) sb.append(if (inline && indent >= 0) ", " else ",")
                    if (!inline) nl(indent + 1)
                    writeTo(sb, item, if (indent >= 0) indent + 1 else -1)
                }
                if (!inline) nl(indent)
                sb.append(']')
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var i = 0
        fun end() = i >= s.length

        fun fail(msg: String): Nothing {
            var line = 1
            var col = 1
            for (k in 0 until minOf(i, s.length)) if (s[k] == '\n') { line++; col = 1 } else col++
            throw ParseError("$msg (satır $line, sütun $col)")
        }

        fun ws() { while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++ }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) fail("Çok derin iç içe yapı")
            if (end()) fail("Beklenmeyen son")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else fail("Beklenmeyen karakter '$c'")
            }
        }

        fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) fail("Geçersiz değer")
            i += word.length
            return v
        }

        fun obj(depth: Int): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            ws()
            if (!end() && s[i] == '}') { i++; return m }
            while (true) {
                ws()
                if (end() || s[i] != '"') fail("Alan adı (\"...\") bekleniyordu")
                val k = str()
                ws()
                if (end() || s[i] != ':') fail("':' bekleniyordu")
                i++
                ws()
                m[k] = value(depth + 1)
                ws()
                if (end()) fail("'}' bekleniyordu")
                when (s[i]) {
                    ',' -> { i++; ws(); if (!end() && s[i] == '}') fail("Sondaki virgül") }
                    '}' -> { i++; return m }
                    else -> fail("',' ya da '}' bekleniyordu")
                }
            }
        }

        fun arr(depth: Int): List<Any?> {
            val l = ArrayList<Any?>()
            i++
            ws()
            if (!end() && s[i] == ']') { i++; return l }
            while (true) {
                ws()
                l += value(depth + 1)
                ws()
                if (end()) fail("']' bekleniyordu")
                when (s[i]) {
                    ',' -> { i++; ws(); if (!end() && s[i] == ']') fail("Sondaki virgül") }
                    ']' -> { i++; return l }
                    else -> fail("',' ya da ']' bekleniyordu")
                }
            }
        }

        fun str(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                if (end()) fail("Kapanmamış dize")
                val c = s[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (end()) fail("Kapanmamış kaçış")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail("Eksik \\u kaçışı")
                                val h = s.substring(i, i + 4).toIntOrNull(16) ?: fail("Geçersiz \\u kaçışı")
                                sb.append(h.toChar()); i += 4
                            }
                            else -> fail("Geçersiz kaçış '\\$e'")
                        }
                    }
                    c < ' ' -> fail("Dize içinde denetim karakteri")
                    else -> sb.append(c)
                }
            }
        }

        fun num(): Any {
            val st = i
            if (s[i] == '-') i++
            while (i < s.length && s[i] in '0'..'9') i++
            var dbl = false
            if (i < s.length && s[i] == '.') { dbl = true; i++; while (i < s.length && s[i] in '0'..'9') i++ }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                dbl = true; i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                while (i < s.length && s[i] in '0'..'9') i++
            }
            val t = s.substring(st, i)
            if (t == "-" || t.isEmpty()) fail("Geçersiz sayı")
            return if (dbl) t.toDoubleOrNull() ?: fail("Geçersiz sayı") else t.toLongOrNull() ?: t.toDoubleOrNull() ?: fail("Geçersiz sayı")
        }
    }
}
