package com.bivaydi.premium.feature.navigation.vision

/** Yönetici kararı: kaç kare/sn, duraklatıldı mı, yorumlayıcı kapatılsın mı. */
data class RateDecision(
    val fps: Int,
    val paused: Boolean,
    /** Bellek azlığı: yorumlayıcı ve tamponlar bırakılmalı. */
    val releaseInterpreter: Boolean,
    val thermalLimited: Boolean,
    val memoryPaused: Boolean,
    val thermal: ThermalLevel,
) {
    /** İki çıkarım arası en kısa süre (ms); duraklatıldıysa Long.MAX_VALUE. */
    val periodMs: Long get() = if (paused || fps <= 0) Long.MAX_VALUE else 1000L / fps
}

/**
 * Isı ve bellek durumuna göre uyarlanır kare hızı (saf; iş parçacığı güvenli).
 *
 * Isı tablosu (sahibin isteği): normal 15 · MODERATE 8 · SEVERE 4 · CRITICAL ve üstü → duraklat.
 * Etkin hız ayrıca [ceilingFps] ile sınırlanır: görüntü YZ ilkesi "ısınma/pil için sürüşte bile ≤ 5 kare/sn"
 * olduğundan varsayılan tavan [DEFAULT_CEILING_FPS] = 15'tir (sahibinin kararı, 2026-12-06).
 * Bellek azlığı → [memoryCooldownMs] boyunca duraklat + yorumlayıcıyı kapat; süre dolunca yeniden açılır.
 */
class RateGovernor(
    val ceilingFps: Int = DEFAULT_CEILING_FPS,
    private val memoryCooldownMs: Long = 30_000L,
) {
    private var thermal = ThermalLevel.NONE
    private var memoryPausedUntilMs = 0L
    private var memoryPauseActive = false
    /** Çıkarım süresinin üstel ortalaması (ms); 0 = bilgi yok. */
    private var costEmaMs = 0.0

    /**
     * Ölçülen çıkarım süresi: kare hızı, YZ iş parçacığı zamanın en çok [DUTY] kadarını kullanacak şekilde
     * sınırlanır (ör. 100 ms → 5 kare/sn). Yavaş CPU'da kapanmak yerine yavaşlar. En az [MIN_LOAD_FPS].
     */
    @Synchronized fun onInferenceCost(ms: Long) {
        if (ms <= 0) return
        costEmaMs = if (costEmaMs <= 0.0) ms.toDouble() else costEmaMs * 0.8 + ms * 0.2
    }

    /** Yük tavanı (kare/sn); bilgi yoksa [ceilingFps]. */
    @Synchronized fun loadCapFps(): Int {
        if (costEmaMs <= 0.0) return ceilingFps
        return (1000.0 * DUTY / costEmaMs).toInt().coerceIn(MIN_LOAD_FPS, ceilingFps)
    }

    @Synchronized fun resetCost() { costEmaMs = 0.0 }

    @Synchronized fun onThermal(level: ThermalLevel) { thermal = level }

    @Synchronized fun onLowMemory(nowMs: Long) {
        memoryPauseActive = true
        memoryPausedUntilMs = nowMs + memoryCooldownMs
    }

    @Synchronized fun decide(nowMs: Long): RateDecision {
        if (memoryPauseActive && nowMs >= memoryPausedUntilMs) memoryPauseActive = false
        val table = fpsForThermal(thermal)
        val thermalLimited = table < NORMAL_FPS
        if (memoryPauseActive) {
            return RateDecision(0, paused = true, releaseInterpreter = true, thermalLimited = thermalLimited, memoryPaused = true, thermal = thermal)
        }
        if (table <= 0) {
            return RateDecision(0, paused = true, releaseInterpreter = false, thermalLimited = true, memoryPaused = false, thermal = thermal)
        }
        val fps = minOf(table, ceilingFps, loadCapFps()).coerceAtLeast(1)
        return RateDecision(fps, paused = false, releaseInterpreter = false, thermalLimited = thermalLimited, memoryPaused = false, thermal = thermal)
    }

    companion object {
        const val NORMAL_FPS = 15
        const val DUTY = 0.5
        const val MIN_LOAD_FPS = 2
        /** Görüntü YZ ilkesi: sürüşte bile ≤ 5 kare/sn (ısınma/pil). */
        const val DEFAULT_CEILING_FPS = 15

        fun fpsForThermal(level: ThermalLevel): Int = when (level) {
            ThermalLevel.NONE, ThermalLevel.LIGHT -> NORMAL_FPS
            ThermalLevel.MODERATE -> 8
            ThermalLevel.SEVERE -> 4
            ThermalLevel.CRITICAL, ThermalLevel.EMERGENCY, ThermalLevel.SHUTDOWN -> 0
        }
    }
}
