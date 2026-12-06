package com.bivaydi.premium.core.vehicle.extras

import com.bivaydi.premium.core.vehicle.model.Gear
import java.security.MessageDigest
import java.security.SecureRandom

/** Kokpit modları. Hepsi YALNIZ bu uygulamanın içinde çalışır; araca hiçbir komut gönderilmez. */
enum class CockpitMode(val label: String) {
    NORMAL("Normal"),
    VALET("Vale"),
    CAR_WASH("Oto Yıkama"),
    REST("Mola"),
}

/** Vale PIN'i: 4 rakam, SHA-256(tuz ‖ PIN), tuz 16 rastgele bayt (saf; birim test edilir). */
object PinHasher {
    const val LENGTH = 4

    fun isValidPin(pin: String): Boolean = pin.length == LENGTH && pin.all { it in '0'..'9' }

    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun hash(pin: String, salt: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        md.update(pin.toByteArray(Charsets.UTF_8))
        return md.digest().toHex()
    }

    /** Sabit süreli karşılaştırma. */
    fun matches(pin: String, salt: ByteArray, expectedHex: String): Boolean {
        if (!isValidPin(pin) || expectedHex.isBlank()) return false
        return MessageDigest.isEqual(hash(pin, salt).toByteArray(), expectedHex.lowercase().toByteArray())
    }

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        return runCatching { ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()
    }
}

/** Yanlış PIN denemesi sınırı: [maxAttempts] yanlıştan sonra [lockoutMs] bekleme (saf). */
class PinAttemptLimiter(private val maxAttempts: Int = 5, private val lockoutMs: Long = 30_000L) {
    private var failures = 0
    private var lockedUntilMs = 0L

    fun remainingLockMs(nowMs: Long): Long = (lockedUntilMs - nowMs).coerceAtLeast(0L)
    fun canTry(nowMs: Long): Boolean = remainingLockMs(nowMs) == 0L
    val attemptsLeft: Int get() = (maxAttempts - failures).coerceAtLeast(0)

    fun onResult(ok: Boolean, nowMs: Long) {
        if (ok) { failures = 0; lockedUntilMs = 0L; return }
        failures++
        if (failures >= maxAttempts) {
            failures = 0
            lockedUntilMs = nowMs + lockoutMs
        }
    }
}

sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val attemptsLeft: Int) : PinResult
    data class Locked(val remainingMs: Long) : PinResult
    data object NoPin : PinResult
}

/** Mola oturumu: başlangıçtaki GERÇEK batarya/menzil (DEMO'da null) ve vites. */
data class RestSession(
    val startedAtMs: Long,
    val startSocPercent: Float?,
    val startRangeKm: Float?,
    val startGear: Gear?,
)

/** Oto Yıkama oturumu: Nöbetçi açıktıysa bitişte yeniden açılır. */
data class CarWashSession(val startedAtMs: Long, val sentryWasArmed: Boolean)

/** Mola modu hesapları (saf). */
object RestRules {
    data class Drain(val socDelta: Float?, val rangeDeltaKm: Float?)

    /** Başlangıçtan bu yana değişim (negatif = harcandı); iki uç da gerçekse. */
    fun drain(session: RestSession, nowSoc: Float?, nowRangeKm: Float?): Drain = Drain(
        socDelta = if (session.startSocPercent != null && nowSoc != null) nowSoc - session.startSocPercent else null,
        rangeDeltaKm = if (session.startRangeKm != null && nowRangeKm != null) nowRangeKm - session.startRangeKm else null,
    )

    /**
     * Vites değişince mola biter — yalnız vites verisi varsa (DEMO / bilinmiyor → asla).
     * Başlangıç vitesi bilinmiyorsa yalnız D/R'ye geçiş bitirir.
     */
    fun shouldEnd(startGear: Gear?, currentGear: Gear?): Boolean {
        val cur = currentGear?.takeIf { it != Gear.UNKNOWN } ?: return false
        val start = startGear?.takeIf { it != Gear.UNKNOWN }
        return if (start != null) cur != start else cur == Gear.D || cur == Gear.R
    }

    /** Mola yalnız dururken başlar. */
    fun canStart(speedKmh: Float): Boolean =
        com.bivaydi.premium.core.vehicle.SafetyOverride.allLocksOff || !speedKmh.isFinite() || speedKmh < 5f

    fun elapsedText(ms: Long): String {
        val min = (ms / 60_000L).coerceAtLeast(0)
        return if (min < 60) "$min dk" else "${min / 60} sa ${min % 60} dk"
    }
}

/**
 * Eve varış algılayıcı (saf): kayıtlı Ev'e [arriveM] (300 m) içine girince BİR KEZ true; yeniden kurulması için
 * önce [rearmM] (600 m) dışına çıkılmalı. Uygulama evde açılınca tetiklenmez (önce uzaklaşmak gerekir).
 */
class HomeArrivalDetector(private val arriveM: Double = 300.0, private val rearmM: Double = 600.0) {
    var armed = false
        private set

    fun onDistance(distanceM: Double): Boolean {
        if (!distanceM.isFinite()) return false
        if (distanceM > rearmM) { armed = true; return false }
        if (armed && distanceM <= arriveM) { armed = false; return true }
        return false
    }
}
