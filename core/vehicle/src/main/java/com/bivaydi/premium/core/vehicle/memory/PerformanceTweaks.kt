package com.bivaydi.premium.core.vehicle.memory

/**
 * Geri alınabilir performans ayarlarının kaydı. Her ayar için İLK önceki değer saklanır; aynı ayar
 * birkaç kez değiştirilse de "Geri al" hep kullanıcının başlangıç değerine döner.
 * Araca hiçbir komut yoktur: yalnız Android görünüm ayarları ve bu uygulamanın kendi tercihleri.
 */
data class TweakRecord(
    val id: String,
    val label: String,
    /** Değişiklikten önceki (asıl) değer; geri alma bunu yazar. */
    val previous: String,
    val applied: String,
    val atMs: Long,
)

object TweakLedger {
    fun apply(ledger: Map<String, TweakRecord>, id: String, label: String, current: String, newValue: String, nowMs: Long): Map<String, TweakRecord> {
        val original = ledger[id]?.previous ?: current
        if (sameValue(original, newValue)) return ledger - id // başlangıç değerine dönüldü → kayıt gerekmez
        return ledger + (id to TweakRecord(id, label, original, newValue, nowMs))
    }

    /** Geri alınacak kaydı ve kalan defteri döndürür. */
    fun revert(ledger: Map<String, TweakRecord>, id: String): Pair<TweakRecord?, Map<String, TweakRecord>> = ledger[id] to (ledger - id)

    /** Sayısal değerler "1" / "1.0" farkını eşit sayar. */
    fun sameValue(a: String, b: String): Boolean {
        val x = a.trim().toDoubleOrNull()
        val y = b.trim().toDoubleOrNull()
        return if (x != null && y != null) x == y else a.trim() == b.trim()
    }

    fun encode(ledger: Map<String, TweakRecord>): String = ledger.values.sortedBy { it.atMs }.joinToString("\n") { r ->
        listOf(r.id, r.label, r.previous, r.applied, r.atMs.toString()).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
    }

    fun decode(s: String?): Map<String, TweakRecord> = s.orEmpty().lineSequence().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 5) return@mapNotNull null
        val at = p[4].toLongOrNull() ?: return@mapNotNull null
        p[0] to TweakRecord(p[0], p[1], p[2], p[3], at)
    }.toMap()
}

/** Android animasyon ölçekleri (Settings.Global). Yazmak WRITE_SECURE_SETTINGS ister → yalnız ADB kabuğu. */
object AnimationScales {
    val KEYS = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
    val LABELS = mapOf(
        "window_animation_scale" to "Pencere animasyon ölçeği",
        "transition_animation_scale" to "Geçiş animasyon ölçeği",
        "animator_duration_scale" to "Animatör süre ölçeği",
    )
    /** Seçenekler: 1× (varsayılan), 0,5× (önerilen), kapalı. */
    val OPTIONS = listOf(1f, 0.5f, 0f)

    fun format(v: Float): String = when (v) {
        0f -> "0"
        1f -> "1.0"
        else -> v.toString()
    }

    fun label(v: Float): String = when (v) {
        0f -> "Kapalı"
        1f -> "1×"
        else -> "${format(v).replace('.', ',')}×"
    }

    fun putCommand(key: String, value: String): String {
        require(key in KEYS)
        val v = value.trim().toFloatOrNull()?.coerceIn(0f, 10f) ?: 1f
        return "settings put global $key ${format(v)}"
    }

    /** `adb shell` ile elle yazılabilecek komutlar (ADB yokken kopyalanabilir metin). */
    fun commandsFor(v: Float): String = KEYS.joinToString("\n") { "adb shell " + putCommand(it, format(v)) }

    /** `settings get global …` çıktısı: "0.5", "null" ya da boş. null → varsayılan 1. */
    fun parse(output: String?): Float? {
        val t = output?.trim().orEmpty()
        if (t.isEmpty() || t == "null") return null
        return t.toFloatOrNull()
    }
}

data class InstalledApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val firstInstallMs: Long,
    /** Bilinen son kullanım (UsageStats / Uygulama Arşivi); hiç yoksa null. */
    val lastUsedMs: Long?,
    val sizeBytes: Long?,
)

object UnusedApps {
    const val THRESHOLD_MS = 30L * 24 * 60 * 60 * 1000

    /**
     * 30+ gündür açılmamış kullanıcı uygulamaları. Kullanım erişimi yoksa ([usageKnown] = false) boş döner:
     * DiLink başlatıcısından açılan uygulamaları göremeyiz, yanlışlıkla "kullanılmıyor" demeyiz.
     * Sistem/BYD/projeksiyon uygulamaları ve bu uygulama asla önerilmez. Yeni kurulanlar (30 günden genç) önerilmez.
     */
    fun select(apps: List<InstalledApp>, nowMs: Long, usageKnown: Boolean, ownPackage: String?, thresholdMs: Long = THRESHOLD_MS): List<InstalledApp> {
        if (!usageKnown) return emptyList()
        return apps.filter { a ->
            !a.isSystem &&
                !SmartCleanPolicy.isNeverTouch(a.packageName, false, ownPackage) &&
                a.firstInstallMs > 0 && nowMs - a.firstInstallMs > thresholdMs &&
                (a.lastUsedMs == null || nowMs - a.lastUsedMs > thresholdMs)
        }.sortedWith(compareByDescending<InstalledApp> { it.sizeBytes ?: 0L }.thenBy { it.label })
    }
}

object StorageHealth {
    const val LOW_RATIO = 0.15

    fun freeRatio(freeBytes: Long, totalBytes: Long): Double = if (totalBytes <= 0) 1.0 else freeBytes.toDouble() / totalBytes

    fun isLow(freeBytes: Long, totalBytes: Long): Boolean = totalBytes > 0 && freeRatio(freeBytes, totalBytes) < LOW_RATIO
}
