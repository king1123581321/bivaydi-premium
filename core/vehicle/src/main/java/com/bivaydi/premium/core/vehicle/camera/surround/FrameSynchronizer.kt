package com.bivaydi.premium.core.vehicle.camera.surround

/**
 * Dört kameranın karelerini zaman damgasına göre eşler (saf Kotlin, Android'siz, birim testli).
 *
 * Her kamera için son [depth] karenin (zaman damgası, doku yuvası) halkası tutulur. [select]:
 *  - Canlı kameralar: son karesi [staleNs] içinde gelmiş olanlar (varış saati, monoton).
 *  - Canlı kameraların her biri için en fazla [windowNs] (16 ms) aralığa sığan, olabildiğince YENİ bir küme arar.
 *    Önce kümeye giren kamera sayısı, sonra yenilik en büyüklenir.
 *  - Kümeye giremeyen canlı kamera en yeni karesiyle gösterilir (eşlenmemiş olarak işaretlenir).
 *  - Bir kamerada zaman geriye gitmez: daha önce gösterilenden eski kare seçilmez (titreme olmaz).
 *
 * Zaman damgaları (SurfaceTexture.getTimestamp) kameralar arasında karşılaştırılamıyorsa çağıran
 * varış saatini zaman damgası olarak verir.
 */
class FrameSynchronizer(
    val cameraCount: Int = 4,
    val depth: Int = 4,
    val windowNs: Long = 16_000_000L,
    val staleNs: Long = 250_000_000L,
) {
    data class Frame(val timestampNs: Long, val slot: Int)

    class Selection(
        /** Kamera başına gösterilecek doku yuvası; -1 = gösterilecek kare yok. */
        val slots: IntArray,
        val timestamps: LongArray,
        val alive: BooleanArray,
        /** Tüm canlı kameralar tek pencerede eşlendi mi. */
        val synced: Boolean,
        /** Eşlenen karelerin zaman yayılımı (ns). */
        val spreadNs: Long,
        val inWindow: BooleanArray,
    )

    private val rings = Array(cameraCount) { ArrayDeque<Frame>(depth + 1) }
    private val lastArrival = LongArray(cameraCount) { Long.MIN_VALUE }
    private val lastPresented = LongArray(cameraCount) { Long.MIN_VALUE }

    /** Yeni kare. [slot] dokunun yazıldığı halka yuvası; aynı yuvadaki eski kayıt düşer. */
    fun push(camera: Int, timestampNs: Long, slot: Int, arrivalNs: Long) {
        if (camera !in 0 until cameraCount) return
        val ring = rings[camera]
        val newest = ring.lastOrNull()?.timestampNs
        // Zaman tabanı sıfırlandı (kamera yeniden açıldı): eski kayıtlar anlamsız.
        if (newest != null && timestampNs < newest - 1_000_000_000L) {
            ring.clear(); lastPresented[camera] = Long.MIN_VALUE
        }
        ring.removeAll { it.slot == slot }
        ring.addLast(Frame(timestampNs, slot))
        while (ring.size > depth) ring.removeFirst()
        lastArrival[camera] = arrivalNs
    }

    fun reset(camera: Int) {
        if (camera !in 0 until cameraCount) return
        rings[camera].clear()
        lastArrival[camera] = Long.MIN_VALUE
        lastPresented[camera] = Long.MIN_VALUE
    }

    fun resetAll() { for (i in 0 until cameraCount) reset(i) }

    fun select(nowNs: Long): Selection {
        val n = cameraCount
        val alive = BooleanArray(n) { rings[it].isNotEmpty() && lastArrival[it] != Long.MIN_VALUE && nowNs - lastArrival[it] <= staleNs }
        // Aday kareler: daha önce gösterilenden eski olmayanlar.
        val candidates = Array(n) { c ->
            if (!alive[c]) emptyList()
            else rings[c].filter { it.timestampNs >= lastPresented[c] }.ifEmpty { listOf(rings[c].last()) }
        }
        val active = (0 until n).filter { alive[it] }

        var bestPick: Array<Frame?> = arrayOfNulls(n)
        var bestCount = -1
        var bestAnchor = Long.MIN_VALUE
        for (a in active) {
            for (anchor in candidates[a]) {
                val t = anchor.timestampNs
                val pick = arrayOfNulls<Frame>(n)
                var count = 0
                for (c in active) {
                    val f = candidates[c].filter { it.timestampNs <= t && it.timestampNs >= t - windowNs }
                        .maxByOrNull { it.timestampNs }
                    if (f != null) { pick[c] = f; count++ }
                }
                if (count > bestCount || (count == bestCount && t > bestAnchor)) {
                    bestCount = count; bestAnchor = t; bestPick = pick
                }
            }
        }

        val slots = IntArray(n) { -1 }
        val ts = LongArray(n)
        val inWindow = BooleanArray(n)
        var minT = Long.MAX_VALUE
        var maxT = Long.MIN_VALUE
        for (c in active) {
            val f = bestPick[c]
            if (f != null) {
                inWindow[c] = true
                minT = minOf(minT, f.timestampNs); maxT = maxOf(maxT, f.timestampNs)
            }
            val chosen = f ?: candidates[c].maxByOrNull { it.timestampNs } ?: continue
            slots[c] = chosen.slot
            ts[c] = chosen.timestampNs
            lastPresented[c] = maxOf(lastPresented[c], chosen.timestampNs)
        }
        val synced = active.isNotEmpty() && active.all { inWindow[it] }
        val spread = if (maxT >= minT && minT != Long.MAX_VALUE) maxT - minT else 0L
        return Selection(slots, ts, alive, synced, spread, inWindow)
    }
}
