package com.bivaydi.premium.core.vehicle.extras

import android.content.Context
import com.bivaydi.premium.core.vehicle.extras.PinHasher.toHex
import com.bivaydi.premium.core.vehicle.model.Gear
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Kokpit modlarının durumu. YALNIZ UYGULAMA İÇİ: hiçbir mod araca komut göndermez (ayna, sensör, silecek,
 * vites… kullanıcı aracın kendi menüsünden yapar).
 *  - Vale: kalıcı bayrak (yeniden açılışta da sürer); kapatmak 4 haneli PIN ister.
 *  - Oto Yıkama / Mola: geçici oturum (uygulama kapanırsa biter).
 * PIN yalnız SHA-256(tuz ‖ PIN) olarak saklanır.
 */
class CockpitModes(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_modes", Context.MODE_PRIVATE)
    private val limiter = PinAttemptLimiter()

    private val _valet = MutableStateFlow(prefs.getBoolean(KEY_VALET, false) && hasPin())
    val valet: StateFlow<Boolean> = _valet.asStateFlow()

    private val _carWash = MutableStateFlow<CarWashSession?>(null)
    val carWash: StateFlow<CarWashSession?> = _carWash.asStateFlow()

    private val _rest = MutableStateFlow<RestSession?>(null)
    val rest: StateFlow<RestSession?> = _rest.asStateFlow()

    fun current(): CockpitMode = when {
        _carWash.value != null -> CockpitMode.CAR_WASH
        _rest.value != null -> CockpitMode.REST
        _valet.value -> CockpitMode.VALET
        else -> CockpitMode.NORMAL
    }

    // ---- PIN ----
    fun hasPin(): Boolean = !prefs.getString(KEY_HASH, null).isNullOrBlank() && !prefs.getString(KEY_SALT, null).isNullOrBlank()

    /** Yeni PIN (yalnız 4 rakam). Eski PIN'i değiştirmek için önce [verifyPin] gerekir (UI sağlar). */
    fun setPin(pin: String): Boolean {
        if (!PinHasher.isValidPin(pin)) return false
        val salt = PinHasher.newSalt()
        prefs.edit().putString(KEY_SALT, salt.toHex()).putString(KEY_HASH, PinHasher.hash(pin, salt)).apply()
        return true
    }

    fun verifyPin(pin: String, nowMs: Long = System.currentTimeMillis()): PinResult {
        if (!hasPin()) return PinResult.NoPin
        if (!limiter.canTry(nowMs)) return PinResult.Locked(limiter.remainingLockMs(nowMs))
        val salt = PinHasher.hexToBytes(prefs.getString(KEY_SALT, "") ?: "") ?: return PinResult.NoPin
        val ok = PinHasher.matches(pin, salt, prefs.getString(KEY_HASH, "") ?: "")
        limiter.onResult(ok, nowMs)
        return when {
            ok -> PinResult.Ok
            !limiter.canTry(nowMs) -> PinResult.Locked(limiter.remainingLockMs(nowMs))
            else -> PinResult.Wrong(limiter.attemptsLeft)
        }
    }

    // ---- Vale ----
    /** PIN belirlenmişse Vale'yi açar. */
    fun enableValet(): Boolean {
        if (!hasPin()) return false
        prefs.edit().putBoolean(KEY_VALET, true).apply()
        _valet.value = true
        return true
    }

    /** Doğru PIN ile Vale'yi kapatır. */
    fun disableValet(pin: String, nowMs: Long = System.currentTimeMillis()): PinResult {
        val r = verifyPin(pin, nowMs)
        if (r == PinResult.Ok) {
            prefs.edit().putBoolean(KEY_VALET, false).apply()
            _valet.value = false
        }
        return r
    }

    // ---- Oto Yıkama ----
    fun startCarWash(sentryArmed: Boolean, nowMs: Long = System.currentTimeMillis()) {
        _rest.value = null
        _carWash.value = CarWashSession(nowMs, sentryArmed)
    }

    /** Oturumu bitirir; Nöbetçi'nin yeniden açılıp açılmayacağına karar vermek için oturumu döndürür. */
    fun finishCarWash(): CarWashSession? = _carWash.value.also { _carWash.value = null }

    // ---- Mola ----
    fun startRest(socPercent: Float?, rangeKm: Float?, gear: Gear?, nowMs: Long = System.currentTimeMillis()) {
        _carWash.value = null
        _rest.value = RestSession(nowMs, socPercent, rangeKm, gear?.takeIf { it != Gear.UNKNOWN })
    }

    fun finishRest() { _rest.value = null }

    private companion object {
        const val KEY_VALET = "valet_on"
        const val KEY_SALT = "valet_pin_salt"
        const val KEY_HASH = "valet_pin_sha256"
    }
}
