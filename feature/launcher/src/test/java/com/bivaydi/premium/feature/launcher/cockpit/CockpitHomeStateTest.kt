package com.bivaydi.premium.feature.launcher.cockpit

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.Tire
import com.bivaydi.premium.core.vehicle.model.TireSet
import com.bivaydi.premium.core.vehicle.model.TripStats
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.NavSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitHomeStateTest {

    private fun snapshot(source: DataSourceKind, gear: Gear = Gear.D) = VehicleSnapshot(
        source = source,
        oemSpeedKmh = 42f,
        gear = gear,
        socPercent = 72f,
        sohPercent = null,
        hvVoltage = null,
        lv12Voltage = null,
        powerKw = 12f,
        rangeKm = 310f,
        tires = TireSet(Tire(250f, null), Tire(250f, null), Tire(210f, null), Tire(250f, null)),
        turnSignal = TurnSignal.NONE,
        timestampMs = 0L,
        blindSpotLeft = true,
        blindSpotRight = false,
    )

    private fun build(source: DataSourceKind, gear: Gear = Gear.D, trip: TripStats = TripStats(), limit: Int? = 30) =
        CockpitHomeState.from(
            state = VehicleState(snapshot(source, gear), gps = null, gpsFixAgeMs = null),
            nav = NavSummary(speedLimit = limit),
            routeActive = false,
            trip = trip,
            avgKwhPerKm = 0.165,
            personalRangeKm = 290.4,
            sentryArmed = false,
            network = CockpitNetwork.Unknown,
            weatherTempC = null,
        )

    @Test
    fun demoSourceHidesUnverifiedOemData() {
        val s = build(DataSourceKind.MOCK)
        assertTrue(s.isDemo)
        assertNull(s.gear)
        assertNull(s.socPercent)
        assertNull(s.rangeKm)
        assertNull(s.tires)
        assertNull(s.blindSpotLeft)
        assertNull(s.blindSpotRight)
        assertNull(s.personalRangeKm)
        // Demo'da OEM hızı da gösterilmez (GPS yok → 0)
        assertEquals(0, s.speedKmh)
    }

    @Test
    fun realSourceShowsVerifiedData() {
        val s = build(DataSourceKind.OVERDRIVE)
        assertFalse(s.isDemo)
        assertEquals(Gear.D, s.gear)
        assertEquals(72f, s.socPercent)
        assertEquals(310, s.rangeKm)
        assertEquals(42, s.speedKmh)
        assertEquals(true, s.blindSpotLeft)
        assertEquals(false, s.blindSpotRight)
        assertEquals(290, s.personalRangeKm)
        assertEquals(16.5f, s.avgKwhPer100Km!!, 0.01f)
        assertTrue("42 > 30 km/s sınırı", s.overLimit)
    }

    @Test
    fun unknownGearIsNull() {
        assertNull(build(DataSourceKind.OVERDRIVE, gear = Gear.UNKNOWN).gear)
    }

    @Test
    fun tripConsumptionNeedsRealDistanceAndEnergy() {
        assertNull(build(DataSourceKind.OVERDRIVE, trip = TripStats(distanceKm = 0.5, energyKwh = 0.1)).tripKwhPer100Km)
        assertNull(build(DataSourceKind.MOCK, trip = TripStats(distanceKm = 10.0, energyKwh = 2.0)).tripKwhPer100Km)
        val v = build(DataSourceKind.OVERDRIVE, trip = TripStats(distanceKm = 10.0, energyKwh = 2.0, regenKwh = 0.5)).tripKwhPer100Km
        assertEquals(15f, v!!, 0.01f)
    }

    @Test
    fun noLimitNeverOverLimit() {
        assertFalse(build(DataSourceKind.OVERDRIVE, limit = null).overLimit)
    }

    @Test
    fun climateMatcherOnlyMatchesBydApps() {
        assertTrue(CockpitLaunchers.looksLikeClimateApp("com.byd.hvac", ""))
        assertTrue(CockpitLaunchers.looksLikeClimateApp("com.byd.something", "Klima"))
        assertTrue(CockpitLaunchers.looksLikeClimateApp("com.byd.x", "Air Conditioner"))
        assertFalse("BYD dışı paket", CockpitLaunchers.looksLikeClimateApp("com.example.ac", "Klima"))
        assertFalse("'ac' alt dizgesi yetmez", CockpitLaunchers.looksLikeClimateApp("com.byd.backcamera", "Kamera"))
    }

    @Test
    fun leadDepthIsMonotonic() {
        assertTrue(leadDepth(0.5f) > leadDepth(2f))
        assertEquals(leadDepth(0.1f), leadDepth(0.4f), 0.0001f)
        assertEquals(leadDepth(10f), leadDepth(4f), 0.0001f)
    }

    @Test
    fun etaLineJoinsKnownParts() {
        assertEquals("", CockpitText.etaLine(NavSummary()))
        assertEquals("Varış 14:32 · 18 dk", CockpitText.etaLine(NavSummary(eta = "14:32", remainingMin = 18)))
    }
}
