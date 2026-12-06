package com.bivaydi.premium.core.vehicle.memory

import java.util.concurrent.ConcurrentHashMap

/**
 * Bellekte yer tutan ve istenince boşaltılabilen bir önbellek (simge LRU'su, logo/afiş önbelleği …).
 * Bellek Temizleyici bunları [MemoryTrimRegistry] üzerinden bulur; modüller birbirine bağımlı olmaz.
 */
interface MemoryTrimmable {
    /** Kısa, kalıcı ad (ör. "app-icons"); aynı adla yeniden kayıt eskisinin yerini alır. */
    val trimName: String

    /** Şu an tutulan yaklaşık bayt (bilinmiyorsa null). */
    fun currentBytes(): Long? = null

    /**
     * Önbelleği küçültür. [aggressive] = true → tamamen boşalt (kullanıcı "Temizle"ye bastı);
     * false → yarıya indir (otomatik temizlik / sistem bellek uyarısı).
     * Ekranda o an görünen öğeyi (ör. seçili duvar kâğıdı) bırakmamak uygulayanın sorumluluğundadır.
     */
    fun trim(aggressive: Boolean)
}

/** Bir önbelleğin temizlik öncesi/sonrası boyutu. */
data class TrimReport(val name: String, val beforeBytes: Long?, val afterBytes: Long?) {
    val freedBytes: Long? get() = if (beforeBytes != null && afterBytes != null) (beforeBytes - afterBytes).coerceAtLeast(0L) else null
}

/**
 * Süreç içi önbellek kayıt defteri. Kaydetmek tek satırdır:
 * ```
 * init { MemoryTrimRegistry.registerLru("iptv-logos", cache) }
 * ```
 * Kayıtlar güçlü referans tutar; yalnız uygulama ömrü boyunca yaşayan `object` önbellekler kaydedilmelidir.
 */
object MemoryTrimRegistry {
    private val items = ConcurrentHashMap<String, MemoryTrimmable>()

    fun register(item: MemoryTrimmable) {
        items[item.trimName] = item
    }

    /** Lambda ile kayıt. */
    fun register(name: String, bytes: () -> Long? = { null }, trim: (aggressive: Boolean) -> Unit) {
        register(object : MemoryTrimmable {
            override val trimName = name
            override fun currentBytes(): Long? = bytes()
            override fun trim(aggressive: Boolean) = trim(aggressive)
        })
    }

    /**
     * `android.util.LruCache` kaydı. `sizeOf` bayt döndürüyorsa [currentBytes] gerçek bayttır
     * (projedeki tüm önbellekler `width * height * 4` kullanır).
     */
    fun registerLru(name: String, cache: android.util.LruCache<*, *>) {
        register(name, bytes = { cache.size().toLong() }) { aggressive ->
            if (aggressive) cache.evictAll() else cache.trimToSize(cache.size() / 2)
        }
    }

    fun unregister(name: String) {
        items.remove(name)
    }

    fun names(): List<String> = items.keys.sorted()

    /** Kayıtlı önbelleklerin toplam boyutu (bilinenlerin toplamı). */
    fun totalBytes(): Long = items.values.sumOf { runCatching { it.currentBytes() }.getOrNull() ?: 0L }

    /** Hepsini küçültür; biri hata verirse diğerleri yine de çalışır. */
    fun trimAll(aggressive: Boolean): List<TrimReport> = items.values.sortedBy { it.trimName }.map { t ->
        val before = runCatching { t.currentBytes() }.getOrNull()
        runCatching { t.trim(aggressive) }
        TrimReport(t.trimName, before, runCatching { t.currentBytes() }.getOrNull())
    }

    /** Yalnız testler için. */
    internal fun clearForTest() = items.clear()
}
