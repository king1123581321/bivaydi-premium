package com.bivaydi.premium.core.vehicle.automation

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Motorun gördüğü anlık durum. YALNIZ DOĞRULANMIŞ değerler: demo kaynağın pil/vites/menzil değerleri burada yoktur
 * ([fromVehicle]); eksik sinyal = tetik çalışmaz, koşul sağlanmaz.
 */
data class AutomationSignals(
    val nowMs: Long,
    /** Yerel takvim günü (ör. LocalDate.toEpochDay). */
    val epochDay: Long,
    /** ISO gün: 1=Pzt … 7=Paz. */
    val dayOfWeek: Int,
    val minuteOfDay: Int,
    val values: Map<Signal, Double> = emptyMap(),
    val gear: Gear? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracyM: Float? = null,
) {
    companion object {
        /**
         * [VehicleState] → sinyaller. Doğrulama kuralları uygulamanın geri kalanıyla aynıdır:
         *  - hız: taze GPS (≤5 sn), yoksa yalnız doğrulanmış OEM hızı;
         *  - vites: demo değilse ya da CarPropertyManager'dan gerçekten okunduysa;
         *  - pil/menzil/güç/sağlık/paket sıcaklığı: yalnız demo DEĞİLKEN.
         */
        fun fromVehicle(
            s: VehicleState, nowMs: Long, epochDay: Long, dayOfWeek: Int, minuteOfDay: Int,
            outsideTempC: Double? = null, gradePct: Double? = null, decelMs2: Double? = null,
        ): AutomationSignals {
            val real = !s.isDemo
            val snap = s.snapshot
            val gpsFresh = s.gps?.takeIf { (s.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000 }
            val speed = gpsFresh?.speedKmh?.toDouble()
                ?: snap.oemSpeedKmh?.takeIf { real || CarPropertyField.SPEED in snap.carPropertyFields }?.toDouble()
            val v = HashMap<Signal, Double>()
            fun put(k: Signal, x: Double?) { if (x != null && x.isFinite() && x in k.min..k.max) v[k] = x }
            put(Signal.SPEED_KMH, speed)
            if (real) {
                put(Signal.SOC_PCT, snap.socPercent?.toDouble())
                put(Signal.RANGE_KM, snap.rangeKm?.toDouble())
                put(Signal.POWER_KW, snap.powerKw?.toDouble())
                put(Signal.SOH_PCT, snap.sohPercent?.toDouble())
                put(Signal.PACK_TEMP_C, snap.rawReadings["pack_temp_c"]?.toDoubleOrNull())
            }
            if (real || CarPropertyField.STEERING in snap.carPropertyFields) put(Signal.STEERING_DEG, snap.steeringAngleDeg?.let { abs(it).toDouble() })
            put(Signal.OUTSIDE_TEMP_C, outsideTempC)
            put(Signal.GRADE_PCT, gradePct)
            put(Signal.DECEL_MS2, decelMs2)
            val gear = snap.gear.takeIf { (real || CarPropertyField.GEAR in snap.carPropertyFields) && it != Gear.UNKNOWN }
            return AutomationSignals(
                nowMs, epochDay, dayOfWeek, minuteOfDay, v, gear,
                s.gps?.latitude, s.gps?.longitude, s.gps?.accuracyM,
            )
        }
    }
}

/** Ayrık olaylar (sinyal değişimi dışında). */
sealed interface AutomationEvent {
    data class ButtonPress(val flowId: String) : AutomationEvent
    /** [source] APP ya da VEHICLE (ANY gönderilmez). */
    data class Startup(val source: StartupSource) : AutomationEvent
    data class MediaKeyEvent(val key: MediaKey, val press: Press) : AutomationEvent
}

fun interface PlaceResolver {
    /** Ev / İş koordinatı; kayıtlı değilse null. */
    fun resolve(ref: String): Pair<Double, Double>?
}

/**
 * Saf değerlendirme motoru. Durum: önceki sinyaller, eşik "kurulu" bayrakları, geofence içinde/dışında, son çalışma.
 * İş parçacığı güvenli değildir: tek bir eşyordamdan (çalıştırıcı) çağrılır.
 *
 * Kurallar:
 *  - Akış: tetiklerden HERHANGİ BİRİ + koşulların HEPSİ → çalışır. Pasif akış hiç çalışmaz.
 *  - Kenar tetikleri (pil, eşik, vites, geofence) ilk örnekte yalnız taban çizgisi kurar: uygulama açılışında
 *    zaten %80'deyken "%80 olunca" çalışmaz. Eşik geçtikten sonra histerezis kadar geri dönmeden yeniden kurulmaz.
 *  - Konum: doğruluk ≤ [MAX_GEOFENCE_ACCURACY_M] değilse geofence durumu değişmez; çıkış için yarıçap + pay gerekir.
 *  - Saat: önceki ve şimdiki örnek arasında hedef dakika geçildiyse (≤ [TIME_CATCHUP_MIN] dk gecikmeyle) günde bir kez.
 *  - Yeniden çalışma aralığı: otomatik tetiklerde [AutomationFlow.cooldownSec]; düğmede yalnız [BUTTON_DEBOUNCE_MS].
 */
class AutomationEngine(private val places: PlaceResolver = PlaceResolver { null }) {
    companion object {
        const val MAX_GEOFENCE_ACCURACY_M = 60f
        const val MAX_CONDITION_ACCURACY_M = 150f
        const val TIME_CATCHUP_MIN = 10
        const val BUTTON_DEBOUNCE_MS = 1_000L

        fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
            return 2 * r * atan2(sqrt(a), sqrt(1 - a))
        }

        fun exitMargin(radiusM: Int): Double = maxOf(30.0, radiusM * 0.2)
    }

    data class Fire(val flow: AutomationFlow, val trigger: Trigger, val reason: String)
    data class Skip(val flow: AutomationFlow, val reason: String)
    data class Result(val fires: List<Fire> = emptyList(), val skips: List<Skip> = emptyList())

    private var prev: AutomationSignals? = null
    private val armed = HashMap<String, Boolean>()
    private val inside = HashMap<String, Boolean>()
    private val timeFired = HashMap<String, Long>()
    private val lastRun = HashMap<String, Long>()

    fun lastRunMs(flowId: String): Long? = lastRun[flowId]

    /** Akışlar değişince eski akışların durumunu at (kimlik#indeks anahtarları). */
    fun retain(flows: List<AutomationFlow>) {
        val ids = flows.map { it.id }.toSet()
        fun MutableMap<String, *>.prune() { keys.removeAll { it.substringBefore('#') !in ids } }
        armed.prune(); inside.prune(); timeFired.prune(); lastRun.keys.retainAll(ids)
    }

    /** Akış kaydedilince (tetik değişmiş olabilir) o akışın kenar durumunu sıfırla. */
    fun resetFlow(id: String) {
        listOf(armed, inside, timeFired).forEach { m -> m.keys.removeAll { it.substringBefore('#') == id } }
    }

    fun markRun(flowId: String, nowMs: Long) { lastRun[flowId] = nowMs }

    /** Sürekli sinyaller (≈1 Hz). */
    fun onSignals(flows: List<AutomationFlow>, s: AutomationSignals): Result {
        val p = prev
        val fires = ArrayList<Fire>()
        val skips = ArrayList<Skip>()
        for (f in flows) {
            var hit: Pair<Trigger, String>? = null
            f.triggers.forEachIndexed { i, t ->
                val key = "${f.id}#$i"
                // Tüm tetiklerin durumu her örnekte güncellenir (ilk eşleşmede durmaz: taban çizgileri kayıp olmasın).
                val why = edge(key, t, p, s)
                if (why != null && hit == null) hit = t to why
            }
            val h = hit ?: continue
            if (!f.enabled) continue
            val last = lastRun[f.id]
            if (last != null && s.nowMs - last < f.cooldownSec * 1000L) {
                skips += Skip(f, "Yeniden çalışma aralığı dolmadı"); continue
            }
            val failed = failedCondition(f, s)
            if (failed != null) { skips += Skip(f, "Koşul sağlanmadı: $failed"); continue }
            fires += Fire(f, h.first, h.second)
            lastRun[f.id] = s.nowMs
        }
        prev = s
        return Result(fires, skips)
    }

    /** Ayrık olay. [s] null ise (henüz örnek yok) koşullu akışlar çalışmaz. */
    fun onEvent(flows: List<AutomationFlow>, e: AutomationEvent, s: AutomationSignals?, nowMs: Long): Result {
        val fires = ArrayList<Fire>()
        val skips = ArrayList<Skip>()
        for (f in flows) {
            val t = f.triggers.firstOrNull { matches(it, e, f) } ?: continue
            if (!f.enabled) { if (e is AutomationEvent.ButtonPress) skips += Skip(f, "Akış pasif"); continue }
            val last = lastRun[f.id]
            val gap = if (e is AutomationEvent.ButtonPress) BUTTON_DEBOUNCE_MS else f.cooldownSec * 1000L
            if (last != null && nowMs - last < gap) { skips += Skip(f, "Yeniden çalışma aralığı dolmadı"); continue }
            val failed = if (f.conditions.isEmpty()) null else if (s == null) "araç verisi henüz yok" else failedCondition(f, s)
            if (failed != null) { skips += Skip(f, "Koşul sağlanmadı: $failed"); continue }
            fires += Fire(f, t, AutomationText.trigger(t))
            lastRun[f.id] = nowMs
        }
        return Result(fires, skips)
    }

    /** Bu olayı dinleyen etkin bir akış var mı (direksiyon tuşunu sistemden almak için). */
    fun listens(flows: List<AutomationFlow>, key: MediaKey): Boolean =
        flows.any { f -> f.enabled && f.triggers.any { it is Trigger.MediaKeyPress && it.key == key } }

    private fun matches(t: Trigger, e: AutomationEvent, f: AutomationFlow): Boolean = when (e) {
        is AutomationEvent.ButtonPress -> t is Trigger.Button && f.id == e.flowId
        is AutomationEvent.Startup -> t is Trigger.Startup && (t.source == StartupSource.ANY || t.source == e.source)
        is AutomationEvent.MediaKeyEvent -> t is Trigger.MediaKeyPress && t.key == e.key && t.press == e.press
    }

    // ---- kenar algılama

    private fun edge(key: String, t: Trigger, p: AutomationSignals?, s: AutomationSignals): String? = when (t) {
        is Trigger.Battery -> crossing(key, s.values[Signal.SOC_PCT], t.percent.toDouble(), t.direction, Signal.SOC_PCT.hysteresis)
            ?.let { AutomationText.trigger(t) }
        is Trigger.Threshold -> crossing(key, s.values[t.signal], t.value, t.direction, t.signal.hysteresis)
            ?.let { "${AutomationText.trigger(t)} (${AutomationText.num(it)} ${t.signal.unit})" }
        is Trigger.GearChange -> {
            val before = p?.gear
            if (before != null && s.gear == t.to && before != t.to) AutomationText.trigger(t) else null
        }
        is Trigger.Geofence -> geofence(key, t, s)
        is Trigger.Time -> time(key, t, p, s)
        else -> null
    }

    /** Eşik geçişi (histerezisli). Döndürülen: geçişteki değer. */
    private fun crossing(key: String, v: Double?, th: Double, dir: Direction, hyst: Double): Double? {
        v ?: return null
        val rearm = if (dir == Direction.UP) v < th - hyst else v > th + hyst
        val reached = if (dir == Direction.UP) v >= th else v <= th
        val a = armed[key]
        if (a == null) { armed[key] = !reached; return null }  // taban çizgisi: eşiğin öbür yanındaysa kurulu
        if (rearm) { armed[key] = true; return null }
        if (a && reached) { armed[key] = false; return v }
        return null
    }

    private fun placeOf(spec: PlaceSpec): Pair<Double, Double>? = when (spec.ref) {
        PlaceSpec.CUSTOM -> if (spec.lat != null && spec.lon != null) spec.lat to spec.lon else null
        else -> places.resolve(spec.ref)
    }

    private fun geofence(key: String, t: Trigger.Geofence, s: AutomationSignals): String? {
        val lat = s.lat ?: return null
        val lon = s.lon ?: return null
        if ((s.accuracyM ?: Float.MAX_VALUE) > MAX_GEOFENCE_ACCURACY_M) return null
        val (plat, plon) = placeOf(t.place) ?: return null
        val d = distanceM(lat, lon, plat, plon)
        val r = t.place.radiusM.toDouble()
        val now = when {
            d <= r -> true
            d > r + exitMargin(t.place.radiusM) -> false
            else -> return null  // ara bölge: durum değişmez
        }
        val was = inside.put(key, now) ?: return null  // taban çizgisi
        return if (was != now && now == t.enter) AutomationText.trigger(t) else null
    }

    private fun time(key: String, t: Trigger.Time, p: AutomationSignals?, s: AutomationSignals): String? {
        if (t.days.isNotEmpty() && s.dayOfWeek !in t.days) return null
        val target = t.minuteOfDay
        val stamp = s.epochDay * 1440 + target
        if (timeFired[key] == stamp) return null
        val late = s.minuteOfDay - target
        if (late < 0 || late > TIME_CATCHUP_MIN) return null
        // Önceki örnek hedeften önceyse çalış; örnek yoksa (açılış) yalnız tam hedef dakikasındaysak.
        val crossed = when {
            p == null -> late == 0
            p.epochDay < s.epochDay -> true
            else -> p.minuteOfDay < target
        }
        if (!crossed) return null
        timeFired[key] = stamp
        return AutomationText.trigger(t)
    }

    // ---- koşullar

    /** İlk sağlanmayan koşulun açıklaması; hepsi sağlanıyorsa null. */
    fun failedCondition(f: AutomationFlow, s: AutomationSignals): String? {
        for (c in f.conditions) {
            val ok = when (c) {
                is Condition.Range -> {
                    val v = s.values[c.signal]
                    if (v == null) return "${c.signal.label} verisi yok ya da doğrulanmamış"
                    (c.min == null || v >= c.min) && (c.max == null || v <= c.max)
                }
                is Condition.TimeRange -> inTimeRange(s.minuteOfDay, c.fromMin, c.toMin)
                is Condition.Location -> {
                    val lat = s.lat; val lon = s.lon
                    if (lat == null || lon == null || (s.accuracyM ?: Float.MAX_VALUE) > MAX_CONDITION_ACCURACY_M) return "konum yok"
                    val pl = placeOf(c.place) ?: return "${c.place.label} kayıtlı değil"
                    (distanceM(lat, lon, pl.first, pl.second) <= c.place.radiusM) == c.inside
                }
                is Condition.GearIn -> {
                    val g = s.gear ?: return "vites verisi yok ya da doğrulanmamış"
                    g in c.gears
                }
            }
            if (!ok) return AutomationText.condition(c)
        }
        return null
    }

    fun inTimeRange(m: Int, from: Int, to: Int): Boolean = when {
        from == to -> true
        from < to -> m in from until to
        else -> m >= from || m < to
    }
}

