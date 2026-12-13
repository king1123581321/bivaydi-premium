package com.bivaydi.premium.feature.launcher.studio

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Kadran tasarımlarının gördüğü veri (saf; birim testli). Doğrulanmamış OEM alanları (soc, menzil, güç, vites)
 * gerçek araçta `isDemo` iken null'dır → ekranda "—". Atölye önizlemesindeki örnek sürüş [sample] = true taşır ve
 * tasarımın uyarı alanında "ÖRNEK VERİ" yazar; gerçek göstergede örnek veri hiç kullanılmaz.
 */
data class KadranData(
    val speedKmh: Float,
    val socPercent: Float? = null,
    val rangeKm: Float? = null,
    val powerKw: Float? = null,
    /** null = bilinmiyor/doğrulanmamış. */
    val gear: Gear? = null,
    val headingDeg: Float? = null,
    val altitudeM: Double? = null,
    val next: HudInstruction? = null,
    val then: HudInstruction? = null,
    val eta: String? = null,
    val remainingKm: Double? = null,
    val remainingMin: Int? = null,
    val speedLimit: Int? = null,
    val cameraAheadM: Int? = null,
    val charging: Boolean = false,
    val clock: String = "",
    val date: String = "",
    /** Atölye önizlemesinin örnek sürüşü. */
    val sample: Boolean = false,
    /** Gerçek araç verisi doğrulanmamış (DEMO kaynak). */
    val demo: Boolean = false,
) {
    val navActive: Boolean get() = next != null || eta != null
    val overLimit: Boolean get() = speedLimit != null && speedKmh > speedLimit * 1.05f
    val lowBattery: Boolean get() = socPercent != null && socPercent < 20f

    fun visible(conds: List<KWhen>, dark: Boolean): Boolean = conds.all { c ->
        when (c) {
            KWhen.ALWAYS -> true
            KWhen.DAY -> !dark
            KWhen.NIGHT -> dark
            KWhen.NAV -> navActive
            KWhen.NO_NAV -> !navActive
            KWhen.MOVING -> speedKmh > 5f
            KWhen.PARKED -> speedKmh <= 5f
            KWhen.CHARGING -> charging
            KWhen.OVER_LIMIT -> overLimit
            KWhen.LOW_BATTERY -> lowBattery
            KWhen.CAMERA -> cameraAheadM != null
        }
    }

    fun number(b: KBind): Float? = when (b) {
        KBind.SPEED -> speedKmh
        KBind.SOC -> socPercent
        KBind.RANGE -> rangeKm
        KBind.POWER -> powerKw
        KBind.HEADING -> headingDeg
        KBind.ALTITUDE -> altitudeM?.toFloat()
        KBind.NAV_DISTANCE -> next?.distanceMeters?.toFloat()
        KBind.NAV_THEN_DISTANCE -> then?.distanceMeters?.toFloat()
        KBind.NAV_REMAINING_KM -> remainingKm?.toFloat()
        KBind.NAV_REMAINING_MIN -> remainingMin?.toFloat()
        KBind.NAV_LIMIT -> speedLimit?.toFloat()
        KBind.NAV_CAMERA -> cameraAheadM?.toFloat()
        else -> null
    }

    /** Şablon metni için biçimlenmiş değer; yoksa null ("—"). */
    fun text(b: KBind): String? = when (b) {
        KBind.SPEED -> speedKmh.roundToInt().coerceAtLeast(0).toString()
        KBind.SOC -> socPercent?.roundToInt()?.toString()
        KBind.RANGE -> rangeKm?.roundToInt()?.toString()
        KBind.POWER -> powerKw?.roundToInt()?.toString()
        KBind.HEADING -> headingDeg?.roundToInt()?.let { ((it % 360) + 360) % 360 }?.toString()
        KBind.ALTITUDE -> altitudeM?.roundToInt()?.toString()
        KBind.NAV_DISTANCE -> next?.distanceMeters?.toString()
        KBind.NAV_THEN_DISTANCE -> then?.distanceMeters?.toString()
        KBind.NAV_REMAINING_KM -> remainingKm?.let { "%.1f".format(java.util.Locale.US, it).replace('.', ',') }
        KBind.NAV_REMAINING_MIN -> remainingMin?.toString()
        KBind.NAV_LIMIT -> speedLimit?.toString()
        KBind.NAV_CAMERA -> cameraAheadM?.toString()
        KBind.GEAR -> gear?.takeIf { it != Gear.UNKNOWN }?.name
        KBind.CLOCK -> clock.ifEmpty { null }
        KBind.DATE -> date.ifEmpty { null }
        KBind.HEADING_DIR -> headingDeg?.let { compass(it) }
        KBind.NAV_NEXT -> next?.let { summary(it) }
        KBind.NAV_STREET -> next?.street?.ifBlank { null }
        KBind.NAV_MANEUVER -> next?.let { maneuverText(it.maneuver, it.roundaboutExit) }
        KBind.NAV_DISTANCE_TEXT -> next?.let { distance(it.distanceMeters) }
        KBind.NAV_THEN -> then?.let { summary(it) }
        KBind.NAV_ETA -> eta
    }

    companion object {
        /**
         * Gerçek araç verisinden. Doğrulanmamış (DEMO) kaynakta soc/menzil/güç/vites null; hız GPS'ten.
         * Şarj: yalnız doğrulanmış P + eksi güç.
         */
        fun fromVehicle(
            state: VehicleState,
            next: HudInstruction?, then: HudInstruction?,
            eta: String?, remainingKm: Double?, remainingMin: Int?, speedLimit: Int?, cameraAheadM: Int?,
            clock: String, date: String,
        ): KadranData {
            val trusted = !state.isDemo
            val gps = state.gps
            return KadranData(
                speedKmh = state.displaySpeedKmh,
                socPercent = state.snapshot.socPercent?.takeIf { trusted },
                rangeKm = state.snapshot.rangeKm?.takeIf { trusted },
                powerKw = state.snapshot.powerKw?.takeIf { trusted },
                gear = state.snapshot.gear.takeIf { trusted && it != Gear.UNKNOWN },
                headingDeg = gps?.takeIf { it.hasBearing }?.bearing,
                altitudeM = gps?.altitudeM,
                next = next, then = then, eta = eta, remainingKm = remainingKm, remainingMin = remainingMin,
                speedLimit = speedLimit, cameraAheadM = cameraAheadM,
                charging = trusted && state.snapshot.gear == Gear.P && (state.snapshot.powerKw ?: 0f) < -0.5f,
                clock = clock, date = date, sample = false, demo = state.isDemo,
            )
        }

        fun distance(m: Int): String = if (m >= 1000) "%.1f km".format(java.util.Locale.US, m / 1000f).replace('.', ',') else "${(m + 5) / 10 * 10} m"

        fun maneuverText(m: Maneuver, exit: Int?): String = when (m) {
            Maneuver.STRAIGHT -> "Düz devam"
            Maneuver.LEFT -> "Sola dön"
            Maneuver.RIGHT -> "Sağa dön"
            Maneuver.SLIGHT_LEFT -> "Hafif sola"
            Maneuver.SLIGHT_RIGHT -> "Hafif sağa"
            Maneuver.SHARP_LEFT -> "Keskin sola"
            Maneuver.SHARP_RIGHT -> "Keskin sağa"
            Maneuver.UTURN -> "U dönüşü"
            Maneuver.ROUNDABOUT -> if (exit != null && exit in 1..10) "Dönel kavşak, $exit. çıkış" else "Dönel kavşak"
            Maneuver.ARRIVE -> "Varış"
        }

        fun summary(i: HudInstruction): String =
            listOf(distance(i.distanceMeters), maneuverText(i.maneuver, i.roundaboutExit), i.street.trim()).filter { it.isNotEmpty() }.joinToString(" · ")

        fun compass(deg: Float): String {
            val dirs = arrayOf("K", "KD", "D", "GD", "G", "GB", "B", "KB")
            val d = ((deg % 360f) + 360f) % 360f
            return dirs[((d + 22.5f) / 45f).toInt() % 8]
        }
    }
}

