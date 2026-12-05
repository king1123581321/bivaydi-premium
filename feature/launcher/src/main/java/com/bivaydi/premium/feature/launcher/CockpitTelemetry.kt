package com.bivaydi.premium.feature.launcher

import com.bivaydi.premium.core.vehicle.hud.AssistLive
import com.bivaydi.premium.core.vehicle.hud.AssistReading
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 7 kadran + 7 Ekran HUD tasarımının (docs/design/cluster-hud-7x7-spec.md) ortak, GERÇEK veri modeli.
 * Spec'teki örnek modelden farkı: Seal U EV'de olmayan/doğrulanmamış değerler (devir, yağ sıcaklığı,
 * G-kuvveti, eğim/yatma) yoktur; doğrulanmamış OEM verisi (vites, güç, batarya, menzil) DEMO iken null'dır.
 * Null her zaman "—" olarak çizilir.
 */
data class CockpitTelemetry(
    /** Gösterilen hız: GPS, yoksa doğrulanmış OEM hızı (bkz. [VehicleState.displaySpeedKmh]). */
    val speedKmh: Float,
    /** OSM hız sınırı (km/s). */
    val speedLimitKmh: Int?,
    /** Vites (OverDrive P/R/N/D); bilinmiyor ya da DEMO ise null. */
    val gear: Gear?,
    /** Batarya gücü (kW; − = rejeneratif/şarj). Yalnız doğrulanmış kaynaktan. */
    val powerKw: Float?,
    val socPercent: Float?,
    val rangeKm: Float?,
    val instruction: HudInstruction?,
    val remainingKm: Double?,
    val eta: String?,
    /** GPS rotası (derece, 0 = kuzey); araç dururken/yön yokken null. */
    val headingDeg: Float?,
    /** GPS rakımı (m, ≈). */
    val altitudeM: Double?,
    /** Kamera tahmini takip aralığı (sn); AR ekranı kapalıysa null. */
    val gapSeconds: Float?,
    /** Kamera tahmini şerit konumu (− sol, + sağ); null = güvenilir değil. */
    val laneOffset: Float?,
    val isDemo: Boolean,
) {
    companion object {
        /** Önizleme/test için boş veri. */
        val Empty = CockpitTelemetry(
            0f, null, null, null, null, null, null, null, null, null, null, null, null, isDemo = false,
        )

        fun from(state: VehicleState, nav: NavSummary, assist: AssistReading?, nowElapsedMs: Long): CockpitTelemetry {
            val demo = state.isDemo
            val s = state.snapshot
            val freshGps = state.gps?.takeIf { (state.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000 }
            val a = AssistLive.fresh(assist, nowElapsedMs)
            return CockpitTelemetry(
                speedKmh = state.displaySpeedKmh.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f,
                speedLimitKmh = nav.speedLimit?.takeIf { it > 0 },
                gear = s.gear.takeIf { !demo && it != Gear.UNKNOWN },
                powerKw = s.powerKw?.takeIf { !demo && it.isFinite() },
                socPercent = s.socPercent?.takeIf { !demo && it.isFinite() }?.coerceIn(0f, 100f),
                rangeKm = s.rangeKm?.takeIf { !demo && it.isFinite() && it >= 0f },
                instruction = nav.instruction,
                remainingKm = nav.remainingKm,
                eta = nav.eta,
                headingDeg = freshGps?.let { CockpitMath.headingOrNull(it.bearing, it.hasBearing, it.speedKmh) },
                altitudeM = freshGps?.altitudeM?.takeIf { it.isFinite() },
                gapSeconds = a?.gapSeconds?.takeIf { it.isFinite() && it >= 0f },
                laneOffset = a?.laneOffsetFraction?.takeIf { it.isFinite() },
                isDemo = demo,
            )
        }
    }
}

/** Görsel durum: renk seçimi Compose dışında (birim test edilir); [cockpitColor] renge çevirir. */
enum class Tone { NORMAL, ALERT, WARNING, REGEN, POWER }

/** Saf yardımcılar (Android/Compose yok). */
object CockpitMath {
    /** Seal U EV için güç ölçeği (±kW). RPM yerine güç oranı kullanılır. */
    const val POWER_SCALE_KW = 150f
    /** Bu menzilin altında turuncu uyarı (km). */
    const val LOW_RANGE_KM = 50f
    /** Bu batarya yüzdesinin altında turuncu uyarı (diğer tasarımlarla aynı eşik). */
    const val LOW_SOC = 20f
    /** Göstergenin üst hız sınırı (yay ölçeği). */
    const val MAX_SPEED_KMH = 200f
    /** GPS yönü bu hızın altında güvenilmez. */
    const val MIN_HEADING_SPEED_KMH = 5f

    /** Güç → −1 (tam rejen) … +1 (tam güç). Veri yoksa null. */
    fun powerRatio(kw: Float?, scaleKw: Float = POWER_SCALE_KW): Float? {
        if (kw == null || !kw.isFinite() || scaleKw <= 0f) return null
        return (kw / scaleKw).coerceIn(-1f, 1f)
    }

    /** Hız yayı oranı 0…1. */
    fun speedRatio(speedKmh: Float, max: Float = MAX_SPEED_KMH): Float =
        if (!speedKmh.isFinite() || max <= 0f) 0f else (speedKmh / max).coerceIn(0f, 1f)

    /** Ekranda görünen (yuvarlanmış) hız sınırı aşıyor mu. Sınır bilinmiyorsa false. */
    fun isOverLimit(speedKmh: Float, limitKmh: Int?): Boolean =
        limitKmh != null && limitKmh > 0 && speedKmh.isFinite() && speedKmh.roundToInt() > limitKmh

    /** Düşük menzil: menzil < 50 km ya da batarya < %20 (biri yeter). Veri yoksa false. */
    fun isLowRange(rangeKm: Float?, socPercent: Float?): Boolean =
        (rangeKm != null && rangeKm < LOW_RANGE_KM) || (socPercent != null && socPercent < LOW_SOC)

    fun speedTone(speedKmh: Float, limitKmh: Int?): Tone = if (isOverLimit(speedKmh, limitKmh)) Tone.ALERT else Tone.NORMAL

    /** Negatif güç (rejen/şarj) yeşil, pozitif güç vurgu rengi, veri yok nötr. */
    fun powerTone(kw: Float?): Tone = when {
        kw == null || !kw.isFinite() -> Tone.NORMAL
        kw < 0f -> Tone.REGEN
        else -> Tone.POWER
    }

    fun rangeTone(rangeKm: Float?, socPercent: Float?): Tone = if (isLowRange(rangeKm, socPercent)) Tone.WARNING else Tone.NORMAL

    /** [count] segmentlik barda yanacak segment sayısı (yalnız pozitif oran). */
    fun litSegments(ratio: Float?, count: Int): Int {
        if (ratio == null || !ratio.isFinite() || count <= 0) return 0
        return (ratio.coerceIn(0f, 1f) * count).roundToInt().coerceIn(0, count)
    }

    fun gearLabel(gear: Gear?): String = if (gear == null || gear == Gear.UNKNOWN) "—" else gear.name

    fun speedText(speedKmh: Float): String = if (!speedKmh.isFinite()) "—" else speedKmh.coerceAtLeast(0f).roundToInt().toString()

    fun kwText(kw: Float?): String = if (kw == null || !kw.isFinite()) "— kW" else "${kw.roundToInt()} kW"

    fun rangeText(rangeKm: Float?): String = if (rangeKm == null) "— km" else "${rangeKm.roundToInt()} km"

    fun socText(soc: Float?): String = if (soc == null) "—%" else "${soc.roundToInt()}%"

    fun gapText(gap: Float?): String = if (gap == null) "— sn" else "%.1f sn".format(gap).replace('.', ',')

    fun altitudeText(m: Double?): String = if (m == null) "— m" else "≈ ${m.roundToInt()} m"

    /** GPS yönü yalnız konumdan geliyorsa ve araç hareket ediyorsa. */
    fun headingOrNull(bearing: Float, hasBearing: Boolean, speedKmh: Float): Float? =
        if (!hasBearing || !bearing.isFinite() || speedKmh < MIN_HEADING_SPEED_KMH) null
        else ((bearing % 360f) + 360f) % 360f

    private val POINTS = listOf("K", "KD", "D", "GD", "G", "GB", "B", "KB")

    /** "KD · 42°" ya da "—". */
    fun headingText(deg: Float?): String {
        if (deg == null || !deg.isFinite()) return "—"
        val d = ((deg % 360f) + 360f) % 360f
        val idx = (((d + 22.5f) / 45f).toInt()) % 8
        return "${POINTS[idx]} · ${d.roundToInt() % 360}°"
    }

    /** Düzgün ölçülmüş mutlak güç oranı (EV Flow / Eko barları için) 0…1. */
    fun absRatio(r: Float?): Float = if (r == null || !r.isFinite()) 0f else abs(r).coerceIn(0f, 1f)
}
