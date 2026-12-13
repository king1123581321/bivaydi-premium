package com.bivaydi.premium.core.vehicle.dashcam

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Nöbetçi saf kuralları (Android'siz, birim testli): güvenli yerler, batarya koruması, çalışma kapısı,
 * tespitten tetik süzgeci (park hâlindeki sabit araçlar sürekli uyarı üretmesin), kamera sırası.
 */

data class GeoPoint(val lat: Double, val lon: Double) {
    companion object {
        private val PATTERN = Regex("""^\s*(-?\d{1,3}(?:\.\d+)?)\s*[,; ]\s*(-?\d{1,3}(?:\.\d+)?)\s*$""")

        /** "41.0151,28.9795" biçimi (AppSettings.homePlace/workPlace ile aynı). Geçersiz ya da (0,0) → null. */
        fun parse(s: String?): GeoPoint? {
            val m = PATTERN.matchEntire(s ?: return null) ?: return null
            val lat = m.groupValues[1].toDoubleOrNull() ?: return null
            val lon = m.groupValues[2].toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || (lat == 0.0 && lon == 0.0)) return null
            return GeoPoint(lat, lon)
        }

        fun distanceM(a: GeoPoint, b: GeoPoint): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(b.lat - a.lat)
            val dLon = Math.toRadians(b.lon - a.lon)
            val h = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
            return 2 * r * atan2(sqrt(h), sqrt(1 - h))
        }
    }
}

data class SafePlace(val name: String, val point: GeoPoint)

object SafePlaces {
    /** [at] konumu herhangi bir güvenli yerin [radiusM] yarıçapı içindeyse o yer (GPS doğruluğu kadar pay verilmez). */
    fun inside(places: List<SafePlace>, at: GeoPoint?, radiusM: Double): SafePlace? {
        val p = at ?: return null
        return places.filter { GeoPoint.distanceM(it.point, p) <= radiusM }
            .minByOrNull { GeoPoint.distanceM(it.point, p) }
    }
}

data class BatteryVerdict(val allowed: Boolean, val reason: String?)

/**
 * Batarya koruması. Doğrulanmış SoC varsa eşik altı → durur. SoC doğrulanmamışsa (demo/okunamıyor) koruma
 * süreyle sınırlanır: nöbetçi en çok [unverifiedMaxMs] çalışır.
 */
object BatteryGuard {
    fun evaluate(
        socPercent: Float?,
        socVerified: Boolean,
        thresholdPercent: Float,
        armedSinceMs: Long?,
        nowMs: Long,
        unverifiedMaxMs: Long,
    ): BatteryVerdict {
        if (socVerified && socPercent != null && socPercent in 0f..100f) {
            return if (socPercent < thresholdPercent) {
                BatteryVerdict(false, "Batarya %${socPercent.toInt()} < eşik %${thresholdPercent.toInt()}: nöbetçi durdu")
            } else BatteryVerdict(true, null)
        }
        val since = armedSinceMs ?: return BatteryVerdict(true, null)
        val elapsed = nowMs - since
        return if (elapsed >= unverifiedMaxMs) {
            BatteryVerdict(false, "Batarya okunamıyor; süre sınırı (${unverifiedMaxMs / 3_600_000} sa) doldu: nöbetçi durdu")
        } else BatteryVerdict(true, null)
    }
}

enum class SentryActivity(val label: String) {
    OFF("Kapalı"),
    NOT_PARKED("Park bekleniyor"),
    SAFE_PLACE("Güvenli yerde: bekliyor"),
    LOW_BATTERY("Batarya koruması"),
    NO_CAMERA("Kamera yok"),
    WATCHING("İzliyor"),
}

data class SentryGateInput(
    val armed: Boolean,
    val parked: Boolean,
    val location: GeoPoint?,
    val safePlaces: List<SafePlace>,
    val safeRadiusM: Double,
    val battery: BatteryVerdict,
    val hasCamera: Boolean,
)

data class SentryGateResult(val activity: SentryActivity, val detail: String) {
    val watching: Boolean get() = activity == SentryActivity.WATCHING
}

