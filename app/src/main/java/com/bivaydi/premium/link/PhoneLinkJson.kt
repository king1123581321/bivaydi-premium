package com.bivaydi.premium.link

import org.json.JSONArray
import org.json.JSONObject

/** Map/List ↔ JSON (org.json). Saf mantık ([PhoneCommandParser], [PhoneStatusBuilder]) org.json görmez. */
object PhoneLinkJson {
    fun encode(m: Map<String, Any?>): String = toJson(m).toString()

    fun decodeObject(text: String): Map<String, Any?>? =
        if (text.length > 16 * 1024) null else runCatching { toMap(JSONObject(text)) }.getOrNull()

    fun toMap(o: JSONObject): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            out[k] = unwrap(o.opt(k))
        }
        return out
    }

    private fun unwrap(v: Any?): Any? = when {
        v == null || v == JSONObject.NULL -> null
        v is JSONObject -> toMap(v)
        v is JSONArray -> (0 until v.length()).map { unwrap(v.opt(it)) }
        else -> v
    }

    private fun toJson(v: Any?): Any = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().also { o -> v.forEach { (k, x) -> o.put(k.toString(), toJson(x)) } }
        is Iterable<*> -> JSONArray().also { a -> v.forEach { a.put(toJson(it)) } }
        is Float -> if (v.isFinite()) v.toDouble() else JSONObject.NULL
        is Double -> if (v.isFinite()) v else JSONObject.NULL
        is Number, is Boolean, is String -> v
        is Enum<*> -> v.name
        else -> v.toString()
    }
}
