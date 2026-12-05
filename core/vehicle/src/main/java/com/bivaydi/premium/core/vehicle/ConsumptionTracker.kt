package com.bivaydi.premium.core.vehicle

import android.content.Context
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import java.util.Locale

/** Basit kalıcı anahtar-değer deposu (test için Android'siz uygulanabilir). */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

/** Bellekte tutan depo (testler ve Context yokken). */
class InMemoryKeyValueStore : KeyValueStore {
    private val map = HashMap<String, String>()
    @Synchronized override fun getString(key: String): String? = map[key]
    @Synchronized override fun putString(key: String, value: String) { map[key] = value }
}

/** SharedPreferences tabanlı depo. */
class SharedPreferencesKeyValueStore(context: Context, name: String = "bivaydi_consumption") : KeyValueStore {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) { prefs.edit().putString(key, value).apply() }
}

/**
 * Kişisel tüketim: son ~[windowKm] km'lik GERÇEK sürüşün kWh/km ortalaması.
 *
 * - Yalnızca MOCK olmayan kaynaktan ve güç (packKw) biliniyorken gelen dilimler sayılır;
 *   demo verisi geçmişi asla kirletmez.
 * - Geçmiş [bucketKm]'lik kovalarda tutulur (küçük halka tampon) ve [store]'a yazılır.
 * - Enerji nettir (rejenerasyon düşülür) — menzil için gerçekçi olan budur.
 * - [minKm] km'den az veri varken ya da net tüketim ≤ 0 iken ortalama `null`'dır.
 */
class ConsumptionTracker(
    private val store: KeyValueStore,
    private val bucketKm: Double = 10.0,
    private val windowKm: Double = 300.0,
    private val minKm: Double = 20.0,
    private val saveEveryKm: Double = 1.0,
) {
    private data class Bucket(val km: Double, val kwh: Double)

    private val buckets = ArrayDeque<Bucket>()
    private var curKm = 0.0
    private var curKwh = 0.0
    private var unsavedKm = 0.0

    init { load() }

    /** Toplam kayıtlı gerçek mesafe (km). */
    val totalKm: Double
        @Synchronized get() = buckets.sumOf { it.km } + curKm

    /** Toplam net enerji (kWh). */
    val totalKwh: Double
        @Synchronized get() = buckets.sumOf { it.kwh } + curKwh

    /**
     * Bir entegrasyon dilimi ekler. [energyKwh] net enerjidir (rejenerasyonda negatif);
     * `null` ise (güç bilinmiyor) dilim atılır — enerjisiz mesafe ortalamayı bozar.
     * Dilim sayıldıysa true döner.
     */
    @Synchronized
    fun add(source: DataSourceKind, distanceKm: Double, energyKwh: Double?): Boolean {
        if (source == DataSourceKind.MOCK || energyKwh == null) return false
        if (!distanceKm.isFinite() || !energyKwh.isFinite() || distanceKm < 0.0) return false
        if (distanceKm == 0.0 && energyKwh == 0.0) return false
        curKm += distanceKm
        curKwh += energyKwh
        unsavedKm += distanceKm
        var closed = false
        while (curKm >= bucketKm) {
            // Kovayı tam bucketKm'de kapat, artanı oransal olarak yeni kovaya taşı.
            val frac = bucketKm / curKm
            buckets.addLast(Bucket(bucketKm, curKwh * frac))
            curKwh *= (1.0 - frac)
            curKm -= bucketKm
            closed = true
        }
        if (closed) trim()
        if (closed || unsavedKm >= saveEveryKm) save()
        return true
    }

    /** kWh/km ortalaması; yeterli gerçek veri yoksa null. */
    @Synchronized
    fun avgKwhPerKm(): Double? {
        val km = buckets.sumOf { it.km } + curKm
        if (km < minKm) return null
        val avg = (buckets.sumOf { it.kwh } + curKwh) / km
        return avg.takeIf { it.isFinite() && it > 0.0 }
    }

    @Synchronized
    fun clear() {
        buckets.clear(); curKm = 0.0; curKwh = 0.0
        save()
    }

    /** Uygulama kapanmadan önce kısmi kovayı da yazmak için. */
    @Synchronized
    fun flush() = save()

    private fun trim() {
        // Kısmi kova dahil toplam pencereyi aşıyorsa en eski tam kovaları at.
        while (buckets.isNotEmpty() && buckets.sumOf { it.km } + curKm - buckets.first().km >= windowKm) {
            buckets.removeFirst()
        }
    }

    private fun save() {
        unsavedKm = 0.0
        store.putString(KEY, encode())
    }

    private fun encode(): String {
        val parts = buckets.map { fmt(it.km) + ":" + fmt(it.kwh) }
        return parts.joinToString(";") + "|" + fmt(curKm) + ":" + fmt(curKwh)
    }

    private fun load() {
        val s = store.getString(KEY) ?: return
        runCatching {
            val (full, partial) = s.split("|").let { it[0] to it.getOrElse(1) { "" } }
            val loaded = full.split(";").filter { it.isNotBlank() }.mapNotNull { pair(it)?.let { (k, e) -> Bucket(k, e) } }
            val cur = pair(partial)
            buckets.clear()
            buckets.addAll(loaded.filter { it.km > 0.0 })
            curKm = cur?.first?.coerceAtLeast(0.0) ?: 0.0
            curKwh = cur?.second ?: 0.0
            trim()
        }.onFailure {
            buckets.clear(); curKm = 0.0; curKwh = 0.0
        }
    }

    private fun pair(s: String): Pair<Double, Double>? {
        val p = s.split(":")
        if (p.size != 2) return null
        val a = p[0].toDoubleOrNull() ?: return null
        val b = p[1].toDoubleOrNull() ?: return null
        if (!a.isFinite() || !b.isFinite()) return null
        return a to b
    }

    private fun fmt(v: Double) = String.format(Locale.US, "%.5f", v)

    companion object {
        const val KEY = "consumption_v1"

        /**
         * Kişisel menzil (km) = kalan enerji / ortalama tüketim.
         * Kalan enerji = usableKwh × SoC/100. Herhangi bir girdi yoksa ya da demo ise null.
         */
        fun personalRangeKm(
            isDemo: Boolean,
            usableKwh: Float?,
            socPercent: Float?,
            avgKwhPerKm: Double?,
        ): Double? {
            if (isDemo || usableKwh == null || socPercent == null || avgKwhPerKm == null) return null
            if (usableKwh <= 0f || socPercent !in 0f..100f || avgKwhPerKm <= 0.0) return null
            return usableKwh.toDouble() * socPercent / 100.0 / avgKwhPerKm
        }
    }
}
