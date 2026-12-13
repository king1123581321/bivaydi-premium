package com.bivaydi.premium.core.vehicle.dashcam

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import com.bivaydi.premium.core.vehicle.camera.ClipSink
import com.bivaydi.premium.core.vehicle.camera.ClipTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Depolama göstergesi (Ayarlar). */
data class DashcamStorage(
    val usedBytes: Long = 0L,
    val protectedBytes: Long = 0L,
    val clipCount: Int = 0,
    val protectedCount: Int = 0,
    val quotaBytes: Long = 0L,
    val freeBytes: Long? = null,
    /** Kayıtlar paylaşılan klasöre (MediaStore Movies/bivaydi) mi gidiyor; false → uygulama klasörü yedeği. */
    val shared: Boolean = true,
    val locationText: String = "Movies/bivaydi",
    val warning: String? = null,
)

/**
 * Dashcam klipleri ve anlık görüntüleri.
 *
 * - **Paylaşılan klasör** (targetSdk 31 / scoped storage): MediaStore `Movies/bivaydi` (klipler) ve `Pictures/bivaydi`
 *   (anlık görüntüler). Uygulama kendi eklediği öğeleri izinsiz okur/siler; BYD dosya yöneticisi ve galeri görür.
 *   Yazılırken `IS_PENDING=1`, klip kapanınca 0 (yarım dosya galeride görünmez).
 * - MediaStore eklenemezse (eski/kısıtlı ROM) **yedek**: uygulamanın kendi dış klasörü (`Android/data/.../dashcam`);
 *   Ayarlar bunu dürüstçe gösterir (dosya yöneticisi göremeyebilir).
 * - Korunan klipler ve olay listesi uygulamanın kendi dosyalarında (`files/dashcam/`); döngüsel temizlik
 *   [LoopStoragePlanner] ile, korunan ve yazılan klip asla silinmez.
 */
class DashcamClipStore(context: Context) : ClipSink {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val metaDir = File(app.filesDir, "dashcam").apply { mkdirs() }
    private val protectedFile = File(metaDir, "protected.txt")
    private val eventsFile = File(metaDir, "events.tsv")
    private val fallbackDir = File(app.getExternalFilesDir(null) ?: app.filesDir, "dashcam")
    private val lock = Any()

    @Volatile var quotaBytes: Long = 8L * 1024 * 1024 * 1024
    /** Sıradaki klip de korunsun (olay klibin sonuna yakın geldi). */
    @Volatile private var protectNext: Boolean = false
    /** Kayıt sürerken bu kliplerin MediaStore boyutu güncel değildir; temizlikte "keep". */
    private val open = HashSet<String>()
    private val protectedIds: MutableSet<String> = loadProtected()

    private val _storage = MutableStateFlow(DashcamStorage())
    val storage: StateFlow<DashcamStorage> = _storage.asStateFlow()

    private val _events = MutableStateFlow(loadEvents())
    val events: StateFlow<List<DashEvent>> = _events.asStateFlow()

    @Volatile private var mediaStoreOk = true
    @Volatile var lastError: String? = null
        private set

    // ------------------------------------------------------------------ ClipSink

