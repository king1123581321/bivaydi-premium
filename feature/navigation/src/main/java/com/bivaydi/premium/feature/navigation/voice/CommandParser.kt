package com.bivaydi.premium.feature.navigation.voice

import java.util.Locale

enum class PlaceKind(val label: String, val dative: String) {
    HOME("Ev", "Eve"),
    WORK("İş", "İşe"),
}

/** Çözümlenmiş sesli komut. Klima komutları ARACA GİTMEZ (bkz. [VoiceCommandExecutor]). */
sealed interface VoiceCommand {
    data object MediaPause : VoiceCommand
    data object MediaPlay : VoiceCommand
    data object MediaNext : VoiceCommand
    data object MediaPrevious : VoiceCommand
    data class Navigate(val place: PlaceKind) : VoiceCommand
    data object OpenAr : VoiceCommand
    data object OpenMap : VoiceCommand
    data object OpenDial : VoiceCommand
    /** "Ahmet'i ara" — [query] rehberde aranacak ad (ya da söylenen numara), normalleştirilmiş. */
    data class Call(val query: String) : VoiceCommand
    /** "son aramalar", "cevapsız aramalar". */
    data object RecentCalls : VoiceCommand
    /** "telefonu aç" / "rehberi aç" ([contacts] = Rehber sekmesi). */
    data class OpenPhone(val contacts: Boolean) : VoiceCommand
    /** "klimayı 21 yap" vb. — yalnız sözlü yönlendirme; [targetC] bilgi amaçlı. */
    data class Climate(val targetC: Int?) : VoiceCommand
    data class Unknown(val text: String) : VoiceCommand
}

/**
 * Kurallı, saf Kotlin Türkçe komut çözümleyici (çevrimdışı; birim test edilir).
 * Önce Türkçe normalleştirme (tr küçük harf, ı/ğ/ü/ş/ö/ç → i/g/u/s/o/c, noktalama → boşluk), sonra
 * öncelik sırasıyla: klima › ev/iş rotası › ekranlar (AR, harita, kadran) › medya (sonraki/önceki/durdur/oynat).
 */
object CommandParser {
    private val TR = Locale("tr", "TR")

    fun normalize(text: String): String {
        val lower = text.lowercase(TR).replace("̇", "") // varsayılan yerelde "İ" → "i̇" kalıntısı
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            sb.append(
                when (ch) {
                    'ı', 'î', 'ï' -> 'i'
                    'ğ' -> 'g'
                    'ü', 'û' -> 'u'
                    'ş' -> 's'
                    'ö' -> 'o'
                    'ç' -> 'c'
                    'â', 'à', 'á' -> 'a'
                    'é', 'è' -> 'e'
                    '\'', '’', '`' -> ' '
                    else -> if (ch.isLetterOrDigit()) ch else ' '
                },
            )
        }
        return sb.toString().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Tanıyıcının aday listesinden ilk anlaşılanı; hiçbiri değilse ilkine göre [VoiceCommand.Unknown]. */
    fun parseBest(candidates: List<String>): VoiceCommand {
        for (c in candidates) {
            val cmd = parse(c)
            if (cmd !is VoiceCommand.Unknown) return cmd
        }
        return VoiceCommand.Unknown(candidates.firstOrNull().orEmpty())
    }

    fun parse(text: String): VoiceCommand {
        val norm = normalize(text)
        val t = norm.split(' ').filter { it.isNotEmpty() }
        if (t.isEmpty()) return VoiceCommand.Unknown(text)
        fun pre(vararg stems: String) = t.any { tok -> stems.any { tok.startsWith(it) } }
        fun exact(vararg words: String) = t.any { it in words }

        // 1) Klima / ısıtma — araca komut YOK; yalnız yönlendirme.
        if (pre("klima", "isit", "sicaklig", "sicaklik", "derece", "sogut", "kalorifer", "havalandirma", "defrost") ||
            exact("isi", "isiyi", "fan", "fani", "bugu", "buguyu", "bugusunu")
        ) {
            return VoiceCommand.Climate(parseTemperature(t))
        }

        // 2) Kayıtlı yerlere rota
        val navVerb = pre("git", "gid", "gotur", "rota", "yol", "navigasyon", "don", "sur", "yonlendir")
        val shortPhrase = t.size <= 2
        if (exact("ev", "eve", "evim", "evime", "evimize", "evimiz", "evde", "home") && (navVerb || shortPhrase)) {
            return VoiceCommand.Navigate(PlaceKind.HOME)
        }
        if (exact("is", "ise", "isim", "isime", "isyeri", "isyerine", "isyerim", "isyerime", "ofis", "ofise", "ofisime", "buro", "buroya", "work") &&
            (navVerb || shortPhrase)
        ) {
            return VoiceCommand.Navigate(PlaceKind.WORK)
        }

        // 3) Telefon: son aramalar › "X'i ara" › telefon/rehber ekranı (klima ve kayıtlı yer komutlarından sonra).
        parsePhone(t)?.let { return it }

        // 4) Ekranlar
        if (exact("ar") || norm.contains(Regex("(^| )a r( |$)")) || pre("artirilmis", "kamera")) return VoiceCommand.OpenAr
        if (pre("harita")) return VoiceCommand.OpenMap
        if (pre("kadran", "gosterge")) return VoiceCommand.OpenDial

        // 5) Medya
        val music = pre("muzi", "sarki", "parca", "radyo", "medya")
        if (pre("sonraki", "ileri", "atla") || exact("gec", "gecir", "next")) return VoiceCommand.MediaNext
        if (pre("onceki") || exact("geri", "basa", "previous")) return VoiceCommand.MediaPrevious
        if (pre("durdur", "duraklat") || exact("dur", "sus", "pause", "stop") || (music && exact("kapat", "kes"))) return VoiceCommand.MediaPause
        if (pre("oynat", "devam") || exact("cal", "calsin", "calistir", "play") || (music && (exact("ac", "baslat") || pre("baslat")))) {
            return VoiceCommand.MediaPlay
        }
        return VoiceCommand.Unknown(text)
    }

