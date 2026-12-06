package com.bivaydi.premium.memory

import android.app.usage.StorageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.system.Os
import com.bivaydi.premium.core.vehicle.memory.FileMeta
import com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry
import com.bivaydi.premium.core.vehicle.memory.StorageCategory
import com.bivaydi.premium.core.vehicle.memory.StorageHabits
import com.bivaydi.premium.core.vehicle.memory.StorageItem
import com.bivaydi.premium.core.vehicle.memory.StoragePolicy
import com.bivaydi.premium.core.vehicle.memory.StorageSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

data class StorageCleanResult(
    val freedBytes: Long,
    val deletedFiles: Int,
    val failed: Int,
    val cancelled: Boolean,
    /** Sistem onayı bekleyen (MediaStore toplu silme) öğe sayısı. */
    val awaitingSystem: Int = 0,
    val auto: Boolean = false,
)

data class StorageUiState(
    val scanning: Boolean = false,
    val scanStep: String = "",
    val scanned: Boolean = false,
    val items: List<StorageItem> = emptyList(),
    val selected: Set<String> = emptySet(),
    val cleaning: Boolean = false,
    val cleanProgress: Float = 0f,
    val result: StorageCleanResult? = null,
    val freeBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val allFilesAccess: Boolean = false,
    val readAccess: Boolean = false,
    val usageAccess: Boolean = false,
    /** Ekran bunu başlatıp [StorageCleaner.onSystemDeleteResult] ile sonucu bildirir. */
    val systemDeleteRequest: IntentSender? = null,
    val autoWeekly: Boolean = false,
    val suggestWeekly: Boolean = false,
    val message: String? = null,
)

/**
 * Depolama temizliği. Güvenlik kuralları [StoragePolicy]'de (saf, testli):
 *  - yalnız bu uygulamanın kendi klasörleri ve harici depolamada `Android/` DIŞI yollar silinebilir;
 *  - kişisel klasörler (DCIM, Pictures, Music, Documents…) kendiliğinden seçilmez;
 *  - Nöbetçi/dashcam kayıtları ayrı kategori, varsayılan kapalı, onaylı; olay günlüğü asla silinmez;
 *  - son 2 dakikada yazılmış dosyalara dokunulmaz (indirme/kayıt sürüyor olabilir).
 */
class StorageCleaner private constructor(private val app: Context) {
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    /** Sistem onayına gönderilen yollar (onaydan sonra gerçekten silindi mi diye bakılır). */
    private var pendingSystem: List<StorageItem> = emptyList()
    private var partial: StorageCleanResult? = null

    private val _state = MutableStateFlow(StorageUiState(autoWeekly = prefs.getBoolean(KEY_AUTO_WEEKLY, false)))
    val state: StateFlow<StorageUiState> = _state.asStateFlow()

    private val ext: File? get() = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
    private val externalFiles: File? get() = app.getExternalFilesDir(null)
    private fun canon(f: File?): String? = f?.let { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

    /** Uygulamanın kendi klasörlerinden YALNIZ silinebilir olanlar (ayarlar, modeller, veritabanları burada değil). */
    private fun ownRoots(): List<String> = listOfNotNull(
        canon(app.cacheDir), canon(app.codeCacheDir), canon(app.externalCacheDir),
        canon(File(app.filesDir, "carlink/queue")), canon(File(app.filesDir, "logs")),
        canon(externalFiles?.let { File(it, "logs") }),
        canon(externalFiles?.let { File(it, "dashcam") }), canon(externalFiles?.let { File(it, "sentry") }),
    )

    /** Uygulamanın kendi dosyaları içinde asla silinmeyecekler. */
    private fun protectedRoots(): List<String> = listOfNotNull(
        canon(externalFiles?.let { File(it, "sentry/events.csv") }),
        canon(File(app.filesDir, "road_hazards.json")),
    )

    fun refreshStatus() {
        scope.launch {
            val (free, total) = freeSpace()
            val hist = StorageHabits.decode(prefs.getString(KEY_HISTORY, null))
            _state.update {
                it.copy(
                    freeBytes = free, totalBytes = total, allFilesAccess = FilesAccess.allFiles(), readAccess = FilesAccess.read(app),
                    usageAccess = UsageAccess.granted(app), autoWeekly = prefs.getBoolean(KEY_AUTO_WEEKLY, false),
                    suggestWeekly = StorageHabits.suggestWeekly(hist, System.currentTimeMillis(), prefs.getBoolean(KEY_AUTO_WEEKLY, false), prefs.getLong(KEY_DISMISSED, 0L)),
                )
            }
        }
    }

    fun freeSpace(): Pair<Long, Long> = runCatching {
        val st = StatFs(Environment.getDataDirectory().path)
        st.availableBytes to st.totalBytes
    }.getOrDefault(0L to 0L)

    fun setAutoWeekly(on: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_WEEKLY, on).apply()
        _state.update { it.copy(autoWeekly = on, suggestWeekly = false) }
    }