/**
 * Fren yavaşlaması (m/s², pozitif = yavaşlıyor) GPS hızından: ~1 sn'lik pencerede hız farkı.
 * Ani GPS sıçramalarına karşı 0.5–2.5 sn aralığı dışındaki örnek çiftleri kullanılmaz.
 */
class DecelEstimator {
    private val buf = ArrayDeque<Pair<Long, Double>>()
    fun onSample(timeMs: Long, speedKmh: Double): Double? {
        buf.addLast(timeMs to speedKmh / 3.6)
        while (buf.isNotEmpty() && timeMs - buf.first().first > 2_500) buf.removeFirst()
        val ref = buf.firstOrNull { timeMs - it.first in 500..2_500 } ?: return null
        val dt = (timeMs - ref.first) / 1000.0
        val d = (ref.second - speedKmh / 3.6) / dt
        return d.coerceIn(0.0, 15.0)
    }
    fun reset() = buf.clear()
}

/**
 * Yaklaşık yol eğimi (%) GPS rakımından: en az [windowM] yol boyunca rakım farkı / yatay mesafe, yumuşatılmış.
 * GPS rakımı ±10 m sapabilir; bu yüzden yalnız eşik tetikleri için "yaklaşık" etiketlidir.
 */
class GradeEstimator(private val windowM: Double = 150.0) {
    private var anchor: Triple<Double, Double, Double>? = null
    private var travelled = 0.0
    private var last: Pair<Double, Double>? = null
    var grade: Double? = null
        private set

