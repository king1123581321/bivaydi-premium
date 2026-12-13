package com.bivaydi.premium.feature.navigation.vision

/** Kalıcı anahtar-değer deposu (Android'de SharedPreferences, testte HashMap). */
interface KeyValueStore {
    fun getString(key: String): String?
    /** [value] null ise anahtar silinir. [durable] true ise diske hemen yazılmalıdır (commit). */
    fun putString(key: String, value: String?, durable: Boolean = false)
}

class MapKeyValueStore(val map: MutableMap<String, String> = HashMap()) : KeyValueStore {
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String?, durable: Boolean) {
        if (value == null) map.remove(key) else map[key] = value
    }
}

/**
 * Hızlandırıcı seçim defteri (saf). Kayıtlar [configKey] (model sürümü + uygulama sürümü + Build.FINGERPRINT + TFLite sürümü)
 * ile bağlıdır; anahtar değişince (OTA, yeni model) her şey sıfırlanıp zincir yeniden denenir.
 *
 * Yerel (native) çökmeye karşı: bir hızlandırıcı denenmeden önce "probing" işareti diske YAZILIR;
 * deneme bitince silinir. Uygulama deneme sırasında çökerse işaret sonraki açılışta bulunur ve o hızlandırıcı
 * "kötü" sayılır. CPU iki kez çökerse YZ bu yapılandırmada kapatılır (çökme döngüsü olmasın).
 */
class AcceleratorLedger(private val store: KeyValueStore, private val configKey: String) {

    init {
        if (store.getString(K_CONFIG) != configKey) {
            for (k in listOf(K_CHOICE, K_BAD, K_PROBING, K_CPU_CRASHES)) store.putString(k, null)
            store.putString(K_CONFIG, configKey, durable = true)
        }
    }

    /** Önceki çalışmada deneme sırasında çökülmüşse o hızlandırıcıyı kötü işaretler ve döndürür. */
    fun recoverFromCrash(): Accelerator? {
        val a = Accelerator.parse(store.getString(K_PROBING)) ?: return null
        store.putString(K_PROBING, null, durable = true)
        if (a == Accelerator.CPU) {
            val n = (store.getString(K_CPU_CRASHES)?.toIntOrNull() ?: 0) + 1
            store.putString(K_CPU_CRASHES, n.toString(), durable = true)
        } else {
            markBad(a)
        }
        return a
    }

    /** CPU yolu bu yapılandırmada 2 kez yerel çökmeye yol açtıysa true. */
    val disabledForConfig: Boolean
        get() = (store.getString(K_CPU_CRASHES)?.toIntOrNull() ?: 0) >= MAX_CPU_CRASHES

    val bad: Set<Accelerator>
        get() = store.getString(K_BAD).orEmpty().split(',').mapNotNull { Accelerator.parse(it.trim()) }.toSet()

    val choice: Accelerator? get() = Accelerator.parse(store.getString(K_CHOICE))?.takeIf { it !in bad }

    /**
     * Denenecek sıra. Önbellekte çalışan seçim varsa o ve altındakiler; yoksa tüm zincir eksi kötüler.
     * CPU her zaman son adaydır.
     */
    fun candidates(): List<Accelerator> {
        val badSet = bad
        val start = choice
        val chain = if (start != null) Accelerator.CHAIN.dropWhile { it != start } else Accelerator.CHAIN
        val out = chain.filter { it == Accelerator.CPU || it !in badSet }
        return if (Accelerator.CPU in out) out else out + Accelerator.CPU
    }

    /** Yalnız CPU (devre dışı sonrası otomatik yeniden deneme). */
    fun cpuOnlyCandidates(): List<Accelerator> = listOf(Accelerator.CPU)

    /** Kullanıcı "Yeniden dene" dedi: CPU çökme sayacı sıfırlanır (kötü hızlandırıcı işaretleri kalır). */
    fun clearCpuCrashes() = store.putString(K_CPU_CRASHES, null, durable = true)

    /** CPU çökme sayısı (tanılama). */
    val cpuCrashes: Int get() = store.getString(K_CPU_CRASHES)?.toIntOrNull() ?: 0

    fun beginProbe(a: Accelerator) = store.putString(K_PROBING, a.name, durable = true)

    /** Deneme hızlandırıcıdan bağımsız nedenle (ör. model biçimi) bitti: işaret silinir, hiçbir şey kötü sayılmaz. */
    fun abortProbe() = store.putString(K_PROBING, null, durable = true)

    fun endProbe(a: Accelerator, ok: Boolean) {
        store.putString(K_PROBING, null, durable = true)
        if (ok) store.putString(K_CHOICE, a.name) else markBad(a)
    }

    /** CPU dışındakiler kalıcı olarak kötü işaretlenir (bu yapılandırma için). */
    fun markBad(a: Accelerator) {
        if (a == Accelerator.CPU) return
        val set = bad + a
        store.putString(K_BAD, Accelerator.CHAIN.filter { it in set }.joinToString(",") { it.name }, durable = true)
        if (Accelerator.parse(store.getString(K_CHOICE)) == a) store.putString(K_CHOICE, null)
    }

    /** Çalışırken hata: bir alt seviyeye in ve kaydet. CPU'da CPU kalır. */
    fun demote(current: Accelerator): Accelerator {
        markBad(current)
        val next = current.lower() ?: Accelerator.CPU
        if (next != Accelerator.CPU || current != Accelerator.CPU) store.putString(K_CHOICE, next.name)
        return next
    }

    companion object {
        const val MAX_CPU_CRASHES = 2
        private const val K_CONFIG = "config"
        private const val K_CHOICE = "choice"
        private const val K_BAD = "bad"
        private const val K_PROBING = "probing"
        private const val K_CPU_CRASHES = "cpu_crashes"
    }
}

/** Isınma çıkarımının çıktı tutarlılık denetimi (saf). */
object OutputSanity {
    /**
     * [count] sonlu ve 0..maxDet; ilk `count` kutu sonlu ve [-0.5, 1.5] içinde; iki aday dizi (sınıf/skor)
     * sonlu, biri tamamen [0,1] (skor), diğeri [0, 1000] (sınıf kimliği).
     */
    fun isSane(count: Float, maxDet: Int, boxes: Array<FloatArray>, a: FloatArray, b: FloatArray): Boolean {
        if (!count.isFinite() || count < 0f || count > maxDet + 0.5f) return false
        val n = count.toInt().coerceIn(0, minOf(maxDet, boxes.size, a.size, b.size))
        for (i in 0 until n) {
            if (boxes[i].size < 4) return false
            for (v in boxes[i]) if (!v.isFinite() || v < -0.5f || v > 1.5f) return false
            if (!a[i].isFinite() || !b[i].isFinite()) return false
        }
        if (n == 0) return true
        fun inUnit(x: FloatArray) = (0 until n).all { x[it] in -0.01f..1.01f }
        fun inClass(x: FloatArray) = (0 until n).all { x[it] in -0.01f..1000f }
        return (inUnit(a) && inClass(b)) || (inUnit(b) && inClass(a))
    }
}
