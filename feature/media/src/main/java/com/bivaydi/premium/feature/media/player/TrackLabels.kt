package com.bivaydi.premium.feature.media.player

import java.util.Locale

/** İz etiketleri ve süre biçimi (saf işlevler; birim testli). */
object TrackLabels {
    private val NAMES = mapOf(
        "tr" to "Türkçe", "tur" to "Türkçe",
        "en" to "İngilizce", "eng" to "İngilizce",
        "de" to "Almanca", "deu" to "Almanca", "ger" to "Almanca",
        "fr" to "Fransızca", "fra" to "Fransızca", "fre" to "Fransızca",
        "es" to "İspanyolca", "spa" to "İspanyolca",
        "it" to "İtalyanca", "ita" to "İtalyanca",
        "ru" to "Rusça", "rus" to "Rusça",
        "ar" to "Arapça", "ara" to "Arapça",
        "ja" to "Japonca", "jpn" to "Japonca",
        "ko" to "Korece", "kor" to "Korece",
        "zh" to "Çince", "chi" to "Çince", "zho" to "Çince",
        "nl" to "Felemenkçe", "nld" to "Felemenkçe", "dut" to "Felemenkçe",
        "pt" to "Portekizce", "por" to "Portekizce",
        "el" to "Yunanca", "ell" to "Yunanca", "gre" to "Yunanca",
        "fa" to "Farsça", "per" to "Farsça", "fas" to "Farsça",
        "az" to "Azerbaycan Türkçesi", "aze" to "Azerbaycan Türkçesi",
        "ku" to "Kürtçe", "kur" to "Kürtçe",
        "pl" to "Lehçe", "pol" to "Lehçe",
        "sv" to "İsveççe", "swe" to "İsveççe",
        "hi" to "Hintçe", "hin" to "Hintçe",
    )

    /** "tr", "tr-TR", "tur" → "Türkçe"; bilinmeyen/"und" → null. */
    fun languageName(code: String?): String? {
        val c = code?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "und" && it != "unknown" } ?: return null
        val base = c.substringBefore('-').substringBefore('_')
        NAMES[base]?.let { return it }
        val name = runCatching { Locale(base).getDisplayLanguage(Locale("tr")) }.getOrNull()
        return name?.takeIf { it.isNotBlank() && !it.equals(base, ignoreCase = true) }
            ?.replaceFirstChar { it.titlecase(Locale("tr")) } ?: c
    }

    /** Ses izi: "Türkçe · Dublaj · 5.1", "İngilizce · Orijinal". Akıştaki etiket (ör. "Director's Commentary") önce gelir. */
    fun audio(language: String?, label: String?, channels: Int, dub: Boolean, ordinal: Int, main: Boolean = false): String {
        val parts = ArrayList<String>(3)
        val lang = languageName(language)
        val own = label?.trim()?.takeIf { it.isNotEmpty() }
        parts += own ?: lang ?: "Ses ${ordinal + 1}"
        when {
            dub -> parts += "Dublaj"
            main || (ordinal == 0 && own == null) -> parts += "Orijinal"
        }
        channelsLabel(channels)?.let { parts += it }
        return parts.joinToString(" · ")
    }

    fun channelsLabel(channels: Int): String? = when {
        channels >= 8 -> "7.1"
        channels >= 6 -> "5.1"
        else -> null
    }

    /** Altyazı izi: "Türkçe", "İngilizce · Zorunlu". */
    fun text(language: String?, label: String?, forced: Boolean): String {
        val base = label?.trim()?.takeIf { it.isNotEmpty() } ?: languageName(language) ?: "Altyazı"
        return if (forced) "$base · Zorunlu" else base
    }

    /** 2160 → "4K", 1080 → "1080p". */
    fun quality(height: Int): String = when {
        height >= 2000 -> "4K"
        height >= 1400 -> "1440p"
        else -> "${height}p"
    }

    /** Aynı etiketli seçeneklere sıra numarası ekler: "Türkçe", "Türkçe (2)". */
    fun disambiguate(options: List<TrackOption>): List<TrackOption> {
        val seen = HashMap<String, Int>()
        return options.map { o ->
            val n = (seen[o.label] ?: 0) + 1
            seen[o.label] = n
            if (n == 1) o else o.copy(label = "${o.label} ($n)")
        }
    }

    /** 754_000 → "12:34", 3_723_000 → "1:02:03". */
    fun formatTime(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    /** Dakika → "1 sa 36 dk" / "48 dk". */
    fun runtime(minutes: Int?): String? {
        val m = minutes?.takeIf { it > 0 } ?: return null
        return if (m >= 60) (if (m % 60 == 0) "${m / 60} sa" else "${m / 60} sa ${m % 60} dk") else "$m dk"
    }
}
