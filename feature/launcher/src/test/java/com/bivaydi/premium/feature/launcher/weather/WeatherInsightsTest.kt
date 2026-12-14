package com.bivaydi.premium.feature.launcher.weather

import com.bivaydi.premium.core.vehicle.settings.ClockFormat
import com.bivaydi.premium.core.vehicle.settings.TempUnit
import com.bivaydi.premium.core.vehicle.settings.UnitPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherInsightsTest {
    private val units = UnitPrefs()
    private val ist = 10_800  // UTC+3

    /** 2026-12-14 11:00 UTC = 14:00 İstanbul. */
    private val base = 1_797_246_000L
    private val midnight = base - 14 * 3_600  // yerel gece yarısı

    private fun cur(temp: Double = 10.0, code: Int = 3, hum: Int? = 60, precip: Double = 0.0, isDay: Boolean = true, gust: Double? = 20.0) =
        WxCurrent(base, temp, temp - 2, hum, code, isDay, precip, 80, 12.0, 200.0, gust)

    private fun hour(i: Int, temp: Double = 10.0, precip: Double = 0.0, vis: Double? = 20_000.0, uv: Double? = 1.0, dew: Double? = 2.0, code: Int = 3) =
        WxHour(base + i * 3_600L, temp, code, 10, precip, 60, dew, vis, 10.0, 20.0, uv, true)

    private fun day(i: Int, mn: Double, mx: Double) =
        WxDay(midnight + i * 86_400L, 3, mx, mn, midnight + i * 86_400L + 8 * 3_600 + 1_200, midnight + i * 86_400L + 17 * 3_600 + 2_220, 3.0, 20, 0.0, 30.0)

    private fun report(
        current: WxCurrent = cur(),
        hourly: List<WxHour> = (0 until 24).map { hour(it) },
        slots: List<WxSlot> = emptyList(),
        air: WxAir? = WxAir(30, 8.0, 15.0),
        daily: List<WxDay> = (0 until 7).map { day(it, 5.0 + it, 12.0 + it) },
    ) = WeatherReport(base * 1000, 41.0, 29.0, ist, current, hourly, daily, slots, air)

    private fun slots(vararg mmh: Double, code: Int = 61) = mmh.mapIndexed { i, v -> WxSlot(base + i * 900L, v / 4, code) }

    // ------------------------------------------------------------------ ayrıştırma

    @Test fun parsesOpenMeteoUnixtimeResponse() {
        val json = """
            {"latitude":41.0,"longitude":29.0,"utc_offset_seconds":10800,
             "current":{"time":$base,"temperature_2m":7.4,"relative_humidity_2m":88,"apparent_temperature":4.9,"is_day":1,
               "precipitation":0.3,"weather_code":61,"cloud_cover":100,"wind_speed_10m":14.2,"wind_direction_10m":30,"wind_gusts_10m":41.0},
             "hourly":{"time":[$base,${base + 3600}],"temperature_2m":[7.4,7.0],"relative_humidity_2m":[88,90],"dew_point_2m":[5.6,5.5],
               "precipitation_probability":[80,null],"precipitation":[0.3,1.2],"weather_code":[61,63],"visibility":[8000,null],
               "wind_speed_10m":[14,15],"wind_gusts_10m":[41,44],"uv_index":[0.5,0.2],"is_day":[1,0]},
             "daily":{"time":[$midnight],"weather_code":[63],"temperature_2m_max":[9.1],"temperature_2m_min":[4.2],
               "sunrise":[${midnight + 29_000}],"sunset":[${midnight + 63_000}],"uv_index_max":[1.4],"precipitation_probability_max":[90],
               "precipitation_sum":[6.4],"wind_gusts_10m_max":[52]},
             "minutely_15":{"time":[$base,${base + 900}],"precipitation":[0.1,null],"weather_code":[61,61]}}
        """.trimIndent()
        val r = WeatherParse.forecast(json, base * 1000, 41.0, 29.0)
        assertNotNull(r); r!!
        assertEquals(7.4, r.current.tempC, 1e-9)
        assertEquals(88, r.current.humidity)
        assertEquals(61, r.current.code)
        assertEquals(10_800, r.utcOffsetSec)
        assertEquals(2, r.hourly.size)
        assertNull(r.hourly[1].precipProb)
        assertNull(r.hourly[1].visibilityM)
        assertFalse(r.hourly[1].isDay)
        assertEquals(1, r.daily.size)
        assertEquals(midnight + 63_000, r.daily[0].sunsetSec)
        assertEquals(1, r.minutely15.size)  // null yağış dilimi atlanır
        assertEquals(WeatherNow7(7, 61), r.toNow().let { WeatherNow7(it.tempC, it.code) })
    }

    private data class WeatherNow7(val t: Int, val c: Int)

    @Test fun parseRejectsBrokenJson() {
        assertNull(WeatherParse.forecast("{", 0, 0.0, 0.0))
        assertNull(WeatherParse.forecast("""{"current":{}}""", 0, 0.0, 0.0))
        assertNull(WeatherParse.forecast(null, 0, 0.0, 0.0))
        assertEquals(WxAir(35, 9.1, null), WeatherParse.air("""{"current":{"european_aqi":35,"pm2_5":9.1}}"""))
        assertNull(WeatherParse.air("""{"current":{}}"""))
    }

    @Test fun forecastUrlHasAllFields() {
        val u = WeatherApi.forecastUrl(41.00821, 28.97843)
        listOf(
            "latitude=41.0082", "longitude=28.9784", "precipitation_probability", "uv_index", "visibility", "sunrise", "sunset",
            "minutely_15=precipitation", "forecast_days=7", "timeformat=unixtime", "timezone=auto", "wind_gusts_10m",
        ).forEach { assertTrue(it, u.contains(it)) }
        assertTrue(WeatherApi.airUrl(41.0, 29.0).contains("european_aqi"))
    }

    // ------------------------------------------------------------------ yağış

    @Test fun rainStartsText() {
        // 14:00, 14:15 kuru; 14:30'dan sonra yağmur → "14:30'da"
        val o = WeatherInsights.rainOutlook(report(slots = slots(0.0, 0.0, 1.2, 2.0, 2.0, 1.0, 0.0, 0.0)), base + 60)
        assertFalse(o.rainingNow)
        assertEquals(base + 1_800, o.startSec)
        assertEquals(8, o.slots.size)
        assertEquals("Yağmur 14:30'da başlıyor", WeatherInsights.rainText(o, ist, units))
    }

    @Test fun rainExampleFromSpec() {
        // 14:20'de başlıyor: dilimleri 14:05'ten başlat
        val s = (0 until 8).map { i -> WxSlot(base + 300 + i * 900L, if (i >= 1) 0.5 else 0.0, 61) }
        val o = WeatherInsights.rainOutlook(report(slots = s), base + 400)
        assertEquals("Yağmur 14:20'de başlıyor", WeatherInsights.rainText(o, ist, units))
    }

    @Test fun rainStopsAndSnowAndHeavy() {
        val stop = WeatherInsights.rainOutlook(report(slots = slots(2.0, 2.0, 2.0, 2.0, 0.0, 0.0, 0.0, 0.0)), base)
        assertTrue(stop.rainingNow)
        assertEquals("Yağmur 15:00'te diniyor", WeatherInsights.rainText(stop, ist, units))
        val snow = WeatherInsights.rainOutlook(report(slots = slots(1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, code = 73)), base)
        assertTrue(snow.snow)
        assertEquals("Kar en az 2 saat sürecek", WeatherInsights.rainText(snow, ist, units))
        val heavy = WeatherInsights.rainOutlook(report(slots = slots(0.0, 6.0, 6.0, 0.0, 0.0, 0.0, 0.0, 0.0)), base)
        assertEquals("Kuvvetli yağmur 14:15'te başlıyor", WeatherInsights.rainText(heavy, ist, units))
        val dry = WeatherInsights.rainOutlook(report(slots = slots(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)), base)
        assertEquals("2 saat içinde yağış beklenmiyor", WeatherInsights.rainText(dry, ist, units))
    }

    @Test fun rainFallsBackToHourly() {
        val h = (0 until 24).map { hour(it, precip = if (it == 1) 1.5 else 0.0) }
        val o = WeatherInsights.rainOutlook(report(hourly = h), base + 120)
        assertTrue(o.fromHourly)
        assertEquals(base + 3_600, o.startSec)
        assertEquals("Yağmur 15:00'te başlıyor", WeatherInsights.rainText(o, ist, units))
    }

    @Test fun rainText12hClock() {
        val o = WeatherInsights.rainOutlook(report(slots = slots(0.0, 0.0, 1.2, 2.0, 2.0, 1.0, 0.0, 0.0)), base)
        assertEquals("Yağmur 2:30'da başlıyor", WeatherInsights.rainText(o, ist, UnitPrefs(clock = ClockFormat.H12)))
    }

    @Test fun precipNow() {
        assertEquals(2.0, WeatherInsights.precipNowMmH(report(slots = slots(2.0, 0.0)), base + 100), 1e-9)
        val h = (0 until 24).map { hour(it, precip = if (it == 0) 0.8 else 0.0) }
        assertEquals(0.8, WeatherInsights.precipNowMmH(report(hourly = h), base + 100), 1e-9)
    }

    @Test fun turkishSuffixes() {
        assertEquals("'de", TurkishSuffix.locative(14, 20))
        assertEquals("'te", TurkishSuffix.locative(15, 0))
        assertEquals("'da", TurkishSuffix.locative(9, 30))
        assertEquals("'ta", TurkishSuffix.locative(8, 40))
        assertEquals("'te", TurkishSuffix.locative(7, 3))
        assertEquals("'da", TurkishSuffix.locative(0, 0))
        assertEquals("'da", TurkishSuffix.locative(16, 6))
        assertEquals("'e", TurkishSuffix.dative(15, 0))
        assertEquals("'ye", TurkishSuffix.dative(14, 20))
        assertEquals("'a", TurkishSuffix.dative(10, 0))
        assertEquals("'ya", TurkishSuffix.dative(6, 0))
    }

    // ------------------------------------------------------------------ yol koşulları

    private fun risk(r: WeatherReport, h: RoadHazard) = WeatherInsights.roadRisks(r, base + 60, units).first { it.hazard == h }

    @Test fun iceRisk() {
        assertEquals(RiskLevel.HIGH, risk(report(cur(temp = -1.0, hum = 90)), RoadHazard.ICE).level)
        val wet = (0 until 24).map { hour(it, temp = 2.0, precip = if (it == 1) 0.6 else 0.0, dew = -5.0) }
        assertEquals(RiskLevel.MEDIUM, risk(report(cur(temp = 2.0, hum = 60), hourly = wet), RoadHazard.ICE).level)
        val dry = (0 until 24).map { hour(it, temp = 2.0, dew = -8.0) }
        assertEquals(RiskLevel.LOW, risk(report(cur(temp = 2.0, hum = 50), hourly = dry), RoadHazard.ICE).level)
        assertEquals(RiskLevel.NONE, risk(report(cur(temp = 12.0)), RoadHazard.ICE).level)
        assertEquals(RiskLevel.HIGH, risk(report(cur(temp = 4.0, code = 66)), RoadHazard.ICE).level)
        // °F kullanıcısında metin °F
        val f = WeatherInsights.roadRisks(report(cur(temp = 2.0, hum = 50), hourly = dry), base, UnitPrefs(temperature = TempUnit.F))
        assertEquals("≤ 37°, kuru", f.first { it.hazard == RoadHazard.ICE }.detail)
    }

    @Test fun fogWindUvAirRisks() {
        val foggy = (0 until 24).map { hour(it, vis = 150.0) }
        assertEquals(RiskLevel.HIGH, risk(report(hourly = foggy), RoadHazard.FOG).level)
        assertEquals("Görüş 150 m", risk(report(hourly = foggy), RoadHazard.FOG).detail)
        assertEquals(RiskLevel.MEDIUM, risk(report(cur(code = 45), hourly = (0 until 24).map { hour(it, vis = 5_000.0) }), RoadHazard.FOG).level)
        assertEquals(RiskLevel.NONE, risk(report(), RoadHazard.FOG).level)

        assertEquals(RiskLevel.HIGH, risk(report(cur(gust = 80.0)), RoadHazard.WIND).level)
        assertTrue(risk(report(cur(gust = 80.0)), RoadHazard.WIND).detail.startsWith("Hamle 80 km/s"))
        assertEquals(RiskLevel.MEDIUM, risk(report(cur(gust = 60.0)), RoadHazard.WIND).level)

        assertEquals(RiskLevel.HIGH, risk(report(hourly = (0 until 24).map { hour(it, uv = 9.0) }), RoadHazard.UV).level)
        assertEquals(RiskLevel.NONE, risk(report(cur(isDay = false), hourly = (0 until 24).map { hour(it, uv = 9.0) }), RoadHazard.UV).level)

        assertEquals(RiskLevel.HIGH, risk(report(air = WxAir(85, null, null)), RoadHazard.AIR).level)
        assertEquals(RiskLevel.NONE, risk(report(air = WxAir(15, null, null)), RoadHazard.AIR).level)
        assertEquals(RiskLevel.UNKNOWN, risk(report(air = null), RoadHazard.AIR).level)
    }

    @Test fun overallIsWorst() {
        val r = WeatherInsights.roadRisks(report(cur(gust = 60.0), air = null), base, units)
        assertEquals(5, r.size)
        assertEquals(RiskLevel.MEDIUM, WeatherInsights.overall(r))
    }

    // ------------------------------------------------------------------ gökyüzü / hafta

    @Test fun skyPhases() {
        val rise = 1_000L; val set = 40_000L
        assertEquals(SkyPhase.Kind.DAY, WeatherInsights.skyPhase(20_500, rise, set, true).kind)
        assertEquals(0.5f, WeatherInsights.skyPhase(20_500, rise, set, true).sunFraction!!, 0.001f)
        assertEquals(SkyPhase.Kind.DAWN, WeatherInsights.skyPhase(rise + 600, rise, set, true).kind)
        assertEquals(SkyPhase.Kind.DUSK, WeatherInsights.skyPhase(set - 600, rise, set, true).kind)
        val night = WeatherInsights.skyPhase(set + 10_000, rise, set, false)
        assertEquals(SkyPhase.Kind.NIGHT, night.kind)
        assertNull(night.sunFraction)
        assertTrue(night.moonFraction!! in 0f..1f)
        assertEquals(SkyPhase.Kind.NIGHT, WeatherInsights.skyPhase(5, null, null, false).kind)
    }

    @Test fun weekAndLabels() {
        val r = report()
        val w = WeatherInsights.week(r, base)
        assertEquals(7, w.size)
        assertEquals("Bugün", WeatherInsights.dayLabel(w[0], r, base))
        assertEquals("Sal", WeatherInsights.dayLabel(w[1], r, base))  // 14 Aralık 2026 Pazartesi
        val sc = WeatherInsights.weekScale(w)
        assertEquals(0f, sc.pos(4.5), 0.001f)
        assertEquals(1f, sc.pos(18.5), 0.001f)
        val flat = WeatherInsights.weekScale(listOf(day(0, 10.0, 11.0)))
        assertTrue(flat.max - flat.min >= 6.0)
        assertEquals(listOf(0f, 0.5f, 1f), WeatherInsights.normalize(listOf(2.0, 4.0, 6.0)))
        assertEquals(12, WeatherInsights.nextHours(r, base + 1_800, 12).size)
        assertEquals(base, WeatherInsights.nextHours(r, base + 1_800, 12).first().timeSec)
    }

    @Test fun textsAndLabels() {
        assertEquals("Güncellendi 14:00", WeatherInsights.updatedText(report(), units))
        assertEquals("K", WeatherInsights.windDirText(10.0))
        assertEquals("GB", WeatherInsights.windDirText(225.0))
        assertEquals("Kar sağanağı", WeatherInsights.conditionText(85))
        assertEquals("Açık", WeatherInsights.conditionText(0, isDay = false))
        assertEquals(WxKind.STORM, WeatherInsights.kind(95))
        assertEquals("Orta", WeatherInsights.aqiLabel(55))
        assertEquals("Yüksek", WeatherInsights.uvLabel(7.0))
    }
}
