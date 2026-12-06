package com.bivaydi.premium.carlink

import org.json.JSONObject
import java.io.File

/**
 * Çevrimdışı yükleme kuyruğu (uygulamanın kendi dizininde: `files/carlink/queue`). Her öğe iki dosyadır:
 * `<seq>.bin` (içerik) + `<seq>.json` (depo yolu, commit mesajı). Politika [QueuePolicy]: en çok 20 MB, aynı yol
 * birleşir, yer yoksa en eskiler atılır. Bağlantı kapatılınca kuyruk tamamen silinir (kapalıyken hiçbir şey gitmez).
 */
class CarLinkUploadQueue(private val dir: File, private val maxBytes: Long = QueuePolicy.MAX_BYTES) {

    data class Entry(val item: QueuedItem, val message: String, val bin: File, val meta: File)

    private val lock = Any()
    private var nextSeq = 0L

    init {
        dir.mkdirs()
        nextSeq = (list().maxOfOrNull { it.item.seq } ?: 0L) + 1
    }

    /** Kuyruğa ekler; kabul edilmezse (tek başına sınırdan büyük) false. Atılan eski öğe sayısını [onDropped]'a bildirir. */
    fun enqueue(path: String, bytes: ByteArray, message: String, onDropped: (Int) -> Unit = {}): Boolean = synchronized(lock) {
        val entries = list()
        val plan = QueuePolicy.plan(entries.map { it.item }, path, bytes.size.toLong(), maxBytes)
        if (!plan.accept) return false
        val dropSet = plan.drop.toSet()
        entries.filter { it.item.key in dropSet }.forEach { delete(it) }
        val coalesced = entries.count { it.item.key in dropSet && it.item.path == path }
        if (plan.drop.size - coalesced > 0) onDropped(plan.drop.size - coalesced)
        val seq = nextSeq++
        val key = "%016d".format(seq)
        val bin = File(dir, "$key.bin")
        val meta = File(dir, "$key.json")
        val tmp = File(dir, "$key.bin.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(bin)) { tmp.delete(); return false }
        meta.writeText(JSONObject().put("path", path).put("message", message).toString())
        true
    }

    /** En eski öğe (yoksa null). */
    fun oldest(): Entry? = synchronized(lock) { list().firstOrNull() }

    fun remove(e: Entry) = synchronized(lock) { delete(e) }

    fun clear() = synchronized(lock) { dir.listFiles()?.forEach { it.delete() } ; Unit }

    fun stats(): Pair<Int, Long> = synchronized(lock) { list().let { l -> l.size to l.sumOf { it.item.sizeBytes } } }

    private fun delete(e: Entry) { e.bin.delete(); e.meta.delete() }

    private fun list(): List<Entry> {
        val files = dir.listFiles() ?: return emptyList()
        // Yarım kalmış yazımlar (meta'sı ya da içeriği olmayan) temizlenir.
        files.filter { it.name.endsWith(".tmp") }.forEach { it.delete() }
        files.filter { it.name.endsWith(".bin") && !File(dir, it.name.removeSuffix(".bin") + ".json").isFile }.forEach { it.delete() }
        return files.filter { it.name.endsWith(".json") }.mapNotNull { meta ->
            val key = meta.name.removeSuffix(".json")
            val bin = File(dir, "$key.bin")
            val seq = key.toLongOrNull()
            val j = runCatching { JSONObject(meta.readText()) }.getOrNull()
            if (seq == null || j == null || !bin.isFile) { meta.delete(); bin.delete(); return@mapNotNull null }
            Entry(QueuedItem(key, j.optString("path"), bin.length(), seq), j.optString("message"), bin, meta)
        }.sortedBy { it.item.seq }
    }
}
