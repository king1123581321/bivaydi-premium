package com.bivaydi.premium.feature.media.sound

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.exp

/** Sentez girdisi: hız (km/s) ve yük (-1..1). */
data class DriveSignal(val speedKmh: Float, val load: Float) {
    val speedNorm: Float get() = (speedKmh / CabinSoundPack.MAX_KMH).coerceIn(0f, 1f)

    companion object { val IDLE = DriveSignal(0f, 0f) }
}

/**
 * Araç verisinden sürüş sinyali kestirimi (saf mantık).
 * - Güç DOĞRULANMIŞSA (gerçek kaynak, demo değil) yük = güç / [REF_POWER_KW] (rejenerasyon negatif).
 * - Değilse yük = hızın türevi (yumuşatılmış ivme) / [REF_ACCEL].
 * GPS hızı ~1 Hz geldiği için [at] son ivmeyle en çok [MAX_EXTRAPOLATE_MS] kadar ileri kestirir; ses basamaklanmaz.
 */
class DriveSignalEstimator {
    private var lastT = -1L
    private var lastV = 0.0 // m/s
    private var accel = 0.0 // m/s², yumuşatılmış
    private var power: Float? = null

    fun reset() { lastT = -1L; lastV = 0.0; accel = 0.0; power = null }

    /** Yeni ölçüm. [verifiedPowerKw] yalnız doğrulanmış kaynaktan; yoksa null. */
    fun sample(tMs: Long, speedKmh: Float, verifiedPowerKw: Float?) {
        val v = speedKmh.coerceAtLeast(0f) / 3.6
        power = verifiedPowerKw
        if (lastT >= 0) {
            val dt = (tMs - lastT) / 1000.0
            when {
                dt <= 0.03 -> return // aynı/çok sık örnek: ivmeyi bozma
                dt > 3.0 -> accel = 0.0 // uzun boşluk: sıfırdan başla
                else -> {
                    val raw = ((v - lastV) / dt).coerceIn(-12.0, 12.0)
                    val a = 1.0 - exp(-dt / ACCEL_TAU_S)
                    accel += a * (raw - accel)
                }
            }
        }
        lastT = tMs
        lastV = v
    }

    val accelMs2: Double get() = accel

    fun at(tMs: Long): DriveSignal {
        if (lastT < 0) return DriveSignal.IDLE
        val ahead = (tMs - lastT).coerceIn(0L, MAX_EXTRAPOLATE_MS) / 1000.0
        val v = (lastV + accel * ahead).coerceAtLeast(0.0)
        val load = power?.let { it / REF_POWER_KW } ?: (accel / REF_ACCEL).toFloat()
        return DriveSignal((v * 3.6).toFloat(), load.coerceIn(-1f, 1f))
    }

    companion object {
        /** Seal U EV ön motor tepe gücüne yakın başvuru (yalnız normalizasyon). */
        const val REF_POWER_KW = 150f
        const val REF_ACCEL = 3.0
        const val ACCEL_TAU_S = 0.6
        const val MAX_EXTRAPOLATE_MS = 1200L

        /** Güç yalnız gerçek (demo olmayan) kaynaktan gelirse kullanılır. */
        fun verifiedPowerKw(state: VehicleState): Float? = if (state.isDemo) null else state.snapshot.powerKw

        /** Vites: demo kaynakta yalnız CarPropertyManager'dan gerçekten okunduysa; yoksa UNKNOWN. */
        fun trustedGear(state: VehicleState): Gear =
            if (state.isDemo && CarPropertyField.GEAR !in state.snapshot.carPropertyFields) Gear.UNKNOWN else state.snapshot.gear
    }
}

/** Medya çalarken davranış. */
enum class MediaMixMode(val label: String) { DUCK("Kıs"), MUTE("Kapat"), KEEP("Değişmesin") }

/** Ses ortamı: başka çıkışlar ne yapıyor. */
data class AudioEnvironment(
    val mediaPlaying: Boolean = false,
    /** Telefon görüşmesi / zil / VoIP. */
    val callActive: Boolean = false,
    /** Navigasyon anonsu, asistan ya da sesli komut. */
    val promptActive: Boolean = false,
)

/** Ne zaman, hangi düzeyde çalınacağının saf kuralı. */
object CabinSoundPolicy {
    const val DUCK_FACTOR = 0.3f
    const val PROMPT_FACTOR = 0.15f
    const val MOVING_KMH = 3f

    fun isDriving(gear: Gear, speedKmh: Float): Boolean = when (gear) {
        Gear.D, Gear.R -> true
        Gear.P -> false
        Gear.N, Gear.UNKNOWN -> speedKmh >= MOVING_KMH
    }

    /** Deneme ekranı yalnız P'de (vites bilinmiyorsa dururken). "Tüm sürüş kilitlerini kaldır" açıksa her zaman. */
    fun previewAllowed(gear: Gear, speedKmh: Float, locksOff: Boolean): Boolean =
        locksOff || gear == Gear.P || ((gear == Gear.N || gear == Gear.UNKNOWN) && speedKmh < MOVING_KMH)

    /**
     * Hedef çıkış düzeyi 0..1. Telefon görüşmesinde her zaman 0. Deneme (preview) özelliğin açık olmasını ve
     * "yalnız sürüşte" kuralını beklemez (dinleyip karar verebilmek için) ama medya/anons kurallarına uyar.
     */
    fun gain(
        enabled: Boolean,
        volume: Float,
        onlyWhileDriving: Boolean,
        driving: Boolean,
        preview: Boolean,
        mediaMode: MediaMixMode,
        env: AudioEnvironment,
    ): Float {
        if (env.callActive) return 0f
        if (!preview) {
            if (!enabled) return 0f
            if (onlyWhileDriving && !driving) return 0f
        }
        var g = volume.coerceIn(0f, 1f)
        if (env.mediaPlaying) g *= when (mediaMode) {
            MediaMixMode.DUCK -> DUCK_FACTOR
            MediaMixMode.MUTE -> 0f
            MediaMixMode.KEEP -> 1f
        }
        if (env.promptActive) g *= PROMPT_FACTOR
        return g
    }
}

/**
 * P'deki deneme ekranı için sanal araç: gaz/fren kaydırıcısından hız ve yük üretir.
 * Basit EV benzeri model: gazla ivme, frende ve bırakınca hafif rejenerasyon, hava direnci.
 */
class PreviewSimulator {
    var speedKmh = 0f
        private set
    var load = 0f
        private set

    fun reset() { speedKmh = 0f; load = 0f }

    fun step(dtSec: Float, throttle: Float, brake: Float): DriveSignal {
        val dt = dtSec.coerceIn(0f, 0.2f)
        val t = throttle.coerceIn(0f, 1f)
        val b = brake.coerceIn(0f, 1f)
        val v = speedKmh / 3.6f
        val moving = v > 0.3f
        val drive = t * 3.6f * (1f - 0.35f * (v / 50f).coerceIn(0f, 1f))
        val regen = if (t == 0f && moving) 0.5f else 0f
        val resist = if (moving) 0.12f + 0.0004f * v * v else 0f
        val a = drive - b * 7f - regen - resist
        speedKmh = ((v + a * dt) * 3.6f).coerceIn(0f, CabinSoundPack.MAX_KMH)
        load = when {
            t > 0f -> t * (1f - 0.3f * (v / 50f).coerceIn(0f, 1f))
            moving -> -(0.15f + 0.8f * b)
            else -> 0f
        }.coerceIn(-1f, 1f)
        return DriveSignal(speedKmh, load)
    }
}
