package com.bivaydi.premium.feature.launcher.studio

/*
 * Kadran Atölyesi için küçük, güvenli JSON ayrıştırıcı (saf Kotlin, Android'siz; birim testli).
 * org.json'dan farkı: her değerin satır/sütununu tutar → doğrulayıcı "Satır 12, elements[3].bind" diyebilir.
 * Sınırlar: en çok [KadranJson.MAX_CHARS] karakter, [KadranJson.MAX_DEPTH] iç içelik, dize ≤ [KadranJson.MAX_STRING].
 */

sealed class JNode {
    abstract val line: Int
    abstract val col: Int

    class Obj(val fields: LinkedHashMap<String, JNode>, val keyPos: Map<String, Pair<Int, Int>>, override val line: Int, override val col: Int) : JNode() {
        operator fun get(k: String): JNode? = fields[k]
    }
    class Arr(val items: List<JNode>, override val line: Int, override val col: Int) : JNode()
    class Str(val value: String, override val line: Int, override val col: Int) : JNode()
    class Num(val value: Double, override val line: Int, override val col: Int) : JNode()
    class Bool(val value: Boolean, override val line: Int, override val col: Int) : JNode()
    class Null(override val line: Int, override val col: Int) : JNode()

    /** Okunur tür adı (Türkçe hata metinleri için). */
    val kind: String get() = when (this) {
        is Obj -> "nesne"; is Arr -> "dizi"; is Str -> "metin"; is Num -> "sayı"; is Bool -> "boolean"; is Null -> "null"
    }
}

class KadranJsonException(message: String, val line: Int, val col: Int) : Exception(message)

object KadranJson {
    const val MAX_CHARS = 48 * 1024
    const val MAX_DEPTH = 10
    const val MAX_STRING = 400

