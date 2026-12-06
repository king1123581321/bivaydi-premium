package com.bivaydi.premium.feature.media.vod

import org.json.JSONArray
import org.json.JSONObject

// org.json yardımcıları (sağlayıcı ayrıştırıcıları ortak kullanır).

internal fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) optString(k).trim().ifEmpty { null } else null

internal fun JSONObject.optIntOrNull(k: String): Int? {
    if (!has(k) || isNull(k)) return null
    return when (val v = opt(k)) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull() ?: v.trim().toDoubleOrNull()?.toInt()
        else -> null
    }
}

internal fun JSONObject.optDoubleOrNull(k: String): Double? {
    if (!has(k) || isNull(k)) return null
    return when (val v = opt(k)) {
        is Number -> v.toDouble()
        is String -> v.trim().replace(',', '.').toDoubleOrNull()
        else -> null
    }?.takeIf { !it.isNaN() }
}

internal fun JSONArray.strings(): List<String> =
    (0 until length()).mapNotNull { i -> (opt(i) as? String)?.trim()?.ifEmpty { null } }

internal fun JSONObject.optLongOrNull(k: String): Long? {
    if (!has(k) || isNull(k)) return null
    return when (val v = opt(k)) {
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull() ?: v.trim().toDoubleOrNull()?.toLong()
        else -> null
    }
}

/** Dizinin nesneleri (null / nesne olmayanlar atlanır). */
internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
