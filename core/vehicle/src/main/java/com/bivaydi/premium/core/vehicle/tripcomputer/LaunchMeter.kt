package com.bivaydi.premium.core.vehicle.tripcomputer

import com.bivaydi.premium.core.vehicle.AccelerationTimer
import com.bivaydi.premium.core.vehicle.KeyValueStore
import com.bivaydi.premium.core.vehicle.model.Gear
import java.util.Locale
import kotlin.math.sqrt

/** 0–100 ölçümünde hızın nereden geldiği (kayda yazılır). */
enum class SpeedSource(val label: String) {
    GPS_DOPPLER("GPS (Doppler hızı)"),
    GPS_POSITION("GPS (konum farkından)"),
    VEHICLE("Araç hızı (doğrulanmış kaynak)"),
}

/** Tamamlanmış bir 0–100 ölçümü. */
data class LaunchRun(
    val atMs: Long,
    val durationMs: Long,
    val source: SpeedSource,
    /** Koşu sırasındaki ortalama örnek aralığı (ms). */
    val avgSampleIntervalMs: Long,
) {
    /**
     * Tahmini belirsizlik (±s). Başlangıç ve bitiş anları iki örnek arasında doğrusal enterpolasyonla bulunur;
     * her uçta hata en çok yarım aralık, iki uç bağımsız → √2 × aralık/2. Konum farkından hız ölçümünde
     * hız gecikmeli ve gürültülü olduğu için iki katı alınır.
     */
    val uncertaintySec: Double
        get() {
            val base = sqrt(2.0) * avgSampleIntervalMs / 2.0 / 1000.0
            return if (source == SpeedSource.GPS_POSITION) base * 2.0 else base
        }

    val accuracyNote: String
        get() {
            val hz = if (avgSampleIntervalMs > 0) 1000.0 / avgSampleIntervalMs else 0.0
            return String.format(Locale.US, "%s · %.1f Hz · ±%.2f s", source.label, hz, uncertaintySec).replace('.', ',')
        }
}

/**
 * 0–100 km/s ölçer. Yalnızca doğrulanmış vites **P→D** geçişinde otomatik hazır olur (her kırmızı ışıkta değil);
 * elle de kurulabilir. Tek atımlıktır: ölçüm bitince, iptal olunca ya da [armTimeoutMs] içinde kalkış olmazsa kapanır.
 */
class LaunchMeter(
    private val targetKmh: Float = 100f,
    private val armTimeoutMs: Long = 120_000L,
    /** Bu süreden uzun "koşu" gerçek bir kalkış değildir (trafikte yavaş hızlanma). */
    private val maxRunMs: Long = 30_000L,
) {
    enum class Phase { OFF, ARMED, RUNNING, DONE }

    var phase: Phase = Phase.OFF
        private set
    var lastRun: LaunchRun? = null
        private set
    var autoArmed: Boolean = false
        private set

    private val timer = AccelerationTimer(targetKmh)
    private var lastTrustedGear: Gear = Gear.UNKNOWN
    private var armedAtMs = 0L
    private var runSamples = 0
    private var runFirstMs = 0L
    private var runLastMs = 0L
    private var runSource: SpeedSource = SpeedSource.GPS_DOPPLER

    /**
     * Vites bildirimi. [trusted] = vites doğrulanmış kaynaktan (demo değil). Doğrulanmamış vites yok sayılır.
     */
    fun onGear(gear: Gear, trusted: Boolean, nowMs: Long) {
        if (!trusted || gear == Gear.UNKNOWN) return
        val prev = lastTrustedGear
        lastTrustedGear = gear
        if (gear == Gear.D && prev == Gear.P && phase != Phase.RUNNING) arm(nowMs, auto = true)
        // P'ye ya da R'ye geçişte bekleyen otomatik hazırlık iptal.
        if ((gear == Gear.P || gear == Gear.R) && phase == Phase.ARMED) disarm()
    }

    fun arm(nowMs: Long, auto: Boolean = false) {
        timer.reset()
        phase = Phase.ARMED
        autoArmed = auto
        armedAtMs = nowMs
        runSamples = 0
    }

    fun disarm() {
        timer.reset()
        phase = Phase.OFF
        autoArmed = false
    }

    /** Hız örneği. Ölçüm tamamlanırsa sonucu döner. */
    fun feed(timeMs: Long, speedKmh: Float, source: SpeedSource): LaunchRun? {
        when (phase) {
            Phase.OFF, Phase.DONE -> return null
            Phase.ARMED -> if (timeMs - armedAtMs > armTimeoutMs && timer.phase != AccelerationTimer.Phase.RUNNING) {
                disarm(); return null
            }
            Phase.RUNNING -> Unit
        }
        val result = timer.feed(timeMs, speedKmh)
        when (timer.phase) {
            AccelerationTimer.Phase.RUNNING -> {
                if (phase != Phase.RUNNING) {
                    phase = Phase.RUNNING; runSamples = 0; runFirstMs = timeMs; runSource = source
                }
                runSamples++
                runLastMs = timeMs
                // Kaynak koşu ortasında kötüleşirse kötü olanı kaydet.
                if (source == SpeedSource.GPS_POSITION) runSource = source
                if (timeMs - runFirstMs > maxRunMs) { disarm(); return null }
            }
            AccelerationTimer.Phase.ARMED -> if (phase == Phase.RUNNING) {
                // Durdu: tek atımlık ölçüm iptal, yeniden hazır (aynı P→D oturumu içinde).
                phase = Phase.ARMED; armedAtMs = timeMs
            }
            else -> Unit
        }
        if (result != null) {
            runSamples++
            runLastMs = timeMs
            val interval = if (runSamples > 1) (runLastMs - runFirstMs) / (runSamples - 1) else 1000L
            val run = LaunchRun(atMs = timeMs, durationMs = result, source = runSource, avgSampleIntervalMs = interval.coerceAtLeast(1L))
            lastRun = run
            phase = Phase.DONE
            autoArmed = false
            return run
        }
        return null
    }

    fun elapsedMs(nowMs: Long): Long = if (phase == Phase.RUNNING) timer.elapsedMs(nowMs) else 0L
}

/** 0–100 geçmişi: en çok [max] kayıt, en yeni başta. Basit metin biçimi (JSON yok). */
class LaunchHistoryStore(private val store: KeyValueStore, private val max: Int = 20) {
    fun load(): List<LaunchRun> = decode(store.getString(KEY))

    fun add(run: LaunchRun): List<LaunchRun> {
        val list = (listOf(run) + load()).take(max)
        store.putString(KEY, list.joinToString(";") { "${it.atMs},${it.durationMs},${it.source.name},${it.avgSampleIntervalMs}" })
        return list
    }

    fun clear() = store.putString(KEY, "")

    companion object {
        const val KEY = "launch_history_v1"

        fun decode(s: String?): List<LaunchRun> {
            if (s.isNullOrBlank()) return emptyList()
            return s.split(";").mapNotNull { part ->
                val f = part.split(",")
                if (f.size != 4) return@mapNotNull null
                val at = f[0].toLongOrNull() ?: return@mapNotNull null
                val d = f[1].toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                val src = runCatching { SpeedSource.valueOf(f[2]) }.getOrNull() ?: return@mapNotNull null
                val iv = f[3].toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                LaunchRun(at, d, src, iv)
            }
        }
    }
}
