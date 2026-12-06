package com.bivaydi.premium.feature.navigation.vision

/**
 * Kaynak başına "yalnız en son kare" yuvası (saf; iş parçacığı güvenli).
 * Yeni kare gelince eskisi düşürülür ([onDrop] ile tampon havuza döner). [take] adil sırayla
 * (en uzun süredir hizmet görmeyen kaynak önce) bekleyen bir kare verir; böylece ön kamera ile 360°
 * kaynakları aynı motoru paylaşırken biri diğerini aç bırakmaz.
 */
class LatestFrameSlots<T : Any>(private val onDrop: (T) -> Unit = {}) {
    private class Slot<T>(var item: T?, var lastServedTick: Long)

    private val slots = LinkedHashMap<String, Slot<T>>()
    private var tick = 0L

    /** @return eski bir kare düşürüldüyse true. */
    fun put(sourceId: String, item: T): Boolean {
        val dropped: T?
        synchronized(this) {
            val s = slots.getOrPut(sourceId) { Slot(null, -1L) }
            dropped = s.item
            s.item = item
        }
        dropped?.let(onDrop)
        return dropped != null
    }

    @Synchronized fun take(): Pair<String, T>? {
        var bestId: String? = null
        var best: Slot<T>? = null
        for ((id, s) in slots) {
            if (s.item == null) continue
            if (best == null || s.lastServedTick < best.lastServedTick) { bestId = id; best = s }
        }
        val s = best ?: return null
        val item = s.item ?: return null
        s.item = null
        s.lastServedTick = ++tick
        return bestId!! to item
    }

    @Synchronized fun hasPending(): Boolean = slots.values.any { it.item != null }

    /** [sourceId] null ise tüm kaynaklar. Bekleyen kareler [onDrop] ile bırakılır. */
    fun clear(sourceId: String? = null) {
        val dropped = ArrayList<T>()
        synchronized(this) {
            val targets = if (sourceId == null) slots.values.toList() else listOfNotNull(slots[sourceId])
            for (s in targets) { s.item?.let(dropped::add); s.item = null }
            if (sourceId != null) slots.remove(sourceId)
        }
        dropped.forEach(onDrop)
    }
}