    fun onSample(lat: Double, lon: Double, altitudeM: Double?, speedKmh: Float, accuracyM: Float): Double? {
        if (altitudeM == null || accuracyM > 20f || speedKmh < 15f) { last = null; anchor = null; travelled = 0.0; return grade }
        val l = last
        if (l != null) travelled += AutomationEngine.distanceM(l.first, l.second, lat, lon)
        last = lat to lon
        val a = anchor
        if (a == null) { anchor = Triple(lat, lon, altitudeM); travelled = 0.0; return grade }
        if (travelled >= windowM) {
            val g = ((altitudeM - a.third) / travelled * 100.0).coerceIn(-30.0, 30.0)
            grade = grade?.let { it * 0.5 + g * 0.5 } ?: g
            anchor = Triple(lat, lon, altitudeM)
            travelled = 0.0
        }
        return grade
    }
}

/**
 * Direksiyon medya tuşu: kısa / uzun basış ayrımı. Uzun basış, tuş bırakılmadan [longMs] sonra (ya da sistemin
 * tekrar olayıyla) bir kez bildirilir; kısa basış bırakınca.
 */
class MediaKeyClassifier(private val longMs: Long = 600) {
    private val downAt = HashMap<MediaKey, Long>()
    private val longSent = HashSet<MediaKey>()

