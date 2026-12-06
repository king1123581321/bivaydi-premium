package com.bivaydi.premium.core.vehicle.memory

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Depolama temizliği kategorileri. [defaultSelected] = tarama sonrası işaretli gelir. */
enum class StorageCategory(val title: String, val defaultSelected: Boolean, val needsConfirm: Boolean) {
    APP_CACHE("Bu uygulamanın önbellekleri", true, false),
    OLD_DOWNLOADS("Eski APK'lar ve yarım indirmeler", true, false),
    LARGE_FILES("Büyük dosyalar (>100 MB, 30 gündür açılmamış)", false, false),
    DUPLICATES("Kopya dosyalar", false, false),
    RECORDINGS("Kayıtlar (30 günden eski)", false, true),
    OTHER_APP_CACHES("Diğer uygulamaların önbellekleri", false, false),
}

/**
 * Taranmış bir öğe (dosya ya da — önbellek kategorisinde — bir klasör ağacı).
 * [selectable] = false → yalnız bilgi (ör. diğer uygulamanın önbelleği, kopya grubunun korunan en yenisi).
 * [autoSelect] = false → kategori seçilse bile kendiliğinden işaretlenmez (kullanıcı dosyaları).
 */
data class StorageItem(
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val category: StorageCategory,
    val isDirectory: Boolean = false,
    val fileCount: Int = 1,
    val selectable: Boolean = true,
    val autoSelect: Boolean = true,
    /** Kopya grubu kimliği (yalnız DUPLICATES). */
    val group: String? = null,
    val note: String? = null,
    /** OTHER_APP_CACHES için paket adı. */
    val packageName: String? = null,
) {
    val id: String get() = packageName?.let { "pkg:$it" } ?: path
}

/** Seçim modeli (saf): kategori anahtarı + tek tek öğe seçimi. */
object StorageSelection {
    fun defaults(items: List<StorageItem>): Set<String> =
        items.filter { it.category.defaultSelected && it.selectable && it.autoSelect }.mapTo(LinkedHashSet()) { it.id }

    /** Kategori açılınca seçilebilir + otomatik seçilebilir öğeler eklenir; kapanınca o kategorinin tümü çıkar. */
    fun toggleCategory(selected: Set<String>, items: List<StorageItem>, category: StorageCategory, on: Boolean): Set<String> {
        val inCat = items.filter { it.category == category }
        return if (on) selected + inCat.filter { it.selectable && it.autoSelect }.map { it.id }
        else selected - inCat.map { it.id }.toSet()
    }

    fun toggleItem(selected: Set<String>, item: StorageItem, on: Boolean): Set<String> = when {
        !item.selectable -> selected - item.id
        on -> selected + item.id
        else -> selected - item.id
    }

    /** Kategori anahtarının görünümü: hiçbiri / bazıları / hepsi (seçilebilirler arasında). */
    fun categoryState(selected: Set<String>, items: List<StorageItem>, category: StorageCategory): Boolean? {
        val sel = items.filter { it.category == category && it.selectable }
        if (sel.isEmpty()) return false
        val n = sel.count { it.id in selected }
        return when (n) { 0 -> false; sel.size -> true; else -> null }
    }

    fun selectedBytes(selected: Set<String>, items: List<StorageItem>): Long =
        items.filter { it.id in selected && it.selectable }.sumOf { it.sizeBytes }

    fun selectedItems(selected: Set<String>, items: List<StorageItem>): List<StorageItem> =
        items.filter { it.id in selected && it.selectable }
}

/** Taramada kullanılan dosya bilgisi (saf testler için File'dan bağımsız). */
data class FileMeta(val path: String, val sizeBytes: Long, val modifiedMs: Long, val accessedMs: Long = modifiedMs) {
    val name: String get() = path.substringAfterLast('/')
}

object StoragePolicy {
    const val LARGE_BYTES = 100L * 1024 * 1024
    const val STALE_MS = 30L * 24 * 60 * 60 * 1000
    const val PARTIAL_MIN_AGE_MS = 24L * 60 * 60 * 1000
    const val LONE_APK_MIN_AGE_MS = 30L * 24 * 60 * 60 * 1000
    /** Kopya araması bu boyutun altındaki dosyalara bakmaz (binlerce küçük dosya yavaşlatmasın). */
    const val DUP_MIN_BYTES = 1L * 1024 * 1024
    const val HASH_CHUNK = 64 * 1024
    /** Bu kadar yeni dosyaya dokunulmaz (o an yazılıyor / indiriliyor olabilir). */
    const val IN_USE_GUARD_MS = 2L * 60 * 1000

