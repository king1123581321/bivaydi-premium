package com.bivaydi.premium.feature.media.music

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Çalma geçmişi (yalnız bu cihazda, uygulamanın özel tercihleri): son çalınanlar (≤50 içerik adresi),
 * çalma sayıları (≤500 parça) ve Beğenilenler. Ana Sayfa'daki "Son çalınanlar" / "Sık çalınanlar" buradan.
 */
object MusicHistory {
    private const val PREFS = "bivaydi_music"

    data class Snapshot(
        val recent: List<String> = emptyList(),
        val counts: Map<String, Int> = emptyMap(),
        val lastPlayed: Map<String, Long> = emptyMap(),
        val favorites: List<String> = emptyList(),
    )

    private val _state = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = _state.asStateFlow()
    @Volatile private var loaded = false

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun load(ctx: Context): Snapshot {
        if (loaded) return _state.value
        val p = prefs(ctx)
        val recent = runCatching { JSONArray(p.getString("recent", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        val favs = runCatching { JSONArray(p.getString("favorites", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        val counts = HashMap<String, Int>()
        val last = HashMap<String, Long>()
        runCatching {
            val o = JSONObject(p.getString("counts", "{}") ?: "{}")
            o.keys().forEach { k ->
                val v = o.optJSONArray(k) ?: return@forEach
                counts[k] = v.optInt(0); last[k] = v.optLong(1)
            }
        }
        _state.value = Snapshot(recent, counts, last, favs)
        loaded = true
        return _state.value
    }

    fun favorites(ctx: Context): List<String> = load(ctx).favorites

    /** Bir parça çalmaya başladı. */
    @Synchronized
    fun recordPlay(ctx: Context, uri: String) {
        val s = load(ctx)
        val now = System.currentTimeMillis()
        val counts = HashMap(s.counts)
        val last = HashMap(s.lastPlayed)
        counts[uri] = (counts[uri] ?: 0) + 1
        last[uri] = now
        // En çok 500 parça tutulur: en eski çalınanlar düşer.
        if (counts.size > 500) {
            last.entries.sortedBy { it.value }.take(counts.size - 500).forEach { counts.remove(it.key); last.remove(it.key) }
        }
        val next = s.copy(recent = MusicLogic.pushRecent(s.recent, uri), counts = counts, lastPlayed = last)
        _state.value = next
        save(ctx, next)
    }

    @Synchronized
    fun toggleFavorite(ctx: Context, uri: String) {
        val s = load(ctx)
        val favs = if (uri in s.favorites) s.favorites - uri else listOf(uri) + s.favorites
        val next = s.copy(favorites = favs)
        _state.value = next
        save(ctx, next)
        LocalLibrary.refresh(ctx, 200L)
    }

    private fun save(ctx: Context, s: Snapshot) {
        val counts = JSONObject()
        s.counts.forEach { (k, v) -> counts.put(k, JSONArray().put(v).put(s.lastPlayed[k] ?: 0L)) }
        prefs(ctx).edit()
            .putString("recent", JSONArray(s.recent).toString())
            .putString("favorites", JSONArray(s.favorites).toString())
            .putString("counts", counts.toString())
            .apply()
    }
}