object SentryGate {
    fun evaluate(i: SentryGateInput): SentryGateResult {
        if (!i.armed) return SentryGateResult(SentryActivity.OFF, "Nöbetçi kapalı")
        if (!i.parked) return SentryGateResult(SentryActivity.NOT_PARKED, "Araç park hâlinde değil")
        if (!i.battery.allowed) return SentryGateResult(SentryActivity.LOW_BATTERY, i.battery.reason ?: "Batarya koruması")
        SafePlaces.inside(i.safePlaces, i.location, i.safeRadiusM)?.let {
            return SentryGateResult(SentryActivity.SAFE_PLACE, "${it.name} yakınında (${i.safeRadiusM.toInt()} m): nöbetçi çalışmıyor")
        }
        if (!i.hasCamera) return SentryGateResult(SentryActivity.NO_CAMERA, "Erişilebilen kamera yok; yalnız darbe algısı")
        val loc = if (i.location == null && i.safePlaces.isNotEmpty()) " · konum bilinmiyor, güvenli yer denetlenemedi" else ""
        return SentryGateResult(SentryActivity.WATCHING, "İzliyor$loc")
    }
}

/** Süzgecin ürettiği tetik. */
data class SentryTrigger(val timeMs: Long, val detection: SentryDetection)

/**
 * Kare kare tespitlerden "yeni bir şey geldi" tetiği üretir:
 *  - güven < [minScore] ya da kutu alanı < [minArea] (çok uzak/küçük) elenir; etiket [enabled] içinde olmalı,
 *  - aynı etiket + IoU ≥ 0,3 ile izlenir; tetik için en az [minHits] karede görülmeli (tek karelik yanlış alarm yok),
 *  - kurulduktan sonraki [warmupMs] içinde görülenler ve [staticAfterMs] boyunca yerinden oynamayanlar ARKA PLAN
 *    sayılır (park etmiş komşu araçlar); arka plan kutusuyla IoU ≥ 0,5 örtüşen tespit tetiklemez,
 *  - aynı etiket için iki tetik arası en az [cooldownMs].
 */
class SentryTriggerFilter(
    private val minScore: Float = 0.5f,
    private val minArea: Float = 0.004f,
    private val minHits: Int = 2,
    private val warmupMs: Long = 5_000L,
    private val staticAfterMs: Long = 30_000L,
    private val staticMoveMax: Float = 0.05f,
    private val lostMs: Long = 3_000L,
    private val backgroundMemoryMs: Long = 10 * 60_000L,
    private val cooldownMs: Long = 60_000L,
) {
    private class Track(
        val label: SentryLabel,
        var box: NormBox,
        val startBox: NormBox,
        val firstSeen: Long,
        var lastSeen: Long,
        var hits: Int,
        var background: Boolean,
        var fired: Boolean = false,
    )

    private val tracks = ArrayList<Track>()
    private val lastFire = HashMap<SentryLabel, Long>()
    private var armedAt: Long? = null

    var enabled: Set<SentryLabel> = SentryLabel.entries.toSet()

    fun reset(nowMs: Long) {
        tracks.clear()
        lastFire.clear()
        armedAt = nowMs
    }

    /** İzlenen arka plan nesnesi sayısı (tanılama). */
    val backgroundCount: Int get() = tracks.count { it.background }

    fun feed(nowMs: Long, detections: List<SentryDetection>): List<SentryTrigger> {
        val start = armedAt ?: nowMs.also { armedAt = it }
        val warm = nowMs - start < warmupMs
        val out = ArrayList<SentryTrigger>()
        val used = HashSet<Track>()
        for (d in detections.sortedByDescending { it.score }) {
            if (d.label !in enabled || d.score < minScore || d.box.area < minArea) continue
            // Arka plan örtüşmesi: bilinen sabit nesnenin yeniden algılanması.
            val bg = tracks.firstOrNull { it.background && it.label == d.label && it.box.iou(d.box) >= 0.5f }
            if (bg != null) { bg.lastSeen = nowMs; used += bg; continue }
            val t = tracks.filter { !it.background && it.label == d.label && it !in used }
                .maxByOrNull { it.box.iou(d.box) }?.takeIf { it.box.iou(d.box) >= 0.3f }
            val track = if (t != null) {
                t.box = d.box; t.lastSeen = nowMs; t.hits++; t
            } else {
                Track(d.label, d.box, d.box, nowMs, nowMs, 1, background = warm).also { tracks += it }
            }
            used += track
            if (!track.background && nowMs - track.firstSeen >= staticAfterMs &&
                distance(track.box, track.startBox) < staticMoveMax
            ) track.background = true
            if (!track.background && !track.fired && track.hits >= minHits) {
                val last = lastFire[d.label]
                track.fired = true
                if (last == null || nowMs - last >= cooldownMs) {
                    lastFire[d.label] = nowMs
                    out += SentryTrigger(nowMs, d)
                }
            }
        }
        tracks.removeAll { nowMs - it.lastSeen > (if (it.background) backgroundMemoryMs else lostMs) }
        return out
    }

    private fun distance(a: NormBox, b: NormBox): Float {
        val dx = a.centerX - b.centerX
        val dy = a.centerY - b.centerY
        return sqrt(dx * dx + dy * dy)
    }
}