    /** ACTION_DOWN (tekrarlar dahil). Uzun basış eşiği geçildiyse LONG. */
    fun onDown(key: MediaKey, timeMs: Long, repeatCount: Int): Press? {
        if (repeatCount == 0 || key !in downAt) { downAt[key] = timeMs; longSent.remove(key) }
        val start = downAt[key] ?: timeMs
        if (key !in longSent && (timeMs - start >= longMs)) { longSent += key; return Press.LONG }
        return null
    }

    /** ACTION_UP: uzun gönderilmediyse SHORT (bırakışta süre de kontrol edilir). */
    fun onUp(key: MediaKey, timeMs: Long): Press? {
        val start = downAt.remove(key) ?: return null
        val wasLong = longSent.remove(key)
        return when {
            wasLong -> null
            timeMs - start >= longMs -> Press.LONG
            else -> Press.SHORT
        }
    }
}

/** Mesaj metnindeki yer tutucular: {saat} {pil} {hiz} {sicaklik} {menzil}. Doğrulanmamış değer "—". */
object TextTemplate {
    fun render(text: String, s: AutomationSignals?): String {
        fun v(k: Signal, unit: String) = s?.values?.get(k)?.let { "${Math.round(it)}$unit" } ?: "—"
        return text
            .replace("{saat}", s?.let { AutomationText.hm(it.minuteOfDay) } ?: "—")
            .replace("{pil}", s?.values?.get(Signal.SOC_PCT)?.let { "%${Math.round(it)}" } ?: "—")
            .replace("{hiz}", v(Signal.SPEED_KMH, " km/s"))
            .replace("{sicaklik}", v(Signal.OUTSIDE_TEMP_C, "°"))
            .replace("{menzil}", v(Signal.RANGE_KM, " km"))
    }
}
