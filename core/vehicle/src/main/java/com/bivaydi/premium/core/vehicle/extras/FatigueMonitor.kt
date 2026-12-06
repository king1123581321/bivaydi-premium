package com.bivaydi.premium.core.vehicle.extras

/**
 * Sürücü yorgunluğu hatırlatıcısı (saf; birim test edilir). Yalnız GPS hızından:
 *  - hız > [movingKmh] olan ardışık örnekler arası süre "sürüş" sayılır (duraklar sayılmaz),
 *  - [resetPauseMs]'den (5 dk) kısa duraklar sayacı SIFIRLAMAZ, daha uzun bir mola sıfırlar,
 *  - sürüş [firstReminderMs]'e (2 sa) ulaşınca bir kez, sonra her [repeatMs]'de (30 dk) bir hatırlatır.
 * Araca hiçbir şey yazılmaz; yalnız ekran kartı + sesli öneri.
 */
class FatigueMonitor(
    private val firstReminderMs: Long = 2 * HOUR_MS,
    private val repeatMs: Long = 30 * MINUTE_MS,
    private val resetPauseMs: Long = 5 * MINUTE_MS,
    private val movingKmh: Float = 10f,
    /** Bundan uzun örnek aralığı (GPS kesintisi) sürüş süresine eklenmez. */
    private val maxStepMs: Long = 15_000L,
) {
    /** Kesintisiz (molasız) sürüş süresi, ms. */
    var drivingMs: Long = 0L
        private set

    private var lastSampleMs: Long? = null
    private var lastMovingMs: Long? = null
    private var wasMoving = false
    private var nextReminderAtMs = firstReminderMs

    fun reset() {
        drivingMs = 0L
        lastSampleMs = null
        lastMovingMs = null
        wasMoving = false
        nextReminderAtMs = firstReminderMs
    }

    /**
     * Bir hız örneği (GPS taze değilse çağıran 0 verir).
     * @return hatırlatma zamanı geldiyse o anki kesintisiz sürüş süresi (ms), yoksa null.
     */
    fun onSample(nowMs: Long, speedKmh: Float): Long? {
        val lm = lastMovingMs
        if (lm != null && nowMs - lm >= resetPauseMs) reset()
        val moving = speedKmh.isFinite() && speedKmh > movingKmh
        if (moving) {
            val prev = lastSampleMs
            if (wasMoving && prev != null) {
                val dt = nowMs - prev
                if (dt in 1..maxStepMs) drivingMs += dt
            }
            lastMovingMs = nowMs
        }
        wasMoving = moving
        lastSampleMs = nowMs
        if (drivingMs >= nextReminderAtMs) {
            while (drivingMs >= nextReminderAtMs) nextReminderAtMs += repeatMs
            return drivingMs
        }
        return null
    }

    /** Ekranda gösterilecek kesintisiz sürüş süresi; uzun moladan sonra 0. */
    fun currentDrivingMs(nowMs: Long): Long {
        val lm = lastMovingMs ?: return 0L
        return if (nowMs - lm >= resetPauseMs) 0L else drivingMs
    }

    companion object {
        const val MINUTE_MS = 60_000L
        const val HOUR_MS = 60 * MINUTE_MS
    }
}

/** Yorgunluk kartı / sesli öneri metinleri (saf). */
object FatigueText {
    /** "2 saat", "2 saat 30 dakika", "45 dakika". */
    fun duration(ms: Long): String {
        val totalMin = (ms / FatigueMonitor.MINUTE_MS).coerceAtLeast(0)
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0L -> "$m dakika"
            m == 0L -> "$h saat"
            else -> "$h saat $m dakika"
        }
    }

    /** Yarım saatlik dilimlere yuvarlanmış süre ekli hâliyle: "2 saattir", "2 saat 30 dakikadır". */
    fun durationSince(ms: Long): String {
        val halfHours = (ms / (30 * FatigueMonitor.MINUTE_MS)).coerceAtLeast(1)
        val h = halfHours / 2
        val half = halfHours % 2 == 1L
        return when {
            h == 0L -> "30 dakikadır"
            half -> "$h saat 30 dakikadır"
            else -> "$h saattir"
        }
    }

    fun speech(ms: Long): String =
        "${durationSince(ms)} mola vermeden sürüyorsunuz. Uygun bir yerde kısa bir mola vermenizi öneririm."
}
