package com.bivaydi.premium.feature.media.iptv

import org.json.JSONArray
import org.json.JSONObject

/** Son iyi kanal listesi + ölü kanal kaydının JSON biçimi (uygulama dosyalarında). */
object IptvCacheCodec {
    private const val VERSION = 1

    data class Snapshot(val savedAtMs: Long, val channels: List<IptvChannel>)

    fun encode(snapshot: Snapshot): String {
        val arr = JSONArray()
        for (c in snapshot.channels) {
            val streams = JSONArray()
            c.streams.forEach { s ->
                streams.put(
                    JSONObject().put("u", s.url)
                        .apply {
                            s.userAgent?.let { put("ua", it) }
                            s.referrer?.let { put("ref", it) }
                            if (s.geoBlocked) put("geo", true)
                            if (s.notAlwaysOn) put("n247", true)
                        },
                )
            }
            arr.put(
                JSONObject().put("id", c.id).put("name", c.name).put("cat", c.category.name).put("s", streams)
                    .put("g", JSONArray(c.groups))
                    .apply {
                        c.logo?.let { put("logo", it) }
                        c.country?.let { put("cc", it) }
                        c.tvgId?.let { put("tvg", it) }
                    },
            )
        }
        return JSONObject().put("v", VERSION).put("savedAt", snapshot.savedAtMs).put("channels", arr).toString()
    }

    /** Bozuk/eski biçim → null (çağıran yeniden indirir). */
    fun decode(json: String): Snapshot? = runCatching {
        val root = JSONObject(json)
        if (root.optInt("v") != VERSION) return null
        val arr = root.getJSONArray("channels")
        val list = ArrayList<IptvChannel>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val sArr = o.getJSONArray("s")
            val streams = (0 until sArr.length()).map { j ->
                val s = sArr.getJSONObject(j)
                IptvStream(
                    url = s.getString("u"),
                    userAgent = s.optStringOrNull("ua"), referrer = s.optStringOrNull("ref"),
                    geoBlocked = s.optBoolean("geo"), notAlwaysOn = s.optBoolean("n247"),
                )
            }
            if (streams.isEmpty()) continue
            val g = o.optJSONArray("g")
            list += IptvChannel(
                id = o.getString("id"), name = o.getString("name"), streams = streams,
                logo = o.optStringOrNull("logo"),
                groups = if (g == null) emptyList() else (0 until g.length()).map { g.getString(it) },
                country = o.optStringOrNull("cc"), tvgId = o.optStringOrNull("tvg"),
                category = runCatching { IptvCategory.valueOf(o.getString("cat")) }.getOrDefault(IptvCategory.DIGER),
            )
        }
        Snapshot(root.optLong("savedAt"), list)
    }.getOrNull()

    fun encodeDead(dead: DeadChannels): String = JSONObject().apply { dead.until.forEach { (k, v) -> put(k, v) } }.toString()

    fun decodeDead(json: String?): DeadChannels {
        if (json.isNullOrBlank()) return DeadChannels()
        return runCatching {
            val o = JSONObject(json)
            val m = HashMap<String, Long>()
            o.keys().forEach { k -> m[k] = o.getLong(k) }
            DeadChannels(m)
        }.getOrDefault(DeadChannels())
    }

    private fun JSONObject.optStringOrNull(k: String): String? = if (has(k) && !isNull(k)) optString(k).ifEmpty { null } else null
}
