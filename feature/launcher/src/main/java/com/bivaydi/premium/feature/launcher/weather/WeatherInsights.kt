package com.bivaydi.premium.feature.launcher.weather

import com.bivaydi.premium.core.vehicle.settings.UnitPrefs
import com.bivaydi.premium.core.vehicle.settings.Units
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.max
import kotlin.math.roundToInt

/** Hava kodu ailesi (çizim ve simge seçimi). */
enum class WxKind { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM }

enum class RiskLevel(val rank: Int, val label: String) {
    UNKNOWN(-1, "—"), NONE(0, "Yok"), LOW(1, "Düşük"), MEDIUM(2, "Orta"), HIGH(3, "Yüksek");
}

enum class RoadHazard(val title: String) {
    ICE("Buzlanma"), FOG("Sis / görüş"), WIND("Rüzgâr"), UV("UV"), AIR("Hava kalitesi");
}

data class RoadRisk(val hazard: RoadHazard, val level: RiskLevel, val detail: String)

data class RainOutlook(
    /** Önümüzdeki 8 × 15 dk dilimin yoğunluğu (mm/sa). */
    val slots: List<Double>,
    val firstSlotSec: Long,
    val rainingNow: Boolean,
    /** Yağışın başladığı dilim (şu an yağmıyorsa). */
    val startSec: Long?,
    /** Yağışın dindiği dilim (şu an yağıyorsa). */
    val endSec: Long?,
    val snow: Boolean,
    val maxMmH: Double,
    /** 15 dk verisi yoktu; saatlik tahminden türetildi. */
    val fromHourly: Boolean,
)

data class SkyPhase(val kind: Kind, val sunFraction: Float?, val moonFraction: Float?) {
    enum class Kind { NIGHT, DAWN, DAY, DUSK }
}

data class WeekScale(val min: Double, val max: Double) {
    fun pos(t: Double): Float = if (max <= min) 0.5f else ((t - min) / (max - min)).toFloat().coerceIn(0f, 1f)
}

/**
 * Saf hava içgörüleri (Compose/Android yok; birim testli). Zaman parametreleri UNIX saniyesi.
 */
object WeatherInsights {
    /** Bu kadar eski veri "canlı" sayılmaz (otomasyon yağış sinyali verilmez). */
    const val STALE_MS = 2 * 60 * 60_000L
    /** Yağış sayılan en düşük yoğunluk (mm/sa). */
    const val WET_MMH = 0.2
    const val SLOT_SEC = 900L
    const val OUTLOOK_SLOTS = 8

    // ------------------------------------------------------------------ kod → metin / tür

    fun kind(code: Int): WxKind = when (code) {
        0 -> WxKind.CLEAR
        1, 2 -> WxKind.PARTLY
        3 -> WxKind.CLOUDY
        45, 48 -> WxKind.FOG
        51, 53, 55, 56, 57 -> WxKind.DRIZZLE
        61, 63, 65, 66, 67, 80, 81, 82 -> WxKind.RAIN
        71, 73, 75, 77, 85, 86 -> WxKind.SNOW
        95, 96, 99 -> WxKind.STORM
        else -> WxKind.CLOUDY
    }

    fun isSnow(code: Int?): Boolean = code != null && kind(code) == WxKind.SNOW

    fun conditionText(code: Int, isDay: Boolean = true): String = when (code) {
        0 -> if (isDay) "Güneşli" else "Açık"
        1 -> "Çoğunlukla açık"
        2 -> "Parçalı bulutlu"
        3 -> "Kapalı"
        45 -> "Sisli"
        48 -> "Kırağılı sis"
        51, 53, 55 -> "Çisenti"
        56, 57 -> "Dondurucu çisenti"
        61 -> "Hafif yağmur"
        63 -> "Yağmurlu"
        65 -> "Kuvvetli yağmur"
        66, 67 -> "Dondurucu yağmur"
        71 -> "Hafif kar"
        73 -> "Karlı"
        75 -> "Yoğun kar"
        77 -> "Kar taneleri"
        80 -> "Hafif sağanak"
        81 -> "Sağanak"
        82 -> "Şiddetli sağanak"
        85 -> "Kar sağanağı"
        86 -> "Yoğun kar sağanağı"
        95 -> "Gök gürültülü"
        96, 99 -> "Dolulu fırtına"
        else -> "Bulutlu"
    }

