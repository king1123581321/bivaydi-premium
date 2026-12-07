package com.bivaydi.premium.feature.launcher.applibrary

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Yerel başlatma sayacı (yalnız bu cihazda, SharedPreferences): Uygulama Arşivi'nden açılan her uygulama
 * için zamanla yarılanan puan ([LaunchRanking]) + "Öneriden kaldır" listesi. Hiçbir yere gönderilmez.
 */
class LaunchStatsStore private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _stats = MutableStateFlow(readStats())
    val stats: StateFlow<Map<String, LaunchScore>> = _stats.asStateFlow()

    private val _hidden = MutableStateFlow(prefs.getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet())
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    private fun readStats(): Map<String, LaunchScore> = prefs.all.mapNotNull { (k, v) ->
        if (!k.startsWith(PREFIX)) return@mapNotNull null
        LaunchRanking.decode(v as? String)?.let { k.removePrefix(PREFIX) to it }
    }.toMap()

    /** Bir açılışı kaydeder (puan yarılanmış eski değer + 1). */
    fun recordLaunch(packageName: String, nowMs: Long = System.currentTimeMillis()) {
        val next = LaunchRanking.bump(_stats.value[packageName], nowMs)
        _stats.value = _stats.value + (packageName to next)
        prefs.edit().putString(PREFIX + packageName, LaunchRanking.encode(next)).apply()
        prune(nowMs)
    }

    /** "Öneriden kaldır" / "Önerilere geri al". */
    fun setHiddenFromSuggestions(packageName: String, hidden: Boolean) {
        val next = if (hidden) _hidden.value + packageName else _hidden.value - packageName
        _hidden.value = next
        prefs.edit().putStringSet(KEY_HIDDEN, HashSet(next)).apply()
    }

    private val _design = MutableStateFlow(LibraryDesign.fromId(prefs.getString(KEY_DESIGN, null)))
    /** Seçili arşiv tasarımı (başlıktaki "⋯" ve Görünüm → "Uygulama Arşivi"). */
    val design: StateFlow<LibraryDesign> = _design.asStateFlow()

    fun setDesign(d: LibraryDesign) {
        _design.value = d
        prefs.edit().putString(KEY_DESIGN, d.id).apply()
    }

    /** Puanı neredeyse sıfıra inmiş kayıtları siler (dosya büyümesin). */
    private fun prune(nowMs: Long) {
        val dead = _stats.value.filter { (_, s) -> LaunchRanking.decayed(s, nowMs) < PRUNE_BELOW }.keys
        if (dead.isEmpty()) return
        _stats.value = _stats.value - dead
        prefs.edit().apply { dead.forEach { remove(PREFIX + it) } }.apply()
    }

    companion object {
        private const val PREFS = "app_library_stats"
        private const val PREFIX = "s:"
        private const val KEY_HIDDEN = "hidden_suggestions"
        // "s:" önekiyle başlamaz → başlatma puanı olarak okunmaz.
        private const val KEY_DESIGN = "library_design"
        private const val PRUNE_BELOW = 0.001

        @Volatile private var instance: LaunchStatsStore? = null

        fun get(context: Context): LaunchStatsStore =
            instance ?: synchronized(this) {
                instance ?: LaunchStatsStore(context.applicationContext).also { instance = it }
            }
    }
}
