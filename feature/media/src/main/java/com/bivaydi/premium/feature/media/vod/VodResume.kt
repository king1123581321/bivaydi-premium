package com.bivaydi.premium.feature.media.vod

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Bir film ya da bölümün izleme durumu. [key] = film için öğe kimliği, bölüm için bölüm kimliği. */
data class ResumeEntry(
    val key: String,
    val itemId: String,
    val episodeId: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val watched: Boolean = false,
) {
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * İzleme defteri (değişmez; saf mantık, birim testli). Kurallar: %95'i geçen içerik "izlendi" sayılır ve konumu sıfırlanır;
 * 10 sn'den kısa konum "başlanmamış" sayılır; "Kaldığın Yerden Devam Et" her öğe için en son güncellenen yarım kalmış kaydı
 * gösterir (dizide son izlenen bölüm), en yeni önce.
 */
data class ResumeBook(val entries: Map<String, ResumeEntry> = emptyMap()) {

    fun update(key: String, itemId: String, episodeId: String?, positionMs: Long, durationMs: Long, nowMs: Long): ResumeBook {
        if (positionMs < 0) return this
        val watched = durationMs > 0 && positionMs >= durationMs * WATCHED_FRACTION
        val prev = entries[key]
        val e = ResumeEntry(
            key = key, itemId = itemId, episodeId = episodeId,
            positionMs = if (watched) 0L else positionMs,
            durationMs = if (durationMs > 0) durationMs else prev?.durationMs ?: 0L,
            updatedAt = nowMs,
            // Bir kez izlendi işareti, yeniden izlenirken baştan başlanınca kalkmaz (yalnız elle).
            watched = watched || (prev?.watched == true && positionMs < MIN_RESUME_MS),
        )
        return copy(entries = prune(entries + (key to e)))
    }

    fun setWatched(key: String, itemId: String, episodeId: String?, watched: Boolean, nowMs: Long): ResumeBook {
        val prev = entries[key]
        val e = ResumeEntry(key, itemId, episodeId, 0L, prev?.durationMs ?: 0L, nowMs, watched)
        return copy(entries = prune(entries + (key to e)))
    }

    /** Devam konumu (ms): izlendi / çok kısa ise 0 (baştan). */
    fun positionFor(key: String): Long {
        val e = entries[key] ?: return 0L
        if (e.watched || e.positionMs < MIN_RESUME_MS) return 0L
        return e.positionMs
    }

    fun isWatched(key: String): Boolean = entries[key]?.watched == true

    /** Yarım kalmış ilerleme (0–1) ya da null (başlanmamış / izlendi). */
    fun progressOf(key: String): Float? {
        val e = entries[key] ?: return null
        if (e.watched || e.positionMs < MIN_RESUME_MS || e.durationMs <= 0) return null
        return e.progress
    }

    fun inProgress(e: ResumeEntry) = !e.watched && e.positionMs >= MIN_RESUME_MS

    /** Öğe başına en son yarım kalmış kayıt, en yeni önce. */
    fun continueWatching(limit: Int = 20): List<ResumeEntry> =
        entries.values.filter(::inProgress)
            .groupBy { it.itemId }.values.map { g -> g.maxBy { it.updatedAt } }
            .sortedByDescending { it.updatedAt }
            .take(limit)

    /** Bu öğenin (dizi) en son dokunulan bölüm kaydı. */
    fun latestFor(itemId: String): ResumeEntry? = entries.values.filter { it.itemId == itemId }.maxByOrNull { it.updatedAt }

    private fun prune(m: Map<String, ResumeEntry>): Map<String, ResumeEntry> =
        if (m.size <= MAX_ENTRIES) m else m.values.sortedByDescending { it.updatedAt }.take(MAX_ENTRIES).associateBy { it.key }

    fun encode(): String {
        val arr = JSONArray()
        entries.values.forEach { e ->
            val o = JSONObject().put("k", e.key).put("i", e.itemId).put("p", e.positionMs).put("d", e.durationMs)
                .put("u", e.updatedAt).put("w", e.watched)
            e.episodeId?.let { o.put("e", it) }
            arr.put(o)
        }
        return JSONObject().put("v", 1).put("entries", arr).toString()
    }

    companion object {
        const val WATCHED_FRACTION = 0.95
        const val MIN_RESUME_MS = 10_000L
        const val MAX_ENTRIES = 2_000

        fun decode(json: String?): ResumeBook {
            if (json.isNullOrBlank()) return ResumeBook()
            return runCatching {
                val arr = JSONObject(json).optJSONArray("entries") ?: return ResumeBook()
                val m = LinkedHashMap<String, ResumeEntry>()
                for (o in arr.objects()) {
                    val k = o.str("k") ?: continue
                    m[k] = ResumeEntry(
                        key = k, itemId = o.str("i") ?: k, episodeId = o.str("e"),
                        positionMs = o.optLong("p", 0L), durationMs = o.optLong("d", 0L),
                        updatedAt = o.optLong("u", 0L), watched = o.optBoolean("w", false),
                    )
                }
                ResumeBook(m)
            }.getOrDefault(ResumeBook())
        }
    }
}

/** İzleme defterinin dosyası (files/vod/resume.json). Bellekte anında güncellenir, diske arka planda atomik yazılır. */
class VodResumeStore(context: Context, private val scope: CoroutineScope) {
    private val file = File(File(context.applicationContext.filesDir, "vod"), "resume.json")
    private val writeLock = Mutex()
    private val _book = MutableStateFlow(ResumeBook.decode(runCatching { if (file.isFile) file.readText() else null }.getOrNull()))
    val book: StateFlow<ResumeBook> = _book.asStateFlow()

    fun update(key: String, itemId: String, episodeId: String?, positionMs: Long, durationMs: Long) {
        _book.value = _book.value.update(key, itemId, episodeId, positionMs, durationMs, System.currentTimeMillis())
        persist()
    }

    fun setWatched(key: String, itemId: String, episodeId: String?, watched: Boolean) {
        _book.value = _book.value.setWatched(key, itemId, episodeId, watched, System.currentTimeMillis())
        persist()
    }

    private fun persist() {
        scope.launch(Dispatchers.IO) {
            writeLock.withLock {
                runCatching {
                    file.parentFile?.mkdirs()
                    val tmp = File(file.parentFile, "resume.json.tmp")
                    // Her zaman en güncel defter yazılır (sırasız biten yazmalar eskiyi geri getirmesin).
                    tmp.writeText(_book.value.encode())
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                }
            }
        }
    }
}