    fun dismissSuggestion() {
        prefs.edit().putLong(KEY_DISMISSED, System.currentTimeMillis()).apply()
        _state.update { it.copy(suggestWeekly = false) }
    }

    // ------------------------------------------------------------------ tarama

    fun scan() {
        if (_state.value.scanning || _state.value.cleaning) return
        job = scope.launch {
            _state.update { it.copy(scanning = true, scanStep = "Hazırlanıyor", result = null, message = null) }
            try {
                val items = collect(full = true) { step -> _state.update { s -> s.copy(scanStep = step) } }
                _state.update { it.copy(items = items, selected = StorageSelection.defaults(items), scanned = true) }
            } finally {
                _state.update { it.copy(scanning = false, scanStep = "") }
                refreshStatus()
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun toggleCategory(c: StorageCategory, on: Boolean) = _state.update { s ->
        s.copy(selected = StorageSelection.toggleCategory(s.selected, s.items, c, on))
    }

    fun toggleItem(item: StorageItem, on: Boolean) = _state.update { s ->
        s.copy(selected = StorageSelection.toggleItem(s.selected, item, on))
    }

    private suspend fun collect(full: Boolean, step: (String) -> Unit): List<StorageItem> {
        val now = System.currentTimeMillis()
        val out = ArrayList<StorageItem>()
        val extPath = canon(ext)

        step("Uygulama önbellekleri")
        out += appCacheItems(now)

        step("İndirilenler")
        val downloads = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()
        if (downloads != null && downloads.isDirectory && FilesAccess.read(app)) {
            val metas = walk(downloads, maxDepth = 4, maxFiles = 20_000, skipAndroid = false)
            out += StoragePolicy.oldApks(metas, now)
            out += StoragePolicy.partialDownloads(metas, now)
            out += emptyDirs(downloads)
        }

        if (full) {
            step("Kayıtlar")
            val recDirs = listOfNotNull(externalFiles?.let { File(it, "dashcam") }, externalFiles?.let { File(it, "sentry") })
            out += StoragePolicy.oldRecordings(recDirs.flatMap { walk(it, 3, 20_000, skipAndroid = false) }, now)

            val root = ext
            if (root != null && FilesAccess.read(app)) {
                step("Büyük dosyalar")
                val all = walk(root, maxDepth = 8, maxFiles = 60_000, skipAndroid = true)
                out += StoragePolicy.largeFiles(all, now, extPath)
                step("Kopya dosyalar")
                val scanJob = coroutineContext[Job]
                out += StoragePolicy.duplicates(all, extPath) { m ->
                    if (scanJob?.isActive == false) null else StoragePolicy.partialHash(File(m.path))
                }
                coroutineContext.ensureActive()
            }

            step("Diğer uygulamaların önbellekleri")
            out += otherAppCaches()
        }
        // Aynı yol iki kategoride görünmesin (ör. büyük + kopya). Bir kategoride "korunur" (seçilemez) ise
        // korunan kayıt kazanır — kopya grubunun en yenisi başka kategoriden seçilip silinemesin.
        return out.groupBy { it.id }.values.map { same -> same.firstOrNull { !it.selectable } ?: same.first() }
    }

    private suspend fun appCacheItems(now: Long): List<StorageItem> {
        val items = ArrayList<StorageItem>()
        val dirs = listOfNotNull(app.cacheDir, app.codeCacheDir, app.externalCacheDir)
        for (d in dirs) {
            coroutineContext.ensureActive()
            d.listFiles()?.forEach { child ->
                // Az önce indirilmiş güncelleme kurulum penceresinde bekliyor olabilir: 1 saat dokunma.
                if (child.name == "updates" && now - child.lastModified() < 60L * 60 * 1000) return@forEach
                val (size, count) = treeSize(child, now)
                if (size <= 0L) return@forEach
                val label = when (child.name) {
                    "vod_img" -> "Film/dizi afişleri"
                    "WebView" -> "Harita/WebView önbelleği"
                    "updates" -> "İndirilen güncelleme"
                    "image_manager_disk_cache" -> "Görsel önbelleği"
                    else -> child.name
                }
                items += StorageItem(
                    canon(child) ?: child.absolutePath, label, size, child.lastModified(), StorageCategory.APP_CACHE,
                    isDirectory = child.isDirectory, fileCount = count,
                    note = if (d == app.codeCacheDir) "Kod önbelleği (yeniden oluşturulur)" else null,
                )
            }
        }
        // Eski CarLink kuyruğu (7 günden eski, gönderilememiş) ve eski günlükler.
        val week = 7L * 24 * 60 * 60 * 1000
        File(app.filesDir, "carlink/queue").listFiles()?.filter { it.isFile && now - it.lastModified() > week }?.forEach {
            items += StorageItem(canon(it) ?: it.absolutePath, "CarLink kuyruğu: ${it.name}", it.length(), it.lastModified(), StorageCategory.APP_CACHE, note = "7 günden eski, gönderilemedi")
        }
        listOfNotNull(File(app.filesDir, "logs"), externalFiles?.let { File(it, "logs") }).filter { it.isDirectory }.forEach { root ->
            walk(root, maxDepth = 3, maxFiles = 5_000, skipAndroid = false)
                .filter { it.name.endsWith(".log") || it.name.endsWith(".log.old") }
                .filter { now - it.modifiedMs > week }
                .forEach { items += StorageItem(it.path, it.name, it.sizeBytes, it.modifiedMs, StorageCategory.APP_CACHE, note = "Eski günlük") }
        }
        return items
    }

    /** Klasör ağacı: yalnız koruma süresinden eski dosyalar sayılır (silinecek olanlar). */
    private fun treeSize(f: File, now: Long): Pair<Long, Int> {
        if (f.isFile) return if (now - f.lastModified() > StoragePolicy.IN_USE_GUARD_MS) f.length() to 1 else 0L to 0
        var size = 0L
        var n = 0
        f.walkTopDown().maxDepth(12).filter { it.isFile }.forEach {
            if (now - it.lastModified() > StoragePolicy.IN_USE_GUARD_MS) { size += it.length(); n++ }
        }
        return size to n
    }

    /** Sınırlı, iptal edilebilir dosya taraması (gizli klasörler ve isteğe bağlı `Android/` atlanır). */
    private suspend fun walk(root: File, maxDepth: Int, maxFiles: Int, skipAndroid: Boolean): List<FileMeta> {
        val out = ArrayList<FileMeta>()
        val extRoot = canon(ext)
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.addLast(root to 0)
        while (stack.isNotEmpty() && out.size < maxFiles) {
            coroutineContext.ensureActive()
            val (dir, depth) = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (c in children) {
                if (c.name.startsWith(".")) continue
                if (c.isDirectory) {
                    if (depth + 1 > maxDepth) continue
                    if (skipAndroid && extRoot != null && canon(c) == "$extRoot/Android") continue
                    stack.addLast(c to depth + 1)
                } else if (c.isFile) {
                    val path = canon(c) ?: continue
                    val atime = runCatching { Os.stat(path).st_atime * 1000L }.getOrDefault(0L)
                    out += FileMeta(path, c.length(), c.lastModified(), maxOf(atime, 0L))
                }
            }
        }
        return out
    }

    private fun emptyDirs(root: File): List<StorageItem> {
        val out = ArrayList<StorageItem>()
        root.walkBottomUp().maxDepth(6).forEach { d ->
            if (d == root || !d.isDirectory || d.name.startsWith(".")) return@forEach
            val hasFiles = d.walkTopDown().any { it.isFile }
            if (!hasFiles && d.walkTopDown().count() <= 64) {
                // Yalnız en üstteki boş klasörü listele (içindekiler onunla gider).
                val parentEmpty = d.parentFile?.let { p -> p != root && p.walkTopDown().none { it.isFile } } == true
                if (!parentEmpty) out += StorageItem(canon(d) ?: d.absolutePath, d.name + "/", 0L, d.lastModified(), StorageCategory.OLD_DOWNLOADS, isDirectory = true, fileCount = 0, note = "Boş klasör")
            }
        }
        return out
    }

    private fun otherAppCaches(): List<StorageItem> {
        if (!UsageAccess.granted(app)) return emptyList()
        val ssm = app.getSystemService(StorageStatsManager::class.java) ?: return emptyList()
        val pm = app.packageManager
        val user = Process.myUserHandle()
        return launchablePackages(app).filter { it != app.packageName }.mapNotNull { pkg ->
            val st = runCatching { ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, user) }.getOrNull() ?: return@mapNotNull null
            if (st.cacheBytes < 1024 * 1024) return@mapNotNull null
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            StorageItem("", label, st.cacheBytes, 0L, StorageCategory.OTHER_APP_CACHES, selectable = false, autoSelect = false, packageName = pkg)
        }.sortedByDescending { it.sizeBytes }.take(40)
    }

    // ------------------------------------------------------------------ silme

    fun cleanSelected() {
        val s = _state.value
        if (s.cleaning || s.scanning) return
        val targets = StorageSelection.selectedItems(s.selected, s.items).filter { it.category != StorageCategory.OTHER_APP_CACHES }
        if (targets.isEmpty()) return
        job = scope.launch {
            _state.update { it.copy(cleaning = true, cleanProgress = 0f, result = null, message = null) }
            val tally = Tally()
            val systemQueue = ArrayList<StorageItem>()
            val done = HashSet<String>()
            var cancelled = false
            try {
                delete(targets, allowSystemRequest = true, systemQueue = systemQueue, done = done, tally = tally) { p ->
                    _state.update { it.copy(cleanProgress = p) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled = true
            } finally {
                val result = StorageCleanResult(tally.freed, tally.files, tally.failed, cancelled)
                withContext(kotlinx.coroutines.NonCancellable) {
                    if (targets.any { it.category == StorageCategory.APP_CACHE }) runCatching { MemoryTrimRegistry.trimAll(aggressive = true) }
                    val sender = if (systemQueue.isNotEmpty()) systemDeleteSender(systemQueue) else null
                    pendingSystem = if (sender != null) systemQueue.toList() else emptyList()
                    val r = result.copy(awaitingSystem = pendingSystem.size, failed = result.failed + if (sender == null) systemQueue.size else 0)
                    partial = r
                    record(targets.map { it.category }.toSet(), r.freedBytes, auto = false)
                    _state.update {
                        it.copy(
                            cleaning = false, cleanProgress = 1f, result = r, systemDeleteRequest = sender,
                            items = it.items.filterNot { i -> i.id in done }, selected = it.selected - done,
                        )
                    }
                    refreshStatus()
                }
            }
        }
    }

    /** İptal edilse bile o ana kadar silinenler sayılsın diye dışarıda tutulan sayaç. */
    private class Tally { var freed = 0L; var files = 0; var failed = 0 }

    private suspend fun delete(
        targets: List<StorageItem>,
        allowSystemRequest: Boolean,
        systemQueue: MutableList<StorageItem>,
        done: MutableSet<String>,
        tally: Tally,
        progress: (Float) -> Unit,
    ) {
        val roots = ownRoots()
        val prot = protectedRoots()
        val extPath = canon(ext)
        val now = System.currentTimeMillis()
        targets.forEachIndexed { i, item ->
            coroutineContext.ensureActive()
            progress(i.toFloat() / targets.size)
            val f = File(item.path)
            val path = canon(f) ?: item.path
            if (!StoragePolicy.isSafeToDelete(path, roots, extPath, prot)) { tally.failed++; return@forEachIndexed }
            if (item.isDirectory) {
                val bad = deleteTree(f, now, roots, extPath, prot, tally).failed
                tally.failed += bad
                // Boş kaldıysa klasörü de kaldır (önbellek kökleri değil — onları isSafeToDelete zaten reddeder).
                if (f.walkTopDown().none { it.isFile }) f.deleteRecursively()
                if (bad == 0) done += item.id
            } else {
                if (now - f.lastModified() < StoragePolicy.IN_USE_GUARD_MS) { tally.failed++; return@forEachIndexed }
                val len = f.length()
                if (f.delete() || !f.exists()) {
                    tally.freed += len; tally.files++; done += item.id
                } else if (allowSystemRequest && extPath != null && StoragePolicy.isUnder(path, extPath) && !FilesAccess.allFiles()) {
                    systemQueue += item
                } else tally.failed++
            }
        }
        progress(1f)
    }

    private data class TreeResult(val bytes: Long, val files: Int, val failed: Int)

    private suspend fun deleteTree(dir: File, now: Long, roots: List<String>, extPath: String?, prot: List<String>, tally: Tally): TreeResult {
        var b = 0L
        var n = 0
        var bad = 0
        for (f in dir.walkBottomUp()) {
            coroutineContext.ensureActive()
            if (!f.isFile) continue
            if (now - f.lastModified() < StoragePolicy.IN_USE_GUARD_MS) continue
            val p = canon(f) ?: continue
            if (!StoragePolicy.isSafeToDelete(p, roots, extPath, prot)) { bad++; continue }
            val len = f.length()
            if (f.delete()) { b += len; n++; tally.freed += len; tally.files++ } else bad++
        }
        // Boşalan alt klasörler.
        dir.walkBottomUp().filter { it != dir && it.isDirectory }.forEach { d -> if (d.list()?.isEmpty() == true) d.delete() }
        return TreeResult(b, n, bad)
    }

    /** Başkasının dosyası, tüm dosyalara erişim yok → MediaStore ile toplu sistem onayı (API 30+). */
    private fun systemDeleteSender(items: List<StorageItem>): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val uris = items.mapNotNull { mediaUri(it.path) }
        if (uris.isEmpty()) return null
        return runCatching { MediaStore.createDeleteRequest(app.contentResolver, uris).intentSender }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun mediaUri(path: String): Uri? = runCatching {
        val files = MediaStore.Files.getContentUri("external")
        app.contentResolver.query(files, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DATA}=?", arrayOf(path), null)?.use { c ->
            if (c.moveToFirst()) ContentUris.withAppendedId(files, c.getLong(0)) else null
        }
    }.getOrNull()

    /** Ekran sistem onay penceresinin sonucunu bildirir. Gerçekten silinenler sayılır. */
    fun onSystemDeleteResult(approved: Boolean) {
        val pending = pendingSystem
        pendingSystem = emptyList()
        scope.launch {
            val gone = if (approved) pending.filter { !File(it.path).exists() } else emptyList()
            val bytes = gone.sumOf { it.sizeBytes }
            val base = partial ?: StorageCleanResult(0L, 0, 0, false)
            val r = base.copy(
                freedBytes = base.freedBytes + bytes, deletedFiles = base.deletedFiles + gone.size,
                failed = base.failed + (pending.size - gone.size), awaitingSystem = 0,
            )
            partial = r
            val ids = gone.map { it.id }.toSet()
            _state.update {
                it.copy(
                    systemDeleteRequest = null, result = r,
                    items = it.items.filterNot { i -> i.id in ids }, selected = it.selected - ids,
                    message = if (!approved && pending.isNotEmpty()) "Sistem onayı verilmedi; ${pending.size} dosya yerinde kaldı." else null,
                )
            }
            refreshStatus()
        }
    }

    // ------------------------------------------------------------------ diğer uygulama önbellekleri

    /**
     * Yalnız ayrıcalıklı kabukta: `pm trim-caches` sistemden TÜM uygulama önbelleklerini kırpmasını ister
     * (verilere dokunmaz). Dönen: kullanıcıya gösterilecek metin; kabuk yoksa null (ekran sistem penceresine yönlendirir).
     */
    suspend fun trimOtherAppCaches(): String? = withContext(Dispatchers.IO) {
        if (!PrivilegedShell.isPrivileged()) return@withContext null
        val before = freeSpace().first
        PrivilegedShell.run("pm trim-caches 4096G", 60_000)
        val after = freeSpace().first
        refreshStatus()
        "Sistem önbellekleri kırptı: ≈ ${com.bivaydi.premium.core.vehicle.memory.ByteFormat.human((after - before).coerceAtLeast(0L))} boşaldı."
    }

    // ------------------------------------------------------------------ alışkanlık / haftalık

    private fun record(categories: Set<StorageCategory>, freed: Long, auto: Boolean) {
        val h = StorageHabits.decode(prefs.getString(KEY_HISTORY, null)) + StorageHabits.CleanRecord(System.currentTimeMillis(), categories, freed, auto)
        prefs.edit().putString(KEY_HISTORY, StorageHabits.encode(h)).apply()
    }

    /** Otomatik haftalık temizlik: YALNIZ uygulama önbellekleri + eski indirmeler; sistem onayı istemez. */
    suspend fun maybeAutoWeekly(driving: Boolean) {
        val now = System.currentTimeMillis()
        if (!StorageHabits.shouldRunWeekly(prefs.getBoolean(KEY_AUTO_WEEKLY, false), prefs.getLong(KEY_LAST_WEEKLY, 0L), now, driving)) return
        if (_state.value.scanning || _state.value.cleaning) return
        prefs.edit().putLong(KEY_LAST_WEEKLY, now).apply()
        withContext(Dispatchers.IO) {
            val items = collect(full = false) {}.filter { it.category in StorageHabits.AUTO_CATEGORIES }
            val targets = StorageSelection.selectedItems(StorageSelection.defaults(items), items)
            if (targets.isEmpty()) return@withContext
            val t = Tally()
            delete(targets, allowSystemRequest = false, systemQueue = ArrayList(), done = HashSet(), tally = t) {}
            runCatching { MemoryTrimRegistry.trimAll(aggressive = false) }
            record(StorageHabits.AUTO_CATEGORIES, t.freed, auto = true)
            _state.update { it.copy(message = "Haftalık otomatik temizlik: ${com.bivaydi.premium.core.vehicle.memory.ByteFormat.human(t.freed)} boşaldı.") }
        }
    }

    companion object {
        private const val PREFS = "storage_cleaner"
        private const val KEY_AUTO_WEEKLY = "auto_weekly"
        private const val KEY_LAST_WEEKLY = "last_weekly"
        private const val KEY_HISTORY = "history"
        private const val KEY_DISMISSED = "suggest_dismissed"

        @Volatile private var instance: StorageCleaner? = null

        fun get(context: Context): StorageCleaner =
            instance ?: synchronized(this) { instance ?: StorageCleaner(context.applicationContext).also { instance = it } }
    }
}
