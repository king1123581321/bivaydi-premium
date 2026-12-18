package com.bivaydi.premium.core.vehicle.control

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState

/** Komutun kaynağı. */
enum class ComfortOrigin(val label: String) {
    /** Kullanıcı dokunuşu. */
    USER("Dokunuş"),
    /** Kullanıcı dokunuşu + ikinci onay (kilit açma). */
    USER_CONFIRMED("Dokunuş (onaylı)"),
    /** Kullanıcının kendi kurduğu otomasyon. */
    AUTOMATION("Otomasyon"),
    /**
     * Eşleşmiş telefondan sahibin dokunuşu (telefon uygulaması, P2P veri kanalı). Yalnız [ComfortControlPolicy.REMOTE_ALLOWED]
     * (klima aç/kapa, sıcaklık, A/C); kilit, cam, sunroof, bagaj, ışık uzaktan HİÇ gönderilmez.
     */
    REMOTE("Telefon (uzak)"),
}

/**
 * Politikanın gördüğü araç durumu. Yalnız DOĞRULANMIŞ değerler: bilinmeyen = null (asla "P" ya da "0 km/s" varsayılmaz).
 */
data class ComfortVehicleContext(val gear: Gear?, val speedKmh: Float?) {
    val stationary: Boolean get() = speedKmh != null && speedKmh < ComfortControlPolicy.STATIONARY_KMH
    val inPark: Boolean get() = gear == Gear.P

