package com.bivaydi.premium.core.vehicle.settings

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Kullanıcının birim tercihleri (Widget ana ekranı ve isteyen her ekran). Saklama: AppSettings `units` dizgesi,
 * biçim "km,c,kw,bar,24" ([encode]/[decode]); bozuk ya da eksik alan varsayılana düşer.
 * Tüm iç değerler SI/araç birimlerinde tutulur (km, km/s, °C, kW, kPa); yalnız gösterimde çevrilir.
 */
data class UnitPrefs(
    val distance: DistanceUnit = DistanceUnit.KM,
    val temperature: TempUnit = TempUnit.C,
    val power: PowerUnit = PowerUnit.KW,
    val pressure: PressureUnit = PressureUnit.BAR,
    val clock: ClockFormat = ClockFormat.H24,
) {
    fun encode(): String = listOf(distance.id, temperature.id, power.id, pressure.id, clock.id).joinToString(",")

    companion object {
        val Default = UnitPrefs()

        fun decode(raw: String?): UnitPrefs {
            val parts = raw.orEmpty().split(',').map { it.trim().lowercase(Locale.ROOT) }
            fun at(i: Int) = parts.getOrNull(i)
            return UnitPrefs(
                distance = DistanceUnit.entries.firstOrNull { it.id == at(0) } ?: DistanceUnit.KM,
                temperature = TempUnit.entries.firstOrNull { it.id == at(1) } ?: TempUnit.C,
                power = PowerUnit.entries.firstOrNull { it.id == at(2) } ?: PowerUnit.KW,
                pressure = PressureUnit.entries.firstOrNull { it.id == at(3) } ?: PressureUnit.BAR,
                clock = ClockFormat.entries.firstOrNull { it.id == at(4) } ?: ClockFormat.H24,
            )
        }
    }
}

enum class DistanceUnit(val id: String, val title: String) { KM("km", "km"), MI("mi", "mil") }
enum class TempUnit(val id: String, val title: String) { C("c", "°C"), F("f", "°F") }
enum class PowerUnit(val id: String, val title: String) { KW("kw", "kW"), HP("hp", "hp") }
enum class PressureUnit(val id: String, val title: String) { BAR("bar", "bar"), PSI("psi", "psi") }
enum class ClockFormat(val id: String, val title: String) { H24("24", "24 saat"), H12("12", "12 saat") }

/** Gösterime hazır değer + birim etiketi (değer ve birim ayrı çizilir: dev rakam, küçük birim). */
data class UnitValue(val value: String, val unit: String) {
    override fun toString(): String = if (unit.isEmpty()) value else "$value $unit"
}

/** Tek birim yardımcısı: dönüşümler saf ve test edilir; biçim Türkçe (ondalık virgül). */
object Units {
    const val KM_PER_MI = 1.609344
    const val KW_PER_HP = 0.745699872
    const val KPA_PER_PSI = 6.894757

    private val TR = Locale("tr", "TR")

    fun kmToMi(km: Double): Double = km / KM_PER_MI
    fun cToF(c: Double): Double = c * 9.0 / 5.0 + 32.0
    fun kwToHp(kw: Double): Double = kw / KW_PER_HP
    fun kpaToBar(kpa: Double): Double = kpa / 100.0
    fun kpaToPsi(kpa: Double): Double = kpa / KPA_PER_PSI

    private fun one(v: Double): String = String.format(TR, "%.1f", v)

    /** Hız (iç birim km/s). */
    fun speed(kmh: Double, u: UnitPrefs): UnitValue = when (u.distance) {
        DistanceUnit.KM -> UnitValue("${kmh.coerceAtLeast(0.0).roundToInt()}", "km/s")
        DistanceUnit.MI -> UnitValue("${kmToMi(kmh).coerceAtLeast(0.0).roundToInt()}", "mph")
    }

    /** Mesafe (iç birim km); 100'ün altında bir ondalık. */
    fun distance(km: Double, u: UnitPrefs): UnitValue {
        val v = if (u.distance == DistanceUnit.MI) kmToMi(km) else km
        val text = if (kotlin.math.abs(v) < 100) one(v) else "${v.roundToInt()}"
        return UnitValue(text, u.distance.title)
    }

    /** Menzil gibi tam sayı mesafe. */
    fun wholeDistance(km: Double, u: UnitPrefs): UnitValue {
        val v = if (u.distance == DistanceUnit.MI) kmToMi(km) else km
        return UnitValue("${v.roundToInt()}", u.distance.title)
    }

    /** Navigasyon mesafesi (iç birim metre): metrik "350 m"/"1,2 km", emperyal "0,2 mi"/"500 ft". */
    fun shortDistance(meters: Int, u: UnitPrefs): UnitValue = when (u.distance) {
        DistanceUnit.KM ->
            if (meters >= 1000) UnitValue(one(meters / 1000.0), "km") else UnitValue("${(meters + 5) / 10 * 10}", "m")
        DistanceUnit.MI -> {
            val mi = meters / 1000.0 / KM_PER_MI
            if (mi >= 0.1) UnitValue(one(mi), "mi") else UnitValue("${((meters * 3.28084) / 10).roundToInt() * 10}", "ft")
        }
    }

    /** Sıcaklık (iç birim °C); birim "°" ile değere yapışık gösterilir. */
    fun temperature(c: Double, u: UnitPrefs): String = when (u.temperature) {
        TempUnit.C -> "${c.roundToInt()}°"
        TempUnit.F -> "${cToF(c).roundToInt()}°"
    }

    /** Güç (iç birim kW; − = rejen/şarj). */
    fun power(kw: Double, u: UnitPrefs): UnitValue = when (u.power) {
        PowerUnit.KW -> UnitValue("${kw.roundToInt()}", "kW")
        PowerUnit.HP -> UnitValue("${kwToHp(kw).roundToInt()}", "hp")
    }

    /** Lastik basıncı (iç birim kPa). */
    fun pressure(kpa: Double, u: UnitPrefs): UnitValue = when (u.pressure) {
        PressureUnit.BAR -> UnitValue(one(kpaToBar(kpa)), "bar")
        PressureUnit.PSI -> UnitValue("${kpaToPsi(kpa).roundToInt()}", "psi")
    }

    /** Ortalama tüketim (iç birim kWh/km) → kWh/100 km ya da kWh/100 mi. */
    fun consumption(kwhPerKm: Double, u: UnitPrefs): UnitValue = when (u.distance) {
        DistanceUnit.KM -> UnitValue(one(kwhPerKm * 100.0), "kWh/100 km")
        DistanceUnit.MI -> UnitValue(one(kwhPerKm * KM_PER_MI * 100.0), "kWh/100 mi")
    }

    /** Saat deseni (SimpleDateFormat). 12 saatte AM/PM yerine Türkçe "ÖÖ/ÖS" sistem yereline bırakılır. */
    fun clockPattern(u: UnitPrefs): String = if (u.clock == ClockFormat.H12) "h:mm" else "HH:mm"

    /** Saat dizgesi (saf; test için): 0–23 saat, 0–59 dakika. */
    fun clock(hour: Int, minute: Int, u: UnitPrefs): String {
        val mm = minute.toString().padStart(2, '0')
        return if (u.clock == ClockFormat.H12) {
            val h = ((hour + 11) % 12) + 1
            "$h:$mm"
        } else "${hour.toString().padStart(2, '0')}:$mm"
    }
}
