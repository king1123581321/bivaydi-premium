package com.bivaydi.premium.core.vehicle.automation

/** Tek çalışma kaydı. [steps]: eylem başına kısa sonuç ("HTTP POST ev.lan → 200"). */
data class RunRecord(
    val timeMs: Long,
    val flowId: String,
    val flowName: String,
    val trigger: String,
    val ok: Boolean,
    val steps: List<String> = emptyList(),
    /** Çalışmadı (koşul / bekleme) ise nedeni. */
    val skipped: String? = null,
)

/** Son [MAX] çalışma (en yeni başta). Saf: kodlama/çözme MiniJson ile. */
object AutomationLog {
    const val MAX = 100

    fun append(list: List<RunRecord>, r: RunRecord): List<RunRecord> = (listOf(r) + list).take(MAX)

    fun encode(list: List<RunRecord>): String = MiniJson.write(list.take(MAX).map { r ->
        linkedMapOf<String, Any?>(
            "t" to r.timeMs, "id" to r.flowId, "name" to r.flowName, "trigger" to r.trigger, "ok" to r.ok, "steps" to r.steps,
        ).apply { r.skipped?.let { put("skipped", it) } }
    })

    fun decode(text: String?): List<RunRecord> {
        if (text.isNullOrBlank()) return emptyList()
        val l = runCatching { MiniJson.parse(text) as? List<*> }.getOrNull() ?: return emptyList()
        return l.mapNotNull { e ->
            val m = e as? Map<*, *> ?: return@mapNotNull null
            RunRecord(
                timeMs = (m["t"] as? Number)?.toLong() ?: return@mapNotNull null,
                flowId = m["id"] as? String ?: "",
                flowName = m["name"] as? String ?: "",
                trigger = m["trigger"] as? String ?: "",
                ok = m["ok"] as? Boolean ?: false,
                steps = (m["steps"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                skipped = m["skipped"] as? String,
            )
        }.take(MAX)
    }
}