    /** "ara" fiilinin söylenişleri (normalleştirilmiş). */
    private val CALL_VERBS = setOf(
        "ara", "arar", "arayin", "arasana", "arayiver", "arayalim", "arayabilir", "arayabilirmisin", "aramak", "aranacak",
    )
    /** Ad olmayan dolgu sözcükleri. */
    private val CALL_FILLERS = setOf(
        "misin", "musun", "misiniz", "lutfen", "hemen", "simdi", "bir", "beni", "bana", "icin", "telefonla", "telefondan",
        "kisisini", "kisiyi", "numarasini", "numarayi", "rehberden", "bul", "ve",
    )
    /** Kesme işaretinden sonra kalan belirtme/yönelme ekleri ("Ahmet'i" → "ahmet i"). */
    private val CASE_SUFFIX_TOKENS = setOf("i", "u", "yi", "yu", "ni", "nu", "a", "e", "ya", "ye", "na", "ne", "yla", "yle", "la", "le")

    /** Telefon komutları; değilse null. [t] normalleştirilmiş sözcükler. */
    fun parsePhone(t: List<String>): VoiceCommand? {
        val callLogWords = t.any { it.startsWith("aramalar") || it == "cagrilar" || it == "cagrilari" }
        if (callLogWords || t.any { it.startsWith("cevapsiz") } ||
            (t.any { it == "arama" || it.startsWith("cagri") } && t.any { it.startsWith("gecmis") || it.startsWith("kayit") || it.startsWith("liste") || it == "son" })
        ) return VoiceCommand.RecentCalls
        val verbAt = t.indexOfFirst { it in CALL_VERBS }
        if (verbAt >= 0) {
            val name = t.filterIndexed { i, w -> i != verbAt && w !in CALL_VERBS && w !in CALL_FILLERS }
                .filterIndexed { i, w -> !(i > 0 && w in CASE_SUFFIX_TOKENS) }
            val q = name.joinToString(" ").trim()
            return if (q.isEmpty() || q == "telefon" || q == "telefonu") VoiceCommand.OpenPhone(contacts = false) else VoiceCommand.Call(q)
        }
        val open = t.any { it == "ac" || it == "acar" || it.startsWith("goster") || it == "git" }
        if (t.any { it.startsWith("rehber") || it == "kisiler" || it == "kisileri" }) {
            if (open || t.size <= 2) return VoiceCommand.OpenPhone(contacts = true)
        }
        if (t.any { it == "telefon" || it == "telefonu" || it == "tus" || it.startsWith("tuslar") }) {
            if (open || t.size <= 2) return VoiceCommand.OpenPhone(contacts = false)
        }
        return null
    }

    private val UNITS = mapOf(
        "bir" to 1, "iki" to 2, "uc" to 3, "dort" to 4, "bes" to 5,
        "alti" to 6, "yedi" to 7, "sekiz" to 8, "dokuz" to 9,
    )
    private val TENS = mapOf("on" to 10, "yirmi" to 20, "otuz" to 30)

    /** "21", "21 derece", "yirmi bir", "yirmibir" → 21. Yalnız 10..35 makul kabin sıcaklığı. */
    fun parseTemperature(tokens: List<String>): Int? {
        for ((i, tok) in tokens.withIndex()) {
            val digits = tok.takeWhile { it.isDigit() }
            if (digits.isNotEmpty()) {
                val v = digits.toIntOrNull()
                if (v != null && v in 10..35) return v
            }
            for ((tw, tv) in TENS) {
                if (!tok.startsWith(tw)) continue
                val rest = tok.removePrefix(tw)
                if (rest.isEmpty()) {
                    val next = tokens.getOrNull(i + 1)?.let { n -> UNITS.entries.firstOrNull { n.startsWith(it.key) }?.value } ?: 0
                    return (tv + next).takeIf { it in 10..35 }
                }
                UNITS.entries.firstOrNull { rest.startsWith(it.key) }?.let { return (tv + it.value).takeIf { v -> v in 10..35 } }
            }
        }
        return null
    }
}
