package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.GpsSample
import kotlin.math.cos
import kotlin.math.hypot

/** AR demo karesi: gerçek [NavigationController]'a dokunmadan, sentetik rota/konum/talimat. */
data class ArDemoFrame(
    val gps: GpsSample,
    val route: List<Pair<Double, Double>>,
    val nearestIndex: Int,
    val instruction: HudInstruction,
    val stepIndex: Int,
    val stepLat: Double,
    val stepLon: Double,
    val lanes: List<Lane>,
    val maneuverKey: Long,
    /** Az önce geçilen adım (dönüş sürerken ok onu göstermeye devam eder); yoksa null. */
    val previousStep: RouteStep?,
    val speedMps: Double,
    /** Senaryo başından beri gidilen yol (m). */
    val travelledM: Double,
)

/**
 * AR demo / simülasyon (emülatörde de çalışır): kuzeye düz yol → [approachM] sonra SAĞA dönüş → doğuya
 * [afterM] → hedef; [pauseMs] bekleyip başa döner. [holdDistanceM] verilirse araç dönüşe o kadar kala
 * "dondurulur" (ekran görüntüsü için; hız yine [speedKmh] görünür, böylece akış animasyonu sürer).
 * Saf ve deterministik: aynı [frameAt] girdisi aynı kareyi verir. Ekranda her zaman "AR DEMO" olarak işaretlenir.
 */
class ArDemoScenario(
    val originLat: Double = 41.0082,
    val originLon: Double = 28.9784,
    val speedKmh: Double = 50.0,
    val approachM: Double = 650.0,
    val afterM: Double = 450.0,
    val pauseMs: Long = 3_000L,
    val holdDistanceM: Double? = null,
) {
    private val mPerDegLat = 111_320.0
    private val mPerDegLon = 111_320.0 * cos(Math.toRadians(originLat))
    val speedMps: Double = speedKmh / 3.6
    val totalM: Double = approachM + afterM
    val turnLat: Double = originLat + approachM / mPerDegLat
    val turnLon: Double = originLon
    val endLat: Double = turnLat
    val endLon: Double = originLon + afterM / mPerDegLon

    /** 10 m aralıklı rota: kuzey kolu + doğu kolu. */
    val route: List<Pair<Double, Double>> = buildList {
        var s = 0.0
        while (s < approachM) { add(latLonAt(s)); s += SPACING_M }
        add(turnLat to turnLon)
        s = SPACING_M
        while (s < afterM) { add(latLonAt(approachM + s)); s += SPACING_M }
        add(endLat to endLon)
    }

    private val turnIndex = (approachM / SPACING_M).toInt().let { if (approachM % SPACING_M == 0.0) it else it + 1 }

    private val cycleMs: Long = (totalM / speedMps * 1000.0).toLong() + pauseMs

    fun latLonAt(s: Double): Pair<Double, Double> {
        val c = s.coerceIn(0.0, totalM)
        return if (c <= approachM) (originLat + c / mPerDegLat) to originLon
        else turnLat to (originLon + (c - approachM) / mPerDegLon)
    }

    private fun bearingAt(s: Double): Double = when {
        s < approachM - CORNER_M -> 0.0
        s > approachM + CORNER_M -> 90.0
        else -> 90.0 * (s - (approachM - CORNER_M)) / (2 * CORNER_M)
    }

    fun frameAt(elapsedMs: Long, wallMs: Long = 0L, realtimeMs: Long = 0L): ArDemoFrame {
        val hold = holdDistanceM
        val cycle: Long
        val s: Double
        val moving: Boolean
        if (hold != null) {
            cycle = 0
            s = (approachM - hold).coerceIn(0.0, totalM)
            moving = true
        } else {
            val t = elapsedMs.coerceAtLeast(0L)
            cycle = t / cycleMs
            val inCycle = (t % cycleMs) / 1000.0
            s = (inCycle * speedMps).coerceAtMost(totalM)
            moving = s < totalM
        }
        val (lat, lon) = latLonAt(s)
        // Denetleyiciyle aynı kural: manevra noktasına < 30 m kalınca sıradaki adıma geçilir.
        val toTurn = straightDistance(lat, lon, turnLat, turnLon)
        val onFirstStep = s < approachM && toTurn >= ADVANCE_M
        val stepIndex = if (onFirstStep) 1 else 2
        val (stepLat, stepLon) = if (onFirstStep) turnLat to turnLon else endLat to endLon
        val d = straightDistance(lat, lon, stepLat, stepLon)
        val instruction = if (onFirstStep) {
            HudInstruction(Maneuver.RIGHT, d.toInt(), TURN_STREET)
        } else {
            HudInstruction(Maneuver.ARRIVE, d.toInt(), "Demo hedef")
        }
        val lanes = if (onFirstStep && d <= 800.0) DEMO_LANES else emptyList()
        val nearest = if (s <= approachM) (s / SPACING_M).toInt() else turnIndex + ((s - approachM) / SPACING_M).toInt()
        val v = if (moving) speedMps else 0.0
        val gps = GpsSample(
            latitude = lat, longitude = lon, speedKmh = (v * 3.6).toFloat(), bearing = bearingAt(s).toFloat(),
            accuracyM = 4f, timeMs = wallMs, elapsedRealtimeMs = realtimeMs, speedFromDoppler = true,
            hasBearing = true,
        )
        return ArDemoFrame(
            gps = gps,
            route = route,
            nearestIndex = nearest.coerceIn(0, route.lastIndex),
            instruction = instruction,
            stepIndex = stepIndex,
            stepLat = stepLat,
            stepLon = stepLon,
            lanes = lanes,
            maneuverKey = ArNavigationCoordinator.maneuverKey(DEMO_ROUTE_ID + cycle.toInt(), stepIndex),
            previousStep = if (onFirstStep) null else RouteStep(Maneuver.RIGHT, null, TURN_STREET, approachM, turnLat, turnLon),
            speedMps = v,
            travelledM = s,
        )
    }

    private fun straightDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        hypot((lat2 - lat1) * mPerDegLat, (lon2 - lon1) * mPerDegLon)

    companion object {
        const val SPACING_M = 10.0
        const val ADVANCE_M = 30.0
        private const val CORNER_M = 8.0
        private const val DEMO_ROUTE_ID = 0x5EED
        private const val TURN_STREET = "Simülasyon Sk."

        /** Üç şerit; yalnız en sağdaki sağa dönüş için geçerli → "sağa geç" oku. */
        val DEMO_LANES = listOf(
            Lane(listOf("straight"), valid = false),
            Lane(listOf("straight"), valid = false),
            Lane(listOf("right"), valid = true),
        )
    }
}