    companion object {
        val Unknown = ComfortVehicleContext(null, null)

        /**
         * Vites: demo (MOCK) kaynakta yalnız CarPropertyManager'dan gerçekten okunduysa. Hız: taze GPS (< 5 sn) ya da
         * doğrulanmış OEM hızı; ikisi de yoksa null (VehicleState.displaySpeedKmh'in 0 yedeği burada KULLANILMAZ).
         */
        fun from(state: VehicleState): ComfortVehicleContext {
            val snap = state.snapshot
            val gearTrusted = !state.isDemo || CarPropertyField.GEAR in snap.carPropertyFields
            val gear = snap.gear.takeIf { gearTrusted && it != Gear.UNKNOWN }
            val gpsSpeed = state.gps?.takeIf { (state.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000 }?.speedKmh?.takeIf { it.isFinite() }
            val oemTrusted = !state.isDemo || CarPropertyField.SPEED in snap.carPropertyFields
            val oemSpeed = snap.oemSpeedKmh?.takeIf { oemTrusted && it.isFinite() }
            return ComfortVehicleContext(gear, gpsSpeed ?: oemSpeed)
        }
    }
}

sealed interface ComfortDecision {
    object Allow : ComfortDecision { override fun toString() = "Allow" }
    data class Deny(val reason: String) : ComfortDecision
}

/**
 * Konfor komutlarının kapısı (saf; birim testli). Kurallar (CLAUDE.md 2026-12-14):
 *  1. Ana anahtar ("Araç konfor kontrolleri (deneysel)") kapalıysa hiçbir komut gitmez.
 *  2. Cam / sunroof / perde / bagaj: yalnız doğrulanmış P + duruş (hız bilinmiyorsa RED).
 *  3. Kilit AÇMA: her kaynakta P + duruş; dokunuşta ikinci onay ([ComfortOrigin.USER_CONFIRMED]);
 *     otomasyonda ayrıca Ayarlar'daki "Kilit açma otomasyonu" ek onayı. (Kontak durumu doğrulanmış bir kaynaktan
 *     okunamıyor; bu yüzden "duruş" koşulu kullanılır.)
 *  4. Otomasyonla KİLİTLEME: P + duruş (sürüş sırasında otomasyon kapıları kilitlemez/oynatmaz).
 *  5. İç ışığı AÇMA: hız biliniyorsa ≤ [INTERIOR_LIGHT_MAX_KMH] (gece sürüşte tavan lambası görüşü bozar).
 *  6. Uzak (telefon) kaynak: yalnız [REMOTE_ALLOWED]; ana anahtar kuralı aynen geçerli (kapalıysa uzaktan da yok).
 *  7. Sıklık sınırı: [windowMs] içinde en çok [maxPerWindow] komut; gövde komutları (cam/sunroof/perde/bagaj/kilit)
 *     aynı özellikte en az [bodyGapMs] arayla.
 * "Tüm sürüş kilitlerini kaldır" (SafetyOverride) bu kuralları ETKİLEMEZ: CLAUDE.md'de ayrı koşullar olarak yazılıdır.
 */
class ComfortControlPolicy(
    private val maxPerWindow: Int = 10,
    private val windowMs: Long = 5_000L,
    private val bodyGapMs: Long = 3_000L,
) {
    private val history = ArrayDeque<Pair<Long, ComfortFeature>>()

    /** Kuralları uygular; izin verilirse komutu sıklık geçmişine yazar. */
    @Synchronized
    fun checkAndRecord(
        cmd: ComfortCommand,
        origin: ComfortOrigin,
        masterOn: Boolean,
        unlockAutomationAllowed: Boolean,
        v: ComfortVehicleContext,
        nowMs: Long,
    ): ComfortDecision {
        val d = rules(cmd, origin, masterOn, unlockAutomationAllowed, v)
        if (d is ComfortDecision.Deny) return d
        val r = rate(cmd.feature, nowMs)
        if (r is ComfortDecision.Deny) return r
        history.addLast(nowMs to cmd.feature)
        return ComfortDecision.Allow
    }

    @Synchronized
    fun reset() = history.clear()

    private fun rate(f: ComfortFeature, nowMs: Long): ComfortDecision {
        while (history.isNotEmpty() && nowMs - history.first().first >= windowMs) history.removeFirst()
        if (history.size >= maxPerWindow) return ComfortDecision.Deny("Çok sık komut; birkaç saniye bekleyin")
        if (f in BODY) {
            val last = history.lastOrNull { it.second == f }
            if (last != null && nowMs - last.first < bodyGapMs) return ComfortDecision.Deny("${f.label}: komutlar arasında en az ${bodyGapMs / 1000} sn")
        }
        return ComfortDecision.Allow
    }

    companion object {
        const val STATIONARY_KMH = 1.0f
        const val INTERIOR_LIGHT_MAX_KMH = 10f
        /** Cam/sunroof/perde: aracın kendi düğmeleri gibi her zaman (sahibin kararı 2026-12-18). */
        val ANYTIME_BODY: Set<ComfortFeature> = setOf(ComfortFeature.WINDOWS, ComfortFeature.SUNROOF, ComfortFeature.SUNSHADE)
        /** Bagaj: yalnız araç dururken (vites P ya da D; hareket hâlinde bagaj açılmaz). */
        val PARK_ONLY: Set<ComfortFeature> = setOf(ComfortFeature.TRUNK)
        val BODY: Set<ComfortFeature> = ANYTIME_BODY + PARK_ONLY + ComfortFeature.DOOR_LOCK
        /** Telefondan (uzak) kabul edilen tek konfor özellikleri. */
        val REMOTE_ALLOWED: Set<ComfortFeature> = setOf(ComfortFeature.CLIMATE_POWER, ComfortFeature.CLIMATE_TEMP, ComfortFeature.AC)

        const val MASTER_OFF = "Araç konfor kontrolleri kapalı (Ayarlar → Araç konfor kontrolleri)"

        /** Bagaj için: vites P ya da D ve doğrulanmış duruş. */
        private fun stillProblem(v: ComfortVehicleContext): String? = when {
            v.gear == null -> "vites doğrulanamıyor"
            !(v.inPark || v.gear == Gear.D) -> "vites P ya da D değil"
            v.speedKmh == null -> "hız doğrulanamıyor"
            !v.stationary -> "araç hareket ediyor"
            else -> null
        }

        private fun parkProblem(v: ComfortVehicleContext): String? = when {
            v.gear == null -> "vites doğrulanamıyor"
            !v.inPark -> "vites P değil"
            v.speedKmh == null -> "hız doğrulanamıyor"
            !v.stationary -> "araç hareket ediyor"
            else -> null
        }

        /** Sıklık sınırı hariç tüm kurallar (saf). */
        fun rules(
            cmd: ComfortCommand,
            origin: ComfortOrigin,
            masterOn: Boolean,
            unlockAutomationAllowed: Boolean,
            v: ComfortVehicleContext,
        ): ComfortDecision {
            if (!masterOn) return ComfortDecision.Deny(MASTER_OFF)
            if (origin == ComfortOrigin.REMOTE && cmd.feature !in REMOTE_ALLOWED) {
                return ComfortDecision.Deny("${cmd.feature.label} telefondan gönderilemez (uzaktan yalnız klima)")
            }
            if (cmd.feature in PARK_ONLY) {
                stillProblem(v)?.let { return ComfortDecision.Deny("${cmd.feature.label} yalnız araç dururken (P ya da D) ($it)") }
            }
            if (cmd is ComfortCommand.DoorLock) {
                if (!cmd.lock) {
                    if (origin == ComfortOrigin.USER) return ComfortDecision.Deny("Kilit açma ikinci onay ister")
                    if (origin == ComfortOrigin.AUTOMATION && !unlockAutomationAllowed) {
                        return ComfortDecision.Deny("Kilit açma otomasyonu Ayarlar'da ayrıca onaylanmadı")
                    }
                    parkProblem(v)?.let { return ComfortDecision.Deny("Kilit yalnız P'de ve araç dururken açılır ($it)") }
                } else if (origin == ComfortOrigin.AUTOMATION) {
                    parkProblem(v)?.let { return ComfortDecision.Deny("Otomasyonla kilitleme yalnız P'de ve araç dururken ($it)") }
                }
            }
            if (cmd is ComfortCommand.InteriorLight && cmd.on) {
                val s = v.speedKmh
                if (s != null && s > INTERIOR_LIGHT_MAX_KMH) {
                    return ComfortDecision.Deny("İç ışık sürüşte açılmaz (${INTERIOR_LIGHT_MAX_KMH.toInt()} km/s üstü)")
                }
            }
            if (cmd is ComfortCommand.AmbientLight && cmd.rgb == null && cmd.brightnessPct == null) {
                return ComfortDecision.Deny("Ortam ışığı: renk ya da parlaklık gerekli")
            }
            return ComfortDecision.Allow
        }
    }
}
