package com.bivaydi.premium.feature.navigation.vision

/**
 * Çıkarım bekçisi (saf durum makinesi; iş parçacığı güvenli).
 *
 * - Her çıkarımın süresi bildirilir. [slowMs] üstü art arda [slowStreakLimit] kare → yeniden oluştur (bir alt
 *   hızlandırıcıya inilir). CPU'da yeniden oluşturmak hızlandırmaz: CPU için eşik [cpuSlowMs] (yalnız gerçekten
 *   patolojik süreler hata sayılır); normal yavaşlık [RateGovernor.onInferenceCost] ile kare hızını düşürür.
 *   (2026-12-07: araçta 1080p kayıt + önizleme yükünde CPU çıkarımı 250 ms'yi aşıp 5 "hata" ile YZ'yi kapatıyordu.)
 * - İstisna / açılamama / takılma → yeniden oluştur (üstel geri çekilmeyle).
 * - Yeniden oluşturma bir "hata" sayılır; art arda [maxConsecutiveFailures] hata → oturum boyunca devre dışı.
 * - Hata sayacı yalnız [stableAfter] ardışık sağlıklı kareden sonra sıfırlanır (bir iyi / bir kötü salınım
 *   sonsuz döngüye girmesin).
 */
class InferenceWatchdog(
    val slowMs: Long = 250L,
    val cpuSlowMs: Long = 1_500L,
    private val slowStreakLimit: Int = 3,
    private val maxConsecutiveFailures: Int = 5,
    private val stableAfter: Int = 20,
    private val baseBackoffMs: Long = 1_000L,
    private val maxBackoffMs: Long = 30_000L,
) {
    sealed interface Verdict {
        /** Devam. */
        data object Ok : Verdict
        /** Yavaş ama henüz eşik aşılmadı. */
        data object Slow : Verdict
        /** Yorumlayıcıyı kapat, [backoffMs] bekle, yeniden aç (gerekirse bir alt hızlandırıcıya in). */
        data class Recreate(val backoffMs: Long, val failures: Int, val reason: String) : Verdict
        /** Bu oturumda YZ katmanını kapat. */
        data object Disable : Verdict
    }

    var consecutiveFailures = 0
        private set
    var disabled = false
        private set
    private var slowStreak = 0
    private var goodStreak = 0

    @Synchronized fun onInference(ms: Long, accelerator: Accelerator? = null): Verdict {
        if (disabled) return Verdict.Disable
        val limit = if (accelerator == Accelerator.CPU) cpuSlowMs else slowMs
        if (ms > limit) {
            goodStreak = 0
            slowStreak++
            if (slowStreak >= slowStreakLimit) return fail("yavaş çıkarım (${ms} ms × $slowStreak)")
            return Verdict.Slow
        }
        slowStreak = 0
        goodStreak++
        if (goodStreak >= stableAfter) consecutiveFailures = 0
        return Verdict.Ok
    }

    @Synchronized fun onError(reason: String = "istisna"): Verdict {
        if (disabled) return Verdict.Disable
        return fail(reason)
    }

    /** Yeni oturum (ör. kullanıcı AR'dan çıkıp yeniden girdi değil — uygulama yeniden başladı). */
    @Synchronized fun reset() {
        consecutiveFailures = 0
        disabled = false
        slowStreak = 0
        goodStreak = 0
    }

    private fun fail(reason: String): Verdict {
        slowStreak = 0
        goodStreak = 0
        consecutiveFailures++
        if (consecutiveFailures >= maxConsecutiveFailures) {
            disabled = true
            return Verdict.Disable
        }
        return Verdict.Recreate(backoffFor(consecutiveFailures), consecutiveFailures, reason)
    }

    /** 1 → base, 2 → 2·base, 3 → 4·base … en çok [maxBackoffMs]. */
    fun backoffFor(failures: Int): Long {
        val shift = (failures - 1).coerceIn(0, 20)
        return (baseBackoffMs shl shift).coerceAtMost(maxBackoffMs)
    }
}
