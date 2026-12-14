package com.bivaydi.premium.core.ui

import org.json.JSONObject

/** Ana ekranda gösterilebilecek widget kimlikleri. */
object WidgetIds {
    const val SPEED = "speed"
    const val BATTERY = "battery"
    const val NAVIGATION = "navigation"
    const val TPMS = "tpms"
    const val SENTRY = "sentry"
    const val MEDIA = "media"
    val ALL = listOf(SPEED, BATTERY, NAVIGATION, TPMS, SENTRY, MEDIA)
}

data class WidgetConfig(val id: String, val enabled: Boolean, val order: Int)

/** Çalışma zamanında `ui_config.json` ile değiştirilebilen tema + widget yapılandırması. */
data class ThemeConfig(
    val backgroundArgb: Long,
    val cardArgb: Long,
    val cardAlpha: Float,
    val cornerRadiusDp: Int,
    val accentArgb: Long,
    val successArgb: Long,
    val widgets: List<WidgetConfig>,
) {
    val enabledWidgetIds: List<String>
        get() = widgets.filter { it.enabled }.sortedBy { it.order }.map { it.id }

    companion object {
        val Default = ThemeConfig(
            // CarPlay katmanlı koyu sistem: BackgroundPrimary / SurfaceCard (bkz. CarTokens)
            backgroundArgb = 0xFF0F1115L,
            cardArgb = 0xFF181B22L,
            cardAlpha = 0.96f,
            cornerRadiusDp = 24,
            accentArgb = 0xFF0A84FFL,
            successArgb = 0xFF30D158L,
            widgets = WidgetIds.ALL.mapIndexed { i, id -> WidgetConfig(id, true, i) },
        )
    }
}

/**
 * Hatalı/eksik alanlarda çökmez; her alan için varsayılana döner.
 * Örnek:
 * {"background":"#05070B","card":"#111722","cardAlpha":0.86,"cornerRadius":24,
 *  "accent":"#0A84FF","success":"#30D158",
 *  "widgets":[{"id":"speed","enabled":true},{"id":"battery","enabled":false}]}
 */
object ThemeConfigParser {

    fun parse(json: String?): ThemeConfig {
        val d = ThemeConfig.Default
        if (json.isNullOrBlank()) return d
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return d

        val widgets = runCatching {
            val arr = root.optJSONArray("widgets") ?: return@runCatching d.widgets
            val seen = mutableSetOf<String>()
            val parsed = mutableListOf<WidgetConfig>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                if (id !in WidgetIds.ALL || !seen.add(id)) continue
                parsed += WidgetConfig(id, o.optBoolean("enabled", true), o.optInt("order", i))
            }
            // Yapılandırmada geçmeyen widget'lar sona, kapalı olarak eklenir.
            WidgetIds.ALL.filter { it !in seen }.forEachIndexed { j, id ->
                parsed += WidgetConfig(id, false, parsed.size + j)
            }
            parsed
        }.getOrDefault(d.widgets)

        return ThemeConfig(
            backgroundArgb = parseHexColor(root.optString("background", "").ifEmpty { null }, d.backgroundArgb),
            cardArgb = parseHexColor(root.optString("card", "").ifEmpty { null }, d.cardArgb),
            cardAlpha = root.optDouble("cardAlpha", d.cardAlpha.toDouble()).toFloat()
                .let { if (it.isNaN()) d.cardAlpha else it.coerceIn(0f, 1f) },
            cornerRadiusDp = root.optInt("cornerRadius", d.cornerRadiusDp).coerceIn(0, 64),
            accentArgb = parseHexColor(root.optString("accent", "").ifEmpty { null }, d.accentArgb),
            successArgb = parseHexColor(root.optString("success", "").ifEmpty { null }, d.successArgb),
            widgets = widgets,
        )
    }

    /**
     * [override] anahtarları [base] üstüne yazılır (widgets dizisi bütün olarak değişir), sonra [parse].
     * Bozuk override yok sayılır; bozuk base yerine boş nesne kullanılır.
     */
    fun parseWithOverride(base: String?, override: String?): ThemeConfig {
        if (override.isNullOrBlank()) return parse(base)
        val o = runCatching { JSONObject(override) }.getOrNull() ?: return parse(base)
        val merged = runCatching { JSONObject(base ?: "{}") }.getOrNull() ?: JSONObject()
        for (k in o.keys()) merged.put(k, o.get(k))
        return parse(merged.toString())
    }

    /** "#RRGGBB" veya "#AARRGGBB" → ARGB Long. Geçersizse [fallback]. */
    fun parseHexColor(hex: String?, fallback: Long): Long {
        val s = hex?.trim()?.removePrefix("#") ?: return fallback
        if (s.isEmpty() || s.any { it.lowercaseChar() !in "0123456789abcdef" }) return fallback
        return when (s.length) {
            6 -> 0xFF000000L or s.toLong(16)
            8 -> s.toLong(16)
            else -> fallback
        }
    }
}