    override fun open(cameraId: String): ClipTarget? {
        val now = System.currentTimeMillis()
        val name = ClipNaming.clipName(now, cameraId)
        if (mediaStoreOk) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, ClipNaming.RELATIVE_DIR)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                    put(MediaStore.MediaColumns.DATE_TAKEN, now)
                }
                val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: error("MediaStore ekleme null döndü")
                val pfd = resolver.openFileDescriptor(uri, "rw") ?: run { resolver.delete(uri, null, null); error("tanıtıcı açılamadı") }
                synchronized(lock) { open += uri.toString() }
                return ClipTarget(uri.toString(), name, cameraId, now, fd = pfd.fileDescriptor, onClose = { closeQuietly(pfd) })
            }.onFailure {
                Log.w(TAG, "MediaStore'a yazılamadı, uygulama klasörüne geçiliyor", it)
                lastError = "Paylaşılan klasöre yazılamadı (${it.javaClass.simpleName}); kayıtlar uygulama klasöründe"
                mediaStoreOk = false
            }
        }
        fallbackDir.mkdirs()
        val f = File(fallbackDir, name)
        synchronized(lock) { open += f.absolutePath }
        return ClipTarget(f.absolutePath, name, cameraId, now, file = f)
    }

    override fun closed(target: ClipTarget, started: Boolean) {
        target.close()
        synchronized(lock) { open -= target.id }
        if (target.file != null) {
            if (!started || target.file.length() == 0L) target.file.delete()
            return
        }
        val uri = Uri.parse(target.id)
        runCatching {
            if (!started) {
                resolver.delete(uri, null, null)
            } else {
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
        }.onFailure { Log.w(TAG, "Klip kapatılamadı: ${target.name}", it) }
    }

    override fun segmentStarted(current: ClipTarget) {
        if (protectNext) {
            protectNext = false
            protectIds(setOf(current.id))
        }
        prune()
    }

    override fun protect(target: ClipTarget) = protectIds(setOf(target.id))

    // ------------------------------------------------------------------ koruma / olaylar

    fun protectIds(ids: Set<String>) {
        if (ids.isEmpty()) return
        synchronized(lock) {
            if (protectedIds.addAll(ids)) saveProtected()
        }
        refreshStats()
    }

    fun unprotect(id: String) {
        synchronized(lock) { if (protectedIds.remove(id)) saveProtected() }
        refreshStats()
    }

    fun isProtected(id: String): Boolean = synchronized(lock) { id in protectedIds }

    /** Olay anına göre klipleri korur (öncesi + gerekirse sonrası); korunan kimlikleri döndürür. */
    fun protectAround(eventMs: Long, current: ClipTarget?, nominalMs: Long): List<String> {
        // Yazılan klip IS_PENDING olduğundan MediaStore sorgusunda görünmez: listeye elle eklenir.
        val listed = listClips()
        val clips = if (current != null && listed.none { it.id == current.id }) {
            listed + ClipMeta(current.id, current.name, 0L, current.startedMs, false)
        } else listed
        val sel = ClipProtection.select(clips, eventMs, current?.id, nominalMs)
        protectIds(sel.clipIds)
        if (sel.alsoNext) protectNext = true
        return sel.clipIds.toList()
    }

    fun addEvent(e: DashEvent) {
        synchronized(lock) {
            val list = (listOf(e) + _events.value).take(MAX_EVENTS)
            _events.value = list
            runCatching { eventsFile.writeText(DashEventCodec.encode(list)) }
        }
    }

    fun updateEvent(id: String, transform: (DashEvent) -> DashEvent) {
        synchronized(lock) {
            val list = _events.value.map { if (it.id == id) transform(it) else it }
            _events.value = list
            runCatching { eventsFile.writeText(DashEventCodec.encode(list)) }
        }
    }

    /** Olayı listeden siler; [deleteMedia] ise korumayı kaldırır ve anlık görüntüyü siler (klip döngüye döner). */
    fun deleteEvent(id: String, deleteMedia: Boolean) {
        val e = _events.value.firstOrNull { it.id == id } ?: return
        synchronized(lock) {
            val list = _events.value.filterNot { it.id == id }
            _events.value = list
            runCatching { eventsFile.writeText(DashEventCodec.encode(list)) }
        }
        if (deleteMedia) {
            val stillUsed = _events.value.flatMap { it.clipIds }.toSet()
            e.clipIds.filter { it !in stillUsed }.forEach { unprotect(it) }
            e.snapshot?.let { deleteItem(it) }
        }
    }

    /** Anlık görüntüyü `Pictures/bivaydi`'ye (yedek: uygulama klasörü) yazar; kimliği döndürür. */
    fun saveSnapshot(jpeg: ByteArray, timeMs: Long, cameraId: String): String? {
        val name = ClipNaming.snapshotName(timeMs, cameraId)
        if (mediaStoreOk) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, ClipNaming.SNAPSHOT_DIR)
                    put(MediaStore.MediaColumns.DATE_TAKEN, timeMs)
                }
                val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("null")
                resolver.openOutputStream(uri)?.use { it.write(jpeg) } ?: error("akış yok")
                return uri.toString()
            }.onFailure { Log.w(TAG, "Anlık görüntü MediaStore'a yazılamadı", it) }
        }
        return runCatching {
            val f = File(File(fallbackDir, "kareler").apply { mkdirs() }, name)
            f.writeBytes(jpeg)
            f.absolutePath
        }.getOrNull()
    }

    fun readBytes(id: String, max: Int = 4 * 1024 * 1024): ByteArray? = runCatching {
        if (id.startsWith("/")) File(id).takeIf { it.length() <= max }?.readBytes()
        else resolver.openInputStream(Uri.parse(id))?.use { s -> s.readBytes().takeIf { it.size <= max } }
    }.getOrNull()

    /** Oynatıcı için URI (MediaStore ya da dosya). */
    fun uriOf(id: String): Uri = if (id.startsWith("/")) Uri.fromFile(File(id)) else Uri.parse(id)

    // ------------------------------------------------------------------ liste / temizlik

    fun listClips(): List<ClipMeta> {
        val out = ArrayList<ClipMeta>()
        val prot = synchronized(lock) { protectedIds.toSet() }
        runCatching {
            val col = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED)
            resolver.query(
                col, proj,
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                arrayOf("${ClipNaming.RELATIVE_DIR}%", "bivaydi_%"), null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val uri = ContentUris.withAppendedId(col, c.getLong(0)).toString()
                    val name = c.getString(1) ?: continue
                    val start = ClipNaming.parse(name)?.first ?: (c.getLong(3) * 1000L)
                    out += ClipMeta(uri, name, c.getLong(2), start, uri in prot)
                }
            }
        }.onFailure { Log.w(TAG, "MediaStore sorgusu başarısız", it) }
        fallbackDir.listFiles { f -> f.isFile && f.extension == "mp4" }?.forEach { f ->
            val start = ClipNaming.parse(f.name)?.first ?: f.lastModified()
            out += ClipMeta(f.absolutePath, f.name, f.length(), start, f.absolutePath in prot)
        }
        return out.sortedBy { it.startedMs }
    }

    fun prune() {
        val clips = listClips()
        val keep = synchronized(lock) { open.toSet() }
        val plan = LoopStoragePlanner.plan(clips, quotaBytes, keep, freeBytes())
        plan.delete.forEach { deleteItem(it) }
        publishStats(clips.filterNot { it.id in plan.delete }, plan)
    }

    fun refreshStats() {
        val clips = listClips()
        publishStats(clips, LoopStoragePlanner.plan(clips, Long.MAX_VALUE))
    }

    private fun publishStats(clips: List<ClipMeta>, plan: PrunePlan) {
        val used = clips.sumOf { it.sizeBytes }
        val protectedClips = clips.filter { it.protected }
        val warning = when {
            lastError != null -> lastError
            protectedClips.sumOf { it.sizeBytes } >= quotaBytes -> "Korunan klipler kotayı dolduruyor; yeni kayıt için bazılarını silin"
            plan.protectedHeavy -> "Korunan klipler kotanın yarısından fazlası"
            else -> null
        }
        _storage.value = DashcamStorage(
            usedBytes = used,
            protectedBytes = protectedClips.sumOf { it.sizeBytes },
            clipCount = clips.size,
            protectedCount = protectedClips.size,
            quotaBytes = quotaBytes,
            freeBytes = freeBytes(),
            shared = mediaStoreOk,
            locationText = if (mediaStoreOk) "Dahili depolama › ${ClipNaming.RELATIVE_DIR}" else fallbackDir.absolutePath,
            warning = warning,
        )
    }

    private fun deleteItem(id: String) {
        runCatching {
            if (id.startsWith("/")) File(id).delete() else resolver.delete(Uri.parse(id), null, null)
        }.onFailure { Log.w(TAG, "Silinemedi: $id", it) }
        synchronized(lock) { if (protectedIds.remove(id)) saveProtected() }
    }

    private fun freeBytes(): Long? = runCatching {
        StatFs(Environment.getExternalStorageDirectory().absolutePath).availableBytes
    }.getOrNull()

    private fun loadProtected(): MutableSet<String> =
        runCatching { protectedFile.readLines().filter { it.isNotBlank() }.toMutableSet() }.getOrDefault(mutableSetOf())

    private fun saveProtected() { runCatching { protectedFile.writeText(protectedIds.joinToString("\n")) } }

    private fun loadEvents(): List<DashEvent> =
        runCatching { DashEventCodec.decode(eventsFile.readText()) }.getOrDefault(emptyList())

    private fun closeQuietly(p: ParcelFileDescriptor) { runCatching { p.close() } }

    companion object {
        private const val TAG = "DashcamClipStore"
        const val MAX_EVENTS = 200
    }
}
