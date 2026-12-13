package com.bivaydi.premium.core.vehicle.tripcomputer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class GradeEstimatorTest {

    /** Basınç (hPa) — rakımın tersi (ISA). */
    private fun hpaAt(altM: Double) = 1013.25 * Math.pow(1.0 - altM / 44330.0, 5.255)

    @Test fun pressureAltitudeFormula() {
        assertEquals(0.0, GradeEstimator.pressureToAltitudeM(1013.25), 1e-6)
        assertEquals(110.9, GradeEstimator.pressureToAltitudeM(1000.0), 0.5)
        assertEquals(500.0, GradeEstimator.pressureToAltitudeM(hpaAt(500.0)), 0.01)
    }

    @Test fun linearFitExactLine() {
        val x = listOf(0.0, 10.0, 20.0, 30.0)
        val (slope, se) = GradeEstimator.linearFit(x, x.map { 5 + 0.05 * it })!!
        assertEquals(0.05, slope, 1e-12)
        assertEquals(0.0, se, 1e-9)
        assertNull(GradeEstimator.linearFit(listOf(1.0, 1.0, 1.0), listOf(1.0, 2.0, 3.0)))
    }

    @Test fun barometerGivesGradeWithFusion() {
        val g = GradeEstimator()
        var r: GradeReading? = null
        var alt = 100.0
        repeat(15) {
            alt += 10.0 * 0.06            // %6 yokuş, 10 m adım
            r = g.feed(10.0, gpsAltM = alt + 3.0, gpsAccuracyM = 5.0, pressureHpa = hpaAt(alt))
        }
        assertNotNull(r)
        assertEquals(6.0, r!!.percent, 0.3)
        assertEquals(GradeSource.FUSED, r!!.source)
        assertEquals(GradeTrend.UPHILL, r!!.trend)
    }

    @Test fun gpsOnlyCleanDescentShown() {
        val g = GradeEstimator()
        var r: GradeReading? = null
        var alt = 200.0
        repeat(16) { alt -= 10.0 * 0.05; r = g.feed(10.0, alt, 5.0, null) }
        assertEquals(-5.0, r!!.percent, 0.1)
        assertEquals(GradeSource.GPS, r!!.source)
        assertEquals(GradeTrend.DOWNHILL, r!!.trend)
    }

    @Test fun noisyGpsIsHidden() {
        val g = GradeEstimator()
        val rnd = Random(7)
        var r: GradeReading? = GradeReading(0.0, 0.0, GradeSource.GPS, 0.0)
        repeat(16) { r = g.feed(10.0, 100.0 + rnd.nextDouble(-8.0, 8.0), 8.0, null) }
        assertNull(r)
    }

    @Test fun inaccurateGpsIgnored() {
        val g = GradeEstimator()
        var r: GradeReading? = null
        repeat(16) { i -> r = g.feed(10.0, 100.0 + i, 50.0, null) }
        assertNull(r)
    }

    @Test fun needsMinimumSpan() {
        val g = GradeEstimator()
        var r: GradeReading? = null
        repeat(5) { i -> r = g.feed(10.0, 100.0 + i * 0.5, 5.0, null) }  // 40 m
        assertNull(r)
    }

    @Test fun stationaryDoesNotAddSamples() {
        val g = GradeEstimator()
        repeat(50) { g.feed(0.0, 100.0, 5.0, null) }
        assertNull(g.current())
    }

    @Test fun windowForgetsOldHill() {
        val g = GradeEstimator()
        var alt = 0.0
        repeat(20) { alt += 1.0; g.feed(10.0, alt, 5.0, null) }      // %10
        var r: GradeReading? = null
        repeat(20) { r = g.feed(10.0, alt, 5.0, null) }               // düz
        assertEquals(0.0, r!!.percent, 0.1)
        assertEquals(GradeTrend.FLAT, r!!.trend)
    }

    @Test fun trendBands() {
        assertEquals(GradeTrend.FLAT, GradeEstimator.trendOf(1.9))
        assertEquals(GradeTrend.UPHILL, GradeEstimator.trendOf(2.0))
        assertEquals(GradeTrend.DOWNHILL, GradeEstimator.trendOf(-2.5))
    }
}