    private val USER_MEDIA_DIRS = listOf("DCIM", "Pictures", "Music", "Documents", "Movies", "Recordings", "Audiobooks", "Podcasts")
    private val STANDARD_DIRS = USER_MEDIA_DIRS.toSet() + setOf("Download", "Alarms", "Notifications", "Ringtones", "Android")
    private val SYSTEM_ROOTS = listOf("/system", "/proc", "/dev", "/vendor", "/apex", "/sys", "/product", "/odm", "/data", "/mnt", "/storage/emulated/0/Android")
    private val PARTIAL_EXT = listOf(".part", ".crdownload", ".tmp", ".partial", ".download", ".opdownload")
    val RECORDING_EXT = listOf(".mp4", ".mkv", ".3gp", ".jpg", ".jpeg", ".png", ".ts")

    fun normalize(path: String): String {
        val parts = ArrayList<String>()
        for (seg in path.replace('\\', '/').split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts += seg
            }
        }
        return "/" + parts.joinToString("/")
    }

    fun isUnder(path: String, root: String): Boolean {
        val p = normalize(path)
        val r = normalize(root)
        return p == r || p.startsWith(if (r.endsWith("/")) r else "$r/")
    }

    /**
     * Silmeye uygun mu? Kural:
     *  1) Uygulamanın kendi kökleri ([ownRoots]: cacheDir, codeCacheDir, harici önbellek, CarLink kuyruğu, kayıtlar…) altındaysa evet.
     *  2) Harici depolama kökü altında ama `Android/` (başka uygulamaların data/obb/media) dışında ise evet.
     *  3) Başka her şey (sistem yolları, /data, kökün kendisi) hayır.
     * [protectedRoots] (ör. Nöbetçi olay günlüğü) her durumda hayır.
     */
    fun isSafeToDelete(path: String, ownRoots: List<String>, externalRoot: String?, protectedRoots: List<String> = emptyList()): Boolean {
        if (path.isBlank() || path.contains('\u0000')) return false
        val p = normalize(path)
        if (protectedRoots.any { isUnder(p, it) }) return false
        if (ownRoots.any { normalize(it) == p }) return false // kökün kendisi silinmez, içi silinir
        if (ownRoots.any { isUnder(p, it) }) return true
        if (externalRoot != null) {
            val ext = normalize(externalRoot)
            if (p == ext) return false
            if (isUnder(p, "$ext/Android")) return false
            // Standart üst klasörlerin kendisi (Download, DCIM…) asla silinmez; içleri kurala tabidir.
            if (p.substringBeforeLast('/') == ext && p.substringAfterLast('/') in STANDARD_DIRS) return false
            if (isUnder(p, ext)) return true
        }
        return false
    }

    /** Fotoğraf/müzik/belge gibi kullanıcı klasörleri: hiçbir kategoride kendiliğinden seçilmez. */
    fun isUserMedia(path: String, externalRoot: String?): Boolean {
        if (externalRoot == null) return false
        return USER_MEDIA_DIRS.any { isUnder(path, "$externalRoot/$it") }
    }

    fun isSystemPath(path: String): Boolean = SYSTEM_ROOTS.any { isUnder(path, it) }

    fun isPartialDownload(name: String): Boolean {
        val n = name.lowercase()
        return PARTIAL_EXT.any { n.endsWith(it) } || (n.startsWith(".pending-") && n.length > 9)
    }

    fun isApk(name: String): Boolean = name.lowercase().let { it.endsWith(".apk") || it.endsWith(".apks") || it.endsWith(".xapk") }

    private val STOP_TOKENS = setOf("release", "debug", "signed", "unsigned", "latest", "final", "arm64", "armeabi", "universal", "x86", "copy", "kopya")

    /**
     * APK "ailesi": sürüm/kopya ekleri atılmış ad.
     *   "bivaydi-premium-release (2).apk" → "bivaydi-premium", "Spotify_8.9.10.apk" → "spotify"
     */
    fun apkFamily(name: String): String {
        val base = name.lowercase().substringBeforeLast('.')
        val tokens = base.split(Regex("""[\s\-_.()\[\]+]+""")).filter { it.isNotBlank() }
        val kept = tokens.takeWhile { t -> t !in STOP_TOKENS && t.none(Char::isDigit) }
        return kept.joinToString("-").ifBlank { tokens.firstOrNull() ?: base }
    }

    /**
     * İndirilenler'deki APK'lar: her ailede en yenisi korunur (seçilemez, "En yenisi korunur"),
     * diğerleri seçili gelir. Ailede tek APK varsa yalnız 30 günden eskiyse önerilir.
     */
    fun oldApks(files: List<FileMeta>, nowMs: Long): List<StorageItem> =
        files.filter { isApk(it.name) }.groupBy { apkFamily(it.name) }.flatMap { (_, fam) ->
            val sorted = fam.sortedWith(compareByDescending<FileMeta> { it.modifiedMs }.thenBy { it.path })
            val newest = sorted.first()
            val keeper = StorageItem(
                newest.path, newest.name, newest.sizeBytes, newest.modifiedMs, StorageCategory.OLD_DOWNLOADS,
                selectable = sorted.size == 1 && nowMs - newest.modifiedMs > LONE_APK_MIN_AGE_MS,
                autoSelect = sorted.size == 1 && nowMs - newest.modifiedMs > LONE_APK_MIN_AGE_MS,
                note = if (sorted.size > 1) "En yenisi korunur" else if (nowMs - newest.modifiedMs > LONE_APK_MIN_AGE_MS) "30 günden eski kurulum dosyası" else "Yeni indirildi, korunur",
            )
            listOf(keeper) + sorted.drop(1).map {
                StorageItem(it.path, it.name, it.sizeBytes, it.modifiedMs, StorageCategory.OLD_DOWNLOADS, note = "Daha yeni sürümü var")
            }
        }

    /** Yarım kalmış indirmeler: yalnız 24 saatten eskiler (sürmekte olan indirmeye dokunma). */
    fun partialDownloads(files: List<FileMeta>, nowMs: Long): List<StorageItem> =
        files.filter { isPartialDownload(it.name) && nowMs - it.modifiedMs > PARTIAL_MIN_AGE_MS }.map {
            StorageItem(it.path, it.name, it.sizeBytes, it.modifiedMs, StorageCategory.OLD_DOWNLOADS, note = "Yarım kalmış indirme")
        }

    /** >100 MB ve 30 gündür ne açılmış ne değişmiş; yalnız listelenir (otomatik seçilmez). */
    fun largeFiles(files: List<FileMeta>, nowMs: Long, externalRoot: String?): List<StorageItem> =
        files.filter { it.sizeBytes > LARGE_BYTES && nowMs - maxOf(it.modifiedMs, it.accessedMs) > STALE_MS }
            .sortedByDescending { it.sizeBytes }
            .map {
                StorageItem(
                    it.path, it.name, it.sizeBytes, it.modifiedMs, StorageCategory.LARGE_FILES,
                    autoSelect = !isUserMedia(it.path, externalRoot),
                    note = if (isUserMedia(it.path, externalRoot)) "Kişisel klasör — elle seçin" else null,
                )
            }

    /**
     * Kopyalar: önce aynı boyut, sonra [hash] (ilk+son 64 KB) aynı olanlar. Her grupta EN YENİSİ korunur
     * (seçilemez); diğerleri seçilebilir, kişisel klasördekiler otomatik seçilmez.
     */
    fun duplicates(files: List<FileMeta>, externalRoot: String?, hash: (FileMeta) -> String?): List<StorageItem> {
        val out = ArrayList<StorageItem>()
        files.filter { it.sizeBytes >= DUP_MIN_BYTES }.groupBy { it.sizeBytes }.values.filter { it.size > 1 }.forEach { sameSize ->
            sameSize.mapNotNull { f -> hash(f)?.let { it to f } }.groupBy({ it.first }, { it.second }).forEach { (h, group) ->
                if (group.size < 2) return@forEach
                val sorted = group.sortedWith(compareByDescending<FileMeta> { it.modifiedMs }.thenBy { it.path })
                val gid = h.take(16)
                val keep = sorted.first()
                out += StorageItem(keep.path, keep.name, keep.sizeBytes, keep.modifiedMs, StorageCategory.DUPLICATES,
                    selectable = false, autoSelect = false, group = gid, note = "En yenisi korunur")
                sorted.drop(1).forEach {
                    val personal = isUserMedia(it.path, externalRoot)
                    out += StorageItem(it.path, it.name, it.sizeBytes, it.modifiedMs, StorageCategory.DUPLICATES,
                        autoSelect = !personal, group = gid, note = "Kopyası: ${keep.name}")
                }
            }
        }
        return out
    }

    /**
     * Kayıtlar (Nöbetçi/dashcam görüntüleri): yalnız 30 günden eski medya; olay günlüğü (csv) asla.
     * Kategori varsayılan KAPALI ve açılırken onay ister ([StorageCategory.needsConfirm]).
     */
    fun oldRecordings(files: List<FileMeta>, nowMs: Long): List<StorageItem> =
        files.filter { f -> RECORDING_EXT.any { f.name.lowercase().endsWith(it) } && nowMs - f.modifiedMs > STALE_MS }
            .sortedBy { it.modifiedMs }
            .map { StorageItem(it.path, it.name, it.sizeBytes, it.modifiedMs, StorageCategory.RECORDINGS, note = "Nöbetçi / yol kaydı") }

    /** Boyut + ilk/son 64 KB SHA-256 (tüm dosyayı okumadan hızlı kopya tespiti). */
    fun partialHash(file: File): String? = runCatching {
        val len = file.length()
        val md = MessageDigest.getInstance("SHA-256")
        md.update(len.toString().toByteArray())
        RandomAccessFile(file, "r").use { raf ->
            val buf = ByteArray(HASH_CHUNK)
            val head = raf.read(buf, 0, minOf(HASH_CHUNK.toLong(), len).toInt())
            if (head > 0) md.update(buf, 0, head)
            if (len > HASH_CHUNK) {
                val tailStart = maxOf(HASH_CHUNK.toLong(), len - HASH_CHUNK)
                raf.seek(tailStart)
                val tail = raf.read(buf, 0, (len - tailStart).toInt())
                if (tail > 0) md.update(buf, 0, tail)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}

/**
 * Depolama alışkanlıkları (yerel): kullanıcı önbellek / eski indirme temizliğini sık yapıyorsa
 * "her hafta otomatik temizlensin mi?" önerilir. Otomatik haftalık temizlik yalnız bu iki kategori içindir.
 */
object StorageHabits {
    const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
    val AUTO_CATEGORIES = setOf(StorageCategory.APP_CACHE, StorageCategory.OLD_DOWNLOADS)

    data class CleanRecord(val atMs: Long, val categories: Set<StorageCategory>, val freedBytes: Long, val auto: Boolean)

    fun suggestWeekly(history: List<CleanRecord>, nowMs: Long, autoEnabled: Boolean, dismissedAtMs: Long = 0L): Boolean {
        if (autoEnabled) return false
        if (dismissedAtMs > 0 && nowMs - dismissedAtMs < 4 * WEEK_MS) return false
        val recent = history.filter { !it.auto && nowMs - it.atMs in 0..(30L * 24 * 60 * 60 * 1000) && it.categories.any { c -> c in AUTO_CATEGORIES } }
        return recent.size >= 2 && recent.sumOf { it.freedBytes } >= 50L * 1024 * 1024
    }

    fun shouldRunWeekly(enabled: Boolean, lastRunMs: Long, nowMs: Long, driving: Boolean): Boolean =
        enabled && !driving && (lastRunMs <= 0 || nowMs - lastRunMs >= WEEK_MS)

    fun encode(h: List<CleanRecord>): String = h.takeLast(30).joinToString("\n") { r ->
        "${r.atMs};${r.categories.joinToString(",") { it.name }};${r.freedBytes};${if (r.auto) 1 else 0}"
    }

    fun decode(s: String?): List<CleanRecord> = s.orEmpty().lineSequence().mapNotNull { line ->
        val p = line.split(';')
        if (p.size != 4) return@mapNotNull null
        val cats = p[1].split(',').mapNotNull { n -> StorageCategory.values().firstOrNull { it.name == n } }.toSet()
        CleanRecord(p[0].toLongOrNull() ?: return@mapNotNull null, cats, p[2].toLongOrNull() ?: 0L, p[3] == "1")
    }.toList()
}

/** Bayt → "1,2 GB" / "312 MB" (Türkçe ondalık virgül). */
object ByteFormat {
    fun human(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        val mb = b / (1024 * 1024)
        return when {
            mb >= 1024 -> "%.1f GB".format(java.util.Locale.ROOT, mb / 1024).replace('.', ',')
            mb >= 10 -> "${mb.toLong()} MB"
            mb >= 0.1 -> "%.1f MB".format(java.util.Locale.ROOT, mb).replace('.', ',')
            b > 0 -> "${(b / 1024).toLong().coerceAtLeast(1)} KB"
            else -> "0 MB"
        }
    }
}