/** Atölye önizlemesi için örnek sürüş senaryoları (saf; zamanın fonksiyonu, döngüsel). */
enum class SampleScenario(val title: String, val periodMs: Long) {
    ACCEL("Hızlanma", 16_000),
    TURN("Dönüş", 18_000),
    CHARGE("Şarj", 14_000),
}

object SampleDrive {
    /**
     * [scenario] için [tMs] anındaki örnek veri. Örnek veriler her zaman [KadranData.sample] = true taşır.
     * - Hızlanma: 0 → 130 km/s (6 sn), seyir, frenle rejen (eksi güç), dur.
     * - Dönüş: 50 km/s, 600 m'den sağa dönüşe yaklaşma, ardından 180 m sonra sola; 35 km/s sınır aşımı + kamera.
     * - Şarj: P, -85 kW, batarya %18 → %80, menzil artar.
     */
    fun frame(scenario: SampleScenario, tMs: Long, clock: String = "14:32", date: String = "7 Ara Pzt"): KadranData {
        val t = ((tMs % scenario.periodMs) + scenario.periodMs) % scenario.periodMs / 1000f
        return when (scenario) {
            SampleScenario.ACCEL -> {
                val (speed, power) = when {
                    t < 6f -> 130f * easeOut(t / 6f) to (150f - 70f * t / 6f)
                    t < 10f -> 130f to 28f + 6f * sin(t * 2f)
                    t < 14f -> 130f * (1f - easeIn((t - 10f) / 4f)) to -70f * sin(PI.toFloat() * (t - 10f) / 4f)
                    else -> 0f to 0.4f
                }
                val soc = 64f - t * 0.05f
                KadranData(
                    speedKmh = speed, socPercent = soc, rangeKm = soc * 4.6f, powerKw = power,
                    gear = if (speed < 0.5f && t > 14f) Gear.P else Gear.D, headingDeg = 72f, altitudeM = 118.0,
                    speedLimit = 120, clock = clock, date = date, sample = true,
                )
            }
            SampleScenario.TURN -> {
                // 0-12 sn: ilk dönüşe 600 → 0 m; 12-18 sn: ardından gelen dönüşe 180 → 0 m.
                val first = t < 12f
                val d1 = ((1f - t / 12f) * 600f).roundToInt().coerceAtLeast(0)
                val d2 = ((1f - (t - 12f) / 6f) * 180f).roundToInt().coerceAtLeast(0)
                val speed = if (first) 50f - 22f * easeIn((t / 12f).coerceIn(0f, 1f)) + if (t in 4f..7f) 9f else 0f else 32f
                val heading = if (first) 10f else 10f + 90f * easeOut(((t - 12f) / 1.5f).coerceIn(0f, 1f))
                val next = if (first) HudInstruction(Maneuver.RIGHT, d1, "Cumhuriyet Caddesi")
                    else HudInstruction(Maneuver.LEFT, d2, "Lale Sokak")
                val then = if (first) HudInstruction(Maneuver.LEFT, 180, "Lale Sokak") else HudInstruction(Maneuver.ARRIVE, 420, "Hedef")
                val remaining = (3.2 - t * 0.04).coerceAtLeast(0.2)
                KadranData(
                    speedKmh = speed, socPercent = 46f, rangeKm = 212f, powerKw = if (first && t > 2f) -12f else 14f,
                    gear = Gear.D, headingDeg = heading, altitudeM = 96.0,
                    next = next, then = then, eta = "14:41", remainingKm = remaining, remainingMin = (remaining * 2.8).roundToInt().coerceAtLeast(1),
                    speedLimit = 50, cameraAheadM = if (t in 3f..8f) ((8f - t) * 70f).roundToInt() else null,
                    clock = clock, date = date, sample = true,
                )
            }
            SampleScenario.CHARGE -> {
                val soc = 18f + (80f - 18f) * (t / 14f)
                KadranData(
                    speedKmh = 0f, socPercent = soc, rangeKm = soc * 4.6f,
                    powerKw = -(85f - 30f * (t / 14f)), gear = Gear.P, headingDeg = 180f, altitudeM = 40.0,
                    charging = true, clock = clock, date = date, sample = true,
                )
            }
        }
    }

    private fun easeOut(x: Float) = 1f - (1f - x) * (1f - x)
    private fun easeIn(x: Float) = x * x
}

/** Yay/bar dolgu kesirleri (saf): değer [min, max]'a kırpılır; [zero] dolgunun başladığı değer. */
object KadranGeometry {
    data class Fill(val from: Float, val to: Float, val negative: Boolean)

    fun fill(value: Float?, min: Float, max: Float, zero: Float?): Fill? {
        if (value == null || max <= min) return null
        val z = (zero ?: min).coerceIn(min, max)
        val v = value.coerceIn(min, max)
        val fz = (z - min) / (max - min)
        val fv = (v - min) / (max - min)
        if (abs(fv - fz) < 0.0005f) return null
        return if (fv >= fz) Fill(fz, fv, false) else Fill(fv, fz, true)
    }
}
