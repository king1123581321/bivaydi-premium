package com.bivaydi.premium.core.vehicle.automation

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Akışlar, düzenleyici taslağı ve çalışma günlüğü (ayrı tercih dosyası `bivaydi_automation`; AppSettings'e dokunmaz).
 * Akışlar şema JSON'u olarak saklanır: içe/dışa aktarma ile aynı biçim. Bozuk kayıt → boş liste (uygulama çökmez).
 */
class AutomationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_automation", Context.MODE_PRIVATE)

    private val _flows = MutableStateFlow(load())
    val flows: StateFlow<List<AutomationFlow>> = _flows.asStateFlow()

    private val _draft = MutableStateFlow(prefs.getString(KEY_DRAFT, null)?.let { decodeOne(it) })
    /** Kaydetmeden çıkılan düzenleyici içeriği (tek taslak). */
    val draft: StateFlow<AutomationFlow?> = _draft.asStateFlow()

    private val _log = MutableStateFlow(AutomationLog.decode(prefs.getString(KEY_LOG, null)))
    val log: StateFlow<List<RunRecord>> = _log.asStateFlow()

    private fun load(): List<AutomationFlow> {
        val raw = prefs.getString(KEY_FLOWS, null) ?: return emptyList()
        // Kayıtlı veri de aynı doğrulayıcıdan geçer; tek tek bozuk akışlar atlanır.
        // comfortEnabled = true: ana anahtar kapatılınca konfor akışları silinmesin (yürütmede ayrıca denetlenir).
        val all = AutomationCodec.decode(raw, comfortEnabled = true)
        if (all.ok) return all.flows
        val list = (runCatching { MiniJson.parse(raw) }.getOrNull() as? Map<*, *>)?.get("flows") as? List<*> ?: return emptyList()
        return list.mapNotNull { f -> decodeOne(MiniJson.write(f)) }
    }

    private fun decodeOne(json: String): AutomationFlow? =
        AutomationCodec.decode(json, comfortEnabled = true).takeIf { it.ok }?.flows?.firstOrNull()

    private fun persist(list: List<AutomationFlow>) {
        prefs.edit().putString(KEY_FLOWS, AutomationCodec.encodeDocument(list, pretty = false)).apply()
        _flows.value = list
    }

    @Synchronized fun upsert(f: AutomationFlow) {
        val cur = _flows.value
        persist(if (cur.any { it.id == f.id }) cur.map { if (it.id == f.id) f else it } else cur + f)
    }

    @Synchronized fun delete(id: String) = persist(_flows.value.filterNot { it.id == id })

    @Synchronized fun setEnabled(id: String, on: Boolean) = persist(_flows.value.map { if (it.id == id) it.copy(enabled = on) else it })

    @Synchronized fun move(id: String, delta: Int) {
        val l = _flows.value.toMutableList()
        val i = l.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in l.indices) return
        l.add(j, l.removeAt(i))
        persist(l)
    }

    /** İçe aktarma: aynı kimlik varsa yeni kimlik verilir (üzerine yazılmaz). */
    @Synchronized fun importAll(list: List<AutomationFlow>): Int {
        val cur = _flows.value
        val ids = cur.map { it.id }.toMutableSet()
        val add = list.map { f -> if (f.id in ids) f.copy(id = AutomationCodec.randomId()) else f }.onEach { ids += it.id }
        val room = (MAX_FLOWS - cur.size).coerceAtLeast(0)
        persist(cur + add.take(room))
        return minOf(add.size, room)
    }

    fun exportAll(): String = AutomationCodec.encodeDocument(_flows.value)

    fun saveDraft(f: AutomationFlow?) {
        if (f == null) prefs.edit().remove(KEY_DRAFT).apply() else prefs.edit().putString(KEY_DRAFT, AutomationCodec.encodeFlow(f, pretty = false)).apply()
        _draft.value = f
    }

    @Synchronized fun appendLog(r: RunRecord) {
        val l = AutomationLog.append(_log.value, r)
        _log.value = l
        prefs.edit().putString(KEY_LOG, AutomationLog.encode(l)).apply()
    }

    fun clearLog() { _log.value = emptyList(); prefs.edit().remove(KEY_LOG).apply() }

    companion object {
        const val MAX_FLOWS = 50
        private const val KEY_FLOWS = "flows"
        private const val KEY_DRAFT = "draft"
        private const val KEY_LOG = "log"
    }
}