    /**
     * Metni ayrıştırır. Yapay zekâ yanıtından yapıştırılan ```json … ``` çiti ve çevresindeki açıklama metni
     * hoş görülür: ilk `{` ile ona denk gelen son `}` arası okunur (satır numaraları özgün metne göredir).
     */
    fun parse(text: String): JNode {
        if (text.length > MAX_CHARS) throw KadranJsonException("Metin çok uzun (${text.length} karakter; en çok $MAX_CHARS)", 1, 1)
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end < start) {
            if (text.isBlank()) throw KadranJsonException("Metin boş: kadran JSON'unu yapıştırın", 1, 1)
            throw KadranJsonException("JSON nesnesi bulunamadı: metin { ile başlamalı", 1, 1)
        }
        val p = Parser(text, start, end + 1)
        val node = p.value(0)
        p.skipWs()
        if (p.i < p.end) p.fail("Nesne bittikten sonra fazladan metin var")
        return node
    }

    private class Parser(val s: String, var i: Int, val end: Int) {
        private var line = 1
        private var lineStart = 0

        init {
            // Başlangıca kadarki satırları say (çit/açıklama metni satır numarasını kaydırmasın).
            for (j in 0 until i) if (s[j] == '\n') { line++; lineStart = j + 1 }
        }

        private val col get() = i - lineStart + 1

        fun fail(msg: String): Nothing = throw KadranJsonException(msg, line, col)

        fun skipWs() {
            while (i < end) {
                val c = s[i]
                when {
                    c == '\n' -> { line++; i++; lineStart = i }
                    c == ' ' || c == '\t' || c == '\r' -> i++
                    // Yapay zekâ bazen yorum ekler: // ve /* */ hoş görülür.
                    c == '/' && i + 1 < end && s[i + 1] == '/' -> { while (i < end && s[i] != '\n') i++ }
                    c == '/' && i + 1 < end && s[i + 1] == '*' -> {
                        i += 2
                        while (i < end && !(s[i] == '*' && i + 1 < end && s[i + 1] == '/')) {
                            if (s[i] == '\n') { line++; lineStart = i + 1 }
                            i++
                        }
                        if (i >= end) fail("Kapanmamış /* yorum")
                        i += 2
                    }
                    else -> return
                }
            }
        }

        fun value(depth: Int): JNode {
            if (depth > MAX_DEPTH) fail("Çok derin iç içe yapı (en çok $MAX_DEPTH)")
            skipWs()
            if (i >= end) fail("Beklenmeyen son: değer eksik")
            val l = line
            val c0 = col
            return when (val c = s[i]) {
                '{' -> obj(depth, l, c0)
                '[' -> arr(depth, l, c0)
                '"' -> JNode.Str(str(), l, c0)
                't' -> { word("true"); JNode.Bool(true, l, c0) }
                'f' -> { word("false"); JNode.Bool(false, l, c0) }
                'n' -> { word("null"); JNode.Null(l, c0) }
                '\'' -> fail("Metinler çift tırnakla (\") yazılmalı, tek tırnak (') değil")
                else -> if (c == '-' || c in '0'..'9') JNode.Num(num(), l, c0) else fail("Beklenmeyen karakter '${c}'")
            }
        }

        private fun word(w: String) {
            if (!s.startsWith(w, i) || i + w.length > end) fail("Geçersiz değer (true/false/null bekleniyordu)")
            i += w.length
        }

        private fun obj(depth: Int, l: Int, c0: Int): JNode.Obj {
            i++ // {
            val map = LinkedHashMap<String, JNode>()
            val pos = HashMap<String, Pair<Int, Int>>()
            skipWs()
            if (i < end && s[i] == '}') { i++; return JNode.Obj(map, pos, l, c0) }
            while (true) {
                skipWs()
                if (i >= end) fail("Nesne kapanmadı: } eksik")
                if (s[i] == '}') fail("Son alandan sonra fazladan virgül var")
                if (s[i] != '"') fail("Alan adı çift tırnak içinde olmalı")
                val kl = line
                val kc = col
                val key = str()
                if (map.containsKey(key)) throw KadranJsonException("Yinelenen alan adı \"$key\"", kl, kc)
                skipWs()
                if (i >= end || s[i] != ':') fail("\"$key\" alanından sonra : bekleniyordu")
                i++
                map[key] = value(depth + 1)
                pos[key] = kl to kc
                skipWs()
                if (i >= end) fail("Nesne kapanmadı: } eksik")
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return JNode.Obj(map, pos, l, c0) }
                    else -> fail("Alanlar arasında virgül ya da } bekleniyordu")
                }
            }
        }

        private fun arr(depth: Int, l: Int, c0: Int): JNode.Arr {
            i++ // [
            val items = ArrayList<JNode>()
            skipWs()
            if (i < end && s[i] == ']') { i++; return JNode.Arr(items, l, c0) }
            while (true) {
                skipWs()
                if (i < end && s[i] == ']') fail("Son öğeden sonra fazladan virgül var")
                items += value(depth + 1)
                skipWs()
                if (i >= end) fail("Dizi kapanmadı: ] eksik")
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return JNode.Arr(items, l, c0) }
                    else -> fail("Öğeler arasında virgül ya da ] bekleniyordu")
                }
            }
        }

        private fun str(): String {
            i++ // "
            val sb = StringBuilder()
            while (true) {
                if (i >= end) fail("Metin kapanmadı: \" eksik")
                val c = s[i]
                when {
                    c == '"' -> { i++; break }
                    c == '\n' -> fail("Metin içinde satır sonu olamaz (\\n kullanın)")
                    c == '\\' -> {
                        if (i + 1 >= end) fail("Yarım kaçış dizisi")
                        when (val e = s[i + 1]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                if (i + 6 > end) fail("Yarım \\u kaçışı")
                                val hex = s.substring(i + 2, i + 6)
                                val v = hex.toIntOrNull(16) ?: fail("Geçersiz \\u kaçışı")
                                sb.append(v.toChar())
                                i += 4
                            }
                            else -> fail("Geçersiz kaçış \\$e")
                        }
                        i += 2
                    }
                    else -> { sb.append(c); i++ }
                }
                if (sb.length > MAX_STRING) fail("Metin çok uzun (en çok $MAX_STRING karakter)")
            }
            return sb.toString()
        }

        private fun num(): Double {
            val st = i
            if (s[i] == '-') i++
            while (i < end && (s[i].isDigit() || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            val t = s.substring(st, i)
            val d = t.toDoubleOrNull() ?: fail("Geçersiz sayı \"$t\"")
            if (d.isNaN() || d.isInfinite()) fail("Geçersiz sayı \"$t\"")
            return d
        }
    }

    // ------------------------------------------------------------ yazıcı (dışa aktarma)

    /** Düğümü girintili JSON metnine çevirir (2 boşluk). */
    fun write(n: JNode, indent: Int = 0): String {
        val sb = StringBuilder()
        writeTo(sb, n, indent)
        return sb.toString()
    }

    private fun writeTo(sb: StringBuilder, n: JNode, ind: Int) {
        val pad = "  ".repeat(ind + 1)
        val close = "  ".repeat(ind)
        when (n) {
            is JNode.Obj -> {
                if (n.fields.isEmpty()) { sb.append("{}"); return }
                // Kısa, yalnız basit değerli nesneler tek satır (öğeler okunur kalsın).
                val simple = n.fields.values.all { it !is JNode.Obj && it !is JNode.Arr } && n.fields.size <= 12
                if (simple && ind >= 2) {
                    sb.append("{ ")
                    n.fields.entries.forEachIndexed { k, (key, v) ->
                        if (k > 0) sb.append(", ")
                        sb.append(quote(key)).append(": "); writeTo(sb, v, ind + 1)
                    }
                    sb.append(" }")
                    return
                }
                sb.append("{\n")
                n.fields.entries.forEachIndexed { k, (key, v) ->
                    sb.append(pad).append(quote(key)).append(": ")
                    writeTo(sb, v, ind + 1)
                    if (k < n.fields.size - 1) sb.append(',')
                    sb.append('\n')
                }
                sb.append(close).append('}')
            }
            is JNode.Arr -> {
                if (n.items.isEmpty()) { sb.append("[]"); return }
                if (n.items.all { it is JNode.Str || it is JNode.Num }) {
                    sb.append('[')
                    n.items.forEachIndexed { k, v -> if (k > 0) sb.append(", "); writeTo(sb, v, ind + 1) }
                    sb.append(']')
                    return
                }
                sb.append("[\n")
                n.items.forEachIndexed { k, v ->
                    sb.append(pad); writeTo(sb, v, ind + 1)
                    if (k < n.items.size - 1) sb.append(',')
                    sb.append('\n')
                }
                sb.append(close).append(']')
            }
            is JNode.Str -> sb.append(quote(n.value))
            is JNode.Num -> sb.append(numText(n.value))
            is JNode.Bool -> sb.append(n.value)
            is JNode.Null -> sb.append("null")
        }
    }

    fun numText(d: Double): String =
        if (d == Math.floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()

    fun quote(v: String): String {
        val sb = StringBuilder("\"")
        for (c in v) when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\"); '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        return sb.append('"').toString()
    }

    /** Kök nesnede bir metin alanını değiştirir/ekler (ör. yeniden adlandırma); yeni düğüm döner. */
    fun withString(root: JNode.Obj, key: String, value: String): JNode.Obj {
        val m = LinkedHashMap(root.fields)
        m[key] = JNode.Str(value, 0, 0)
        return JNode.Obj(m, root.keyPos, root.line, root.col)
    }
}