    fun windDirText(deg: Double?): String? {
        deg ?: return null
        val names = listOf("K", "KD", "D", "GD", "G", "GB", "B", "KB")
        return names[(((deg % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]
    }

    fun aqiLabel(aqi: Int?): String = when {
        aqi == null -> "Veri yok"
        aqi <= 20 -> "İyi"
        aqi <= 40 -> "Makul"
        aqi <= 60 -> "Orta"
        aqi <= 80 -> "Kötü"
        aqi <= 100 -> "Çok kötü"
        else -> "Son derece kötü"
    }

    fun uvLabel(uv: Double?): String = when {
        uv == null -> "—"
        uv < 3 -> "Düşük"
        uv < 6 -> "Orta"
        uv < 8 -> "Yüksek"
        uv < 11 -> "Çok yüksek"
        else -> "Aşırı"
    }

    // ------------------------------------------------------------------ zaman

    /** Yerel saat:dakika (raporun saat diliminde). */
    fun localHm(epochSec: Long, utcOffsetSec: Int): Pair<Int, Int> {
        val t = Instant.ofEpochSecond(epochSec + utcOffsetSec).atOffset(ZoneOffset.UTC)
        return t.hour to t.minute
    }

    fun clock(epochSec: Long, utcOffsetSec: Int, units: UnitPrefs): String {
        val (h, m) = localHm(epochSec, utcOffsetSec)
        return Units.clock(h, m, units)
    }

    /** "Güncellendi 14:05". */
    fun updatedText(r: WeatherReport, units: UnitPrefs): String = "Güncellendi " + clock(r.fetchedAtMs / 1000, r.utcOffsetSec, units)

    private val DAY_SHORT = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")

    /** Günlük satır etiketi: bugün "Bugün", sonrakiler kısa gün adı. */
    fun dayLabel(d: WxDay, r: WeatherReport, nowSec: Long): String {
        val today = today(r, nowSec)
        if (today != null && today.dateSec == d.dateSec) return "Bugün"
        val date = Instant.ofEpochSecond(d.dateSec + r.utcOffsetSec + 3_600).atOffset(ZoneOffset.UTC).toLocalDate()
        return DAY_SHORT[date.dayOfWeek.value - 1]
    }

    fun currentHour(r: WeatherReport, nowSec: Long): WxHour? =
        r.hourly.lastOrNull { it.timeSec <= nowSec } ?: r.hourly.firstOrNull()

    /** Şu anki saatten başlayarak [n] saat. */
    fun nextHours(r: WeatherReport, nowSec: Long, n: Int): List<WxHour> =
        r.hourly.filter { it.timeSec + 3_600 > nowSec }.take(n)

    fun today(r: WeatherReport, nowSec: Long): WxDay? = r.daily.lastOrNull { it.dateSec <= nowSec } ?: r.daily.firstOrNull()

    /** Bugünden başlayarak 7 gün. */
    fun week(r: WeatherReport, nowSec: Long): List<WxDay> {
        val t = today(r, nowSec) ?: return r.daily.take(7)
        return r.daily.filter { it.dateSec >= t.dateSec }.take(7)
    }

    fun weekScale(days: List<WxDay>): WeekScale {
        if (days.isEmpty()) return WeekScale(0.0, 1.0)
        var lo = days.minOf { it.minC }
        var hi = days.maxOf { it.maxC }
        if (hi - lo < 6) { val mid = (hi + lo) / 2; lo = mid - 3; hi = mid + 3 }
        return WeekScale(lo - 0.5, hi + 0.5)
    }

    /** Değerleri 0..1'e ölçekler (sabit dizide 0.5). */
    fun normalize(values: List<Double>): List<Float> {
        if (values.isEmpty()) return emptyList()
        val lo = values.min(); val hi = values.max()
        if (hi - lo < 1e-6) return values.map { 0.5f }
        return values.map { ((it - lo) / (hi - lo)).toFloat() }
    }

    // ------------------------------------------------------------------ gökyüzü

    /** Gün doğumu/batımı çevresinde ±45 dk alacakaranlık; güneş/ay yay konumu 0..1. */
    fun skyPhase(nowSec: Long, sunrise: Long?, sunset: Long?, isDayFallback: Boolean): SkyPhase {
        if (sunrise == null || sunset == null || sunset <= sunrise) {
            return SkyPhase(if (isDayFallback) SkyPhase.Kind.DAY else SkyPhase.Kind.NIGHT, if (isDayFallback) 0.5f else null, if (isDayFallback) null else 0.5f)
        }
        val tw = 45 * 60L
        val kind = when {
            nowSec in (sunrise - tw)..(sunrise + tw) -> SkyPhase.Kind.DAWN
            nowSec in (sunset - tw)..(sunset + tw) -> SkyPhase.Kind.DUSK
            nowSec in sunrise..sunset -> SkyPhase.Kind.DAY
            else -> SkyPhase.Kind.NIGHT
        }
        val day = nowSec in sunrise..sunset
        val sun = if (day) ((nowSec - sunrise).toFloat() / (sunset - sunrise)).coerceIn(0f, 1f) else null
        val moon = if (!day) {
            val (from, to) = if (nowSec > sunset) sunset to sunrise + 86_400 else sunset - 86_400 to sunrise
            ((nowSec - from).toFloat() / (to - from)).coerceIn(0f, 1f)
        } else null
        return SkyPhase(kind, sun, moon)
    }

    // ------------------------------------------------------------------ yağış

    /** Şu anki yağış (mm/sa): 15 dk dilimi, yoksa içinde bulunulan saat, yoksa son saat. */
    fun precipNowMmH(r: WeatherReport, nowSec: Long): Double {
        r.minutely15.firstOrNull { nowSec >= it.timeSec && nowSec < it.timeSec + SLOT_SEC }?.let { return it.precipMm * 4 }
        r.hourly.firstOrNull { nowSec >= it.timeSec && nowSec < it.timeSec + 3_600 }?.let { return max(it.precipMm, 0.0) }
        return r.current.precipMm
    }

    fun rainOutlook(r: WeatherReport, nowSec: Long): RainOutlook {
        val upcoming = r.minutely15.filter { it.timeSec + SLOT_SEC > nowSec }.take(OUTLOOK_SLOTS)
        val fromHourly = upcoming.size < OUTLOOK_SLOTS
        val first = if (!fromHourly) upcoming.first().timeSec else nowSec - nowSec.mod(SLOT_SEC)
        val slots: List<Double>
        val codes: List<Int?>
        if (!fromHourly) {
            slots = upcoming.map { it.precipMm * 4 }
            codes = upcoming.map { it.code }
        } else {
            val times = (0 until OUTLOOK_SLOTS).map { first + it * SLOT_SEC }
            val hours = times.map { t -> r.hourly.firstOrNull { t >= it.timeSec && t < it.timeSec + 3_600 } }
            slots = hours.map { it?.precipMm ?: 0.0 }
            codes = hours.map { it?.code }
        }
        val wet = slots.map { it >= WET_MMH }
        val rainingNow = wet.firstOrNull() == true
        val startIdx = if (rainingNow) -1 else wet.indexOfFirst { it }
        val endIdx = if (rainingNow) wet.indexOfFirst { !it } else -1
        val wetCodes = codes.filterIndexed { i, _ -> wet[i] }.filterNotNull()
        val snow = wetCodes.isNotEmpty() && wetCodes.count { isSnow(it) } * 2 >= wetCodes.size ||
            (wetCodes.isEmpty() && isSnow(r.current.code))
        return RainOutlook(
            slots = slots, firstSlotSec = first, rainingNow = rainingNow,
            startSec = if (startIdx >= 0) first + startIdx * SLOT_SEC else null,
            endSec = if (endIdx >= 0) first + endIdx * SLOT_SEC else null,
            snow = snow, maxMmH = slots.maxOrNull() ?: 0.0, fromHourly = fromHourly,
        )
    }

    /** "Yağmur 14:20'de başlıyor" / "Kar 15:00'te diniyor" / "2 saat içinde yağış beklenmiyor". */
    fun rainText(o: RainOutlook, utcOffsetSec: Int, units: UnitPrefs): String {
        val what = (if (o.maxMmH >= 4.0) "Kuvvetli " else "") + if (o.snow) "kar" else "yağmur"
        val noun = what.replaceFirstChar { it.uppercase() }
        fun at(sec: Long): String {
            val (h, m) = localHm(sec, utcOffsetSec)
            val shownH = if (units.clock == com.bivaydi.premium.core.vehicle.settings.ClockFormat.H12) ((h + 11) % 12) + 1 else h
            return Units.clock(h, m, units) + TurkishSuffix.locative(shownH, m)
        }
        return when {
            o.rainingNow && o.endSec != null -> "$noun ${at(o.endSec)} diniyor"
            o.rainingNow -> "$noun en az 2 saat sürecek"
            o.startSec != null -> "$noun ${at(o.startSec)} başlıyor"
            else -> "2 saat içinde yağış beklenmiyor"
        }
    }

    // ------------------------------------------------------------------ yol koşulları

    fun roadRisks(r: WeatherReport, nowSec: Long, units: UnitPrefs): List<RoadRisk> {
        val c = r.current
        val hour = currentHour(r, nowSec)
        return listOf(ice(r, nowSec, units), fog(c.code, hour?.visibilityM, units), wind(c, hour, units), uv(c, hour, today(r, nowSec)), air(r.air))
    }

    fun overall(risks: List<RoadRisk>): RiskLevel = risks.maxByOrNull { it.level.rank }?.level ?: RiskLevel.UNKNOWN

    private fun ice(r: WeatherReport, nowSec: Long, units: UnitPrefs): RoadRisk {
        val c = r.current
        val t = c.tempC
        val near = r.hourly.filter { it.timeSec in (nowSec - 3 * 3_600)..(nowSec + 3 * 3_600) }
        val precip = c.precipMm > 0.1 || near.any { it.precipMm > 0.1 } || r.minutely15.any { it.timeSec in (nowSec - 3_600)..(nowSec + 3_600) && it.precipMm > 0.05 }
        val dew = currentHour(r, nowSec)?.dewPointC
        val humid = (c.humidity ?: 0) >= 85 || (dew != null && t - dew <= 2.0)
        val snow = isSnow(c.code)
        val freezing = c.code in setOf(56, 57, 66, 67)
        val three = Units.temperature(3.0, units)
        return when {
            freezing -> RoadRisk(RoadHazard.ICE, RiskLevel.HIGH, "Dondurucu yağış")
            t <= 0.0 && (precip || humid || snow) -> RoadRisk(RoadHazard.ICE, RiskLevel.HIGH, "${Units.temperature(t, units)} · ıslak zemin")
            t <= 3.0 && (precip || humid || snow) -> RoadRisk(RoadHazard.ICE, RiskLevel.MEDIUM, "Köprü ve gölgede buz")
            t <= 3.0 -> RoadRisk(RoadHazard.ICE, RiskLevel.LOW, "≤ $three, kuru")
            else -> RoadRisk(RoadHazard.ICE, RiskLevel.NONE, "${Units.temperature(t, units)}, risk yok")
        }
    }

    private fun visText(m: Double, units: UnitPrefs): String =
        if (m < 1_000) Units.shortDistance(m.roundToInt(), units).toString() else Units.wholeDistance(m / 1_000, units).toString()

    private fun fog(code: Int, visM: Double?, units: UnitPrefs): RoadRisk {
        val fogCode = code == 45 || code == 48
        val byVis = when {
            visM == null -> null
            visM < 200 -> RiskLevel.HIGH
            visM < 1_000 -> RiskLevel.MEDIUM
            visM < 3_000 -> RiskLevel.LOW
            else -> RiskLevel.NONE
        }
        val level = when {
            byVis == null && fogCode -> RiskLevel.MEDIUM
            byVis == null -> RiskLevel.UNKNOWN
            fogCode && byVis.rank < RiskLevel.MEDIUM.rank -> RiskLevel.MEDIUM
            else -> byVis
        }
        val detail = when {
            visM != null -> "Görüş ${visText(visM, units)}" + if (fogCode) " · sis" else ""
            fogCode -> "Sis bildirildi"
            else -> "Görüş verisi yok"
        }
        return RoadRisk(RoadHazard.FOG, level, detail)
    }

    private fun wind(c: WxCurrent, h: WxHour?, units: UnitPrefs): RoadRisk {
        val gust = listOfNotNull(c.gustKmh, h?.gustKmh).maxOrNull()
        val sustained = listOfNotNull(c.windKmh, h?.windKmh).maxOrNull()
        val v = gust ?: sustained ?: return RoadRisk(RoadHazard.WIND, RiskLevel.UNKNOWN, "Rüzgâr verisi yok")
        val level = when {
            v >= 75 -> RiskLevel.HIGH
            v >= 55 -> RiskLevel.MEDIUM
            v >= 40 -> RiskLevel.LOW
            else -> RiskLevel.NONE
        }
        val s = Units.speed(v, units)
        val dir = windDirText(c.windDirDeg)?.let { " · $it" } ?: ""
        return RoadRisk(RoadHazard.WIND, level, (if (gust != null) "Hamle " else "") + "${s.value} ${s.unit}$dir")
    }

    private fun uv(c: WxCurrent, h: WxHour?, today: WxDay?): RoadRisk {
        val now = if (c.isDay) h?.uv else 0.0
        val v = now ?: return RoadRisk(RoadHazard.UV, RiskLevel.UNKNOWN, "UV verisi yok")
        val level = when {
            v >= 8 -> RiskLevel.HIGH
            v >= 6 -> RiskLevel.MEDIUM
            v >= 3 -> RiskLevel.LOW
            else -> RiskLevel.NONE
        }
        val max = today?.uvMax?.let { " · en çok ${it.roundToInt()}" } ?: ""
        return RoadRisk(RoadHazard.UV, level, "UV ${v.roundToInt()} ${uvLabel(v).lowercase()}$max")
    }

    private fun air(a: WxAir?): RoadRisk {
        val aqi = a?.europeanAqi ?: return RoadRisk(RoadHazard.AIR, RiskLevel.UNKNOWN, "Veri yok")
        val level = when {
            aqi > 80 -> RiskLevel.HIGH
            aqi > 60 -> RiskLevel.MEDIUM
            aqi > 40 -> RiskLevel.LOW
            else -> RiskLevel.NONE
        }
        return RoadRisk(RoadHazard.AIR, level, "AQI $aqi · ${aqiLabel(aqi).lowercase()}")
    }
}

/**
 * Saat yazımına Türkçe ek (kesme işaretli): son okunan sayının ünlü uyumu ve sertliği.
 * 14:20 → "yirmi" → 'de · 15:00 → "on beş" → 'te / 'e · 9:30 → "otuz" → 'da / 'a.
 */
object TurkishSuffix {
    private val UNITS = listOf("sıfır", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")
    private val TENS = listOf("", "on", "yirmi", "otuz", "kırk", "elli")

    /** Okunuşun son sözcüğü: dakika 0 değilse dakikanın, yoksa saatin. */
    fun lastWord(hour: Int, minute: Int): String {
        val n = if (minute != 0) minute else hour
        if (n == 0) return "sıfır"
        val u = n % 10
        return if (u != 0) UNITS[u] else TENS.getOrElse(n / 10) { "on" }
    }

    private fun frontVowel(w: String): Boolean = w.lastOrNull { it in "aeıioöuü" }?.let { it in "eiöü" } ?: true
    private fun hardEnd(w: String): Boolean = w.last() in "çfhkpsşt"
    private fun vowelEnd(w: String): Boolean = w.last() in "aeıioöuü"

    /** Bulunma eki: 'de / 'da / 'te / 'ta. */
    fun locative(hour: Int, minute: Int): String {
        val w = lastWord(hour, minute)
        return "'" + (if (hardEnd(w)) "t" else "d") + (if (frontVowel(w)) "e" else "a")
    }

    /** Yönelme eki: 'e / 'a / 'ye / 'ya. */
    fun dative(hour: Int, minute: Int): String {
        val w = lastWord(hour, minute)
        return "'" + (if (vowelEnd(w)) "y" else "") + (if (frontVowel(w)) "e" else "a")
    }
}
