package com.bivaydi.premium.link

import com.bivaydi.premium.core.vehicle.model.Tire
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.roundToInt

/** Konfor (klima) özeti: araç uygulamasının ana anahtarı ve arka ucun yazabildikleri. */
data class ClimateInfo(
    val enabled: Boolean,
    val reason: String,
    val canPower: Boolean = false,
    val canTemp: Boolean = false,
    val canAc: Boolean = false,
    val power: Boolean? = null,
    val setTempC: Float? = null,
    val ac: Boolean? = null,
    val cabinC: Float? = null,
)

data class StatusExtras(
    val sentryArmed: Boolean,
    val sentryText: String,
    val climate: ClimateInfo,
)

/**
 * Telefona giden durum yükü (saf; birim testli). CLAUDE.md: doğrulanmamış OEM verisi (SoC, menzil, TPMS, kapı/kilit,
 * dış sıcaklık) demo kaynakta (isDemo) GÖNDERİLMEZ — telefon "veri yok" gösterir. Konum aracın kendi GPS'idir (demo değil).
 */
object PhoneStatusBuilder {
    fun build(v: VehicleState, x: StatusExtras, nowMs: Long): Map<String, Any?> {
        val s = v.snapshot
        val real = !v.isDemo
        val soc = s.socPercent
        val battery = if (real && soc != null) mapOf("soc" to r1(soc), "rangeKm" to s.rangeKm?.let { r1(it) }) else null
        val tires = if (real) s.tires?.let { t ->
            mapOf("fl" to tire(t.frontLeft), "fr" to tire(t.frontRight), "rl" to tire(t.rearLeft), "rr" to tire(t.rearRight))
        } else null
        val doors = if (real) s.doors?.takeIf { it.hasAny }?.let { d ->
            mapOf("fl" to d.frontLeft, "fr" to d.frontRight, "rl" to d.rearLeft, "rr" to d.rearRight, "trunk" to d.trunk, "hood" to d.hood, "anyOpen" to d.anyOpen)
        } else null
        val gps = v.gps?.let { g -> mapOf("lat" to g.latitude, "lon" to g.longitude, "accuracyM" to g.accuracyM.roundToInt(), "at" to g.timeMs) }
        val c = x.climate
        return mapOf(
            "updatedAt" to nowMs,
            "demo" to v.isDemo,
            "source" to s.source.name,
            "battery" to battery,
            "gear" to (if (real) s.gear.name else null),
            "locked" to (if (real) s.locked else null),
            "doors" to doors,
            "tires" to tires,
            "temps" to mapOf("inside" to c.cabinC?.let { r1(it) }, "outside" to (if (real) s.outsideTempC?.let { r1(it) } else null)),
            "location" to gps,
            "sentry" to mapOf("armed" to x.sentryArmed, "text" to x.sentryText),
            "climate" to mapOf(
                "enabled" to c.enabled, "reason" to c.reason, "canPower" to c.canPower, "canTemp" to c.canTemp, "canAc" to c.canAc,
                "power" to c.power, "setTempC" to c.setTempC, "ac" to c.ac, "cabinC" to c.cabinC?.let { r1(it) },
            ),
        )
    }

    private fun tire(t: Tire): Map<String, Any?> =
        mapOf("bar" to r1(t.pressureBar), "c" to t.temperatureC?.let { r1(it) }, "low" to t.isLow)

    private fun r1(f: Float): Double = (f * 10f).roundToInt() / 10.0
}