/**
 * Nöbetçide birden çok kamera seçildiyse ve aynı anda açılamıyorsa sırayla izleme: her kamera [dwellMs] kadar;
 * tetikten sonra [holdAfterTriggerMs] boyunca aynı kamerada kalınır (klip kesilmesin).
 */
class CameraCycle(private val dwellMs: Long = 20_000L, private val holdAfterTriggerMs: Long = 30_000L) {
    private var index = 0
    private var since = Long.MIN_VALUE
    private var holdUntil = Long.MIN_VALUE

    fun current(cameras: List<String>, nowMs: Long): String? {
        if (cameras.isEmpty()) return null
        if (since == Long.MIN_VALUE) since = nowMs
        if (index >= cameras.size) index = 0
        if (cameras.size > 1 && nowMs >= holdUntil && nowMs - since >= dwellMs) {
            index = (index + 1) % cameras.size
            since = nowMs
        }
        return cameras[index]
    }

    fun onTrigger(nowMs: Long) { holdUntil = nowMs + holdAfterTriggerMs }

    fun reset() { index = 0; since = Long.MIN_VALUE; holdUntil = Long.MIN_VALUE }
}

/** Seçilen kamera kümesinin dürüst durum metni. */
object CameraSetPolicy {
    /**
     * [available] Camera2 listesi, [concurrent] cihazın bildirdiği eşzamanlı kombinasyonlar (API 30+; boşsa bilinmiyor).
     * Bu sürüm aynı anda TEK oturum açar: sürüşte birincil kamera kaydedilir, nöbetçide seçilenler sırayla izlenir.
     */
    fun describe(selected: List<String>, available: List<String>, concurrent: List<Set<String>>): String {
        val usable = selected.filter { it in available }
        val missing = selected.filter { it !in available }
        if (available.isEmpty()) return "Camera2 ile erişilebilen kamera yok. DiLink araç kameralarını sistem tutabilir; dashcam ve nöbetçi görüntüsü çalışmaz (darbe algısı sürer)."
        if (usable.isEmpty()) return "Seçili kamera erişilebilir değil; ilk kamera (#${available.first()}) kullanılacak."
        val miss = if (missing.isNotEmpty()) " Erişilemeyen: ${missing.joinToString { "#$it" }}." else ""
        if (usable.size == 1) return "Kamera #${usable.first()} kaydedilir.$miss"
        val together = concurrent.any { set -> usable.all { it in set } }
        val conc = when {
            concurrent.isEmpty() -> "Cihaz eşzamanlı kamera listesi bildirmiyor."
            together -> "Cihaz bu ${usable.size} kamerayı aynı anda açabileceğini bildiriyor; bu sürüm yine de tek oturum kullanır."
            else -> "Cihaz bu kameraları aynı anda açamıyor."
        }
        return "Sürüşte birincil kamera (#${usable.first()}) kaydedilir; nöbetçide ${usable.size} kamera sırayla (her biri ≈20 sn) izlenir. $conc$miss"
    }
}
