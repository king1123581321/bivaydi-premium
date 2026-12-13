package com.bivaydi.premium.core.vehicle.dashcam

import com.bivaydi.premium.core.vehicle.model.Gear
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/*
 * Dashcam saf kuralları (Android'siz, birim testli): park algısı, kayıt modu, klip boyutu, döngüsel kota,
 * olay anında hangi kliplerin korunacağı, sert fren algısı, dosya adı ve olay günlüğü biçimi.
 */

/**
 * Park mı? Vites gerçekten okunuyorsa (demo değil ya da CarProperty GEAR alanı geliyorsa) P = park, diğerleri sürüş.
 * Vites güvenilir değilse GPS hızıyla histerezis: [stillMs] boyunca < [stillKmh] → park; > [moveKmh] → sürüş.
 * Hız da yoksa önceki karar korunur (ilk karar: park değil).
 */
class ParkedDetector(
    private val stillKmh: Float = 2f,
    private val moveKmh: Float = 8f,
    private val stillMs: Long = 60_000L,
) {
    var parked: Boolean = false
        private set
    private var stillSince: Long? = null

    fun update(nowMs: Long, gear: Gear?, gearTrusted: Boolean, speedKmh: Float?): Boolean {
        if (gearTrusted && gear != null && gear != Gear.UNKNOWN) {
            parked = gear == Gear.P
            stillSince = if (parked) nowMs else null
            return parked
        }
        val v = speedKmh ?: return parked
        when {
            v > moveKmh -> { parked = false; stillSince = null }
            v < stillKmh -> {
                val since = stillSince ?: nowMs.also { stillSince = it }
                if (nowMs - since >= stillMs) parked = true
            }
            else -> stillSince = null
        }
        return parked
    }

    fun reset() { parked = false; stillSince = null }
}

object RecordModePolicy {
    fun shouldRecord(enabled: Boolean, mode: RecordMode, parked: Boolean): Boolean =
        enabled && when (mode) {
            RecordMode.DRIVING -> !parked
            RecordMode.PARKED -> parked
            RecordMode.ALWAYS -> true
        }
}

object ClipSizing {
    /** Kare boyutuna göre hedef bit hızı (H.264): 1080p 10, 720p 6, daha küçük 3 Mbps; HEVC %35 daha az. */
    fun bitRateFor(width: Int, height: Int, hevc: Boolean): Int {
        val px = width.toLong() * height
        val base = when {
            px >= 1920L * 1080 -> 10_000_000
            px >= 1280L * 720 -> 6_000_000
            else -> 3_000_000
        }
        return if (hevc) (base * 0.65).toInt() else base
    }

    /**
     * MediaRecorder bölmesi dosya boyutuyla yapılır (`setNextOutputFile` yalnız MAX_FILESIZE_APPROACHING olayında
     * kesintisizdir). Klip süresi ≈ [clip] olsun diye bit hızından bayt hesaplanır (+%8 kapsayıcı payı), en az 1 MB.
     */
    fun segmentBytes(clip: ClipLength, bitRate: Int): Long =
        (bitRate.toLong() * clip.seconds / 8L * 108L / 100L).coerceAtLeast(1L shl 20)
}

/** Döngüsel temizlik planı. */
data class PrunePlan(
    val delete: List<String>,
    val usedAfterBytes: Long,
    val protectedBytes: Long,
    /** Korunan klipler kotanın tamamını dolduruyor: yeni kayıt için yer açılamaz (kullanıcı silmeli). */
    val overQuota: Boolean,
    /** Korunan klipler kotanın yarısından fazlası (uyarı). */
    val protectedHeavy: Boolean,
)

object LoopStoragePlanner {
    const val MIN_FREE_BYTES = 512L * 1024 * 1024

    /**
     * En eski KORUNMAYAN klipten başlayarak siler; korunan klipler ve [keep] (yazılan/bekleyen) asla silinmez.
     * Hedef: toplam ≤ [quotaBytes] ve (biliniyorsa) boş alan ≥ [minFreeBytes].
     */
    fun plan(
        clips: List<ClipMeta>,
        quotaBytes: Long,
        keep: Set<String> = emptySet(),
        freeBytes: Long? = null,
        minFreeBytes: Long = MIN_FREE_BYTES,
    ): PrunePlan {
        var used = clips.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val protectedBytes = clips.filter { it.protected }.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        var needFree = if (freeBytes != null && freeBytes < minFreeBytes) minFreeBytes - freeBytes else 0L
        val out = ArrayList<String>()
        for (c in clips.sortedWith(compareBy<ClipMeta> { it.startedMs }.thenBy { it.name })) {
            if (used <= quotaBytes && needFree <= 0L) break
            if (c.protected || c.id in keep) continue
            out += c.id
            used -= c.sizeBytes.coerceAtLeast(0L)
            needFree -= c.sizeBytes.coerceAtLeast(0L)
        }
        return PrunePlan(
            delete = out,
            usedAfterBytes = used,
            protectedBytes = protectedBytes,
            overQuota = protectedBytes >= quotaBytes || (used > quotaBytes),
            protectedHeavy = quotaBytes > 0 && protectedBytes * 2 > quotaBytes,
        )
    }
}

/** Olay anında korunacak klipler. */
data class ProtectSelection(val clipIds: Set<String>, val alsoNext: Boolean)

object ClipProtection {
    /**
     * [eventMs] anını içeren klip korunur. Olay klibin ilk [preRollMs]'i içindeyse bir önceki klip de (olay öncesi
     * görüntü) korunur. Olay açık (yazılan) klibin sonuna [postRollMs]'den yakınsa sıradaki klip de korunmalı
     * ([ProtectSelection.alsoNext]). [currentId] şu an yazılan klip; [nominalMs] klip uzunluğu.
     */
    fun select(
        clips: List<ClipMeta>,
        eventMs: Long,
        currentId: String?,
        nominalMs: Long,
        preRollMs: Long = 10_000L,
        postRollMs: Long = 10_000L,
    ): ProtectSelection {
        val sorted = clips.sortedBy { it.startedMs }
        val idx = sorted.indexOfLast { it.startedMs <= eventMs }
        if (idx < 0) return ProtectSelection(setOfNotNull(currentId), false)
        val hit = sorted[idx]
        val ids = linkedSetOf(hit.id)
        if (eventMs - hit.startedMs < preRollMs && idx > 0) ids += sorted[idx - 1].id
        val alsoNext = hit.id == currentId && (hit.startedMs + nominalMs - eventMs) < postRollMs
        return ProtectSelection(ids, alsoNext)
    }
}

/** Sert fren olayı. [source] "hız" (GPS/araç hızı düşüşü) ya da "ivme" (ivmeölçer). */
data class BrakeEvent(val timeMs: Long, val source: String, val decelMs2: Float, val fromKmh: Float)

/**
 * Sert fren algısı (iki bağımsız yol, ikisi de aracın gerçekten yavaşlamasını şart koşar):
 *  1) Hız düşüşü: son [windowMs] içinde en yüksek hızdan bugüne Δv ≥ [minDropKmh] ve ortalama yavaşlama ≥ eşik.
 *  2) İvme: doğrusal ivme büyüklüğü ≥ eşik × 1,2, en az [sustainMs] sürer VE hız son 1,5 sn'de ≥ 3 km/sa düştü
 *     (çukur/kasis gibi kısa dikey darbeler elenir; hız yoksa ivme yolu tetiklemez).
 * Başlangıç hızı ≥ [minSpeedKmh]; iki olay arası en az [refractoryMs].
 */
class HardBrakeDetector(
    thresholdMs2: Float = 6f,
    private val minSpeedKmh: Float = 20f,
    private val minDropKmh: Float = 12f,
    private val windowMs: Long = 1_500L,
    private val sustainMs: Long = 200L,
    private val refractoryMs: Long = 15_000L,
) {
    var thresholdMs2: Float = thresholdMs2
        private set
    private val speeds = ArrayDeque<Pair<Long, Float>>()
    private var accelAboveSince: Long? = null
    private var peakAccel = 0f
    private var lastEventMs = Long.MIN_VALUE / 2

    /** 0 (az hassas, 8 m/s²) .. 1 (çok hassas, 4 m/s²). */
    fun applySensitivity(s: Float) {
        thresholdMs2 = 8f - 4f * s.coerceIn(0f, 1f)
    }

    fun onSpeed(nowMs: Long, speedKmh: Float): BrakeEvent? {
        if (speedKmh.isNaN() || speedKmh < 0f) return null
        speeds.addLast(nowMs to speedKmh)
        while (speeds.isNotEmpty() && nowMs - speeds.first().first > windowMs + 1_000L) speeds.removeFirst()
        if (nowMs - lastEventMs < refractoryMs) return null
        val inWindow = speeds.filter { nowMs - it.first <= windowMs }
        val peak = inWindow.maxByOrNull { it.second } ?: return null
        if (peak.second < minSpeedKmh) return null
        val drop = peak.second - speedKmh
        val dtS = (nowMs - peak.first) / 1000f
        if (drop < minDropKmh || dtS <= 0.2f) return null
        val decel = drop / 3.6f / dtS
        if (decel < thresholdMs2) return null
        lastEventMs = nowMs
        return BrakeEvent(nowMs, "hız", decel, peak.second)
    }

    fun onAccel(nowMs: Long, linearMagnitudeMs2: Float): BrakeEvent? {
        if (linearMagnitudeMs2.isNaN()) return null
        if (linearMagnitudeMs2 < thresholdMs2 * 1.2f) { accelAboveSince = null; peakAccel = 0f; return null }
        val since = accelAboveSince ?: nowMs.also { accelAboveSince = it }
        peakAccel = maxOf(peakAccel, linearMagnitudeMs2)
        if (nowMs - since < sustainMs || nowMs - lastEventMs < refractoryMs) return null
        // Hız gerçekten düşüyor mu?
        val recent = speeds.filter { nowMs - it.first <= 1_500L }
        if (recent.size < 2) return null
        val maxV = recent.maxOf { it.second }
        val nowV = recent.last().second
        if (maxV < minSpeedKmh || maxV - nowV < 3f) return null
        lastEventMs = nowMs
        accelAboveSince = null
        return BrakeEvent(nowMs, "ivme", peakAccel, maxV)
    }

    fun reset() { speeds.clear(); accelAboveSince = null; peakAccel = 0f; lastEventMs = Long.MIN_VALUE / 2 }
}

/** Klip/anlık görüntü dosya adları: `bivaydi_20261207_142233_k0.mp4` (yerel saat, kamera kimliği). */
object ClipNaming {
    const val RELATIVE_DIR = "Movies/bivaydi"
    const val SNAPSHOT_DIR = "Pictures/bivaydi"
    private val NAME = Regex("""^bivaydi_(\d{8}_\d{6})(?:_\d{3})?_k([A-Za-z0-9]+)\.(mp4|jpg)$""")

    private fun fmt(tz: TimeZone) = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).apply { timeZone = tz }

    fun clipName(startMs: Long, cameraId: String, tz: TimeZone = TimeZone.getDefault()): String =
        "bivaydi_${fmt(tz).format(startMs)}_${(startMs % 1000).toString().padStart(3, '0')}_k${safeCam(cameraId)}.mp4"

    fun snapshotName(timeMs: Long, cameraId: String, tz: TimeZone = TimeZone.getDefault()): String =
        "bivaydi_${fmt(tz).format(timeMs)}_${(timeMs % 1000).toString().padStart(3, '0')}_k${safeCam(cameraId)}.jpg"

    /** Adın başlangıç zamanı (ms) ve kamera kimliği; bizim biçimimiz değilse null. */
    fun parse(name: String, tz: TimeZone = TimeZone.getDefault()): Pair<Long, String>? {
        val m = NAME.matchEntire(name) ?: return null
        val t = runCatching { fmt(tz).parse(m.groupValues[1])?.time }.getOrNull() ?: return null
        val ms = Regex("""_(\d{3})_k""").find(name)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return (t + ms) to m.groupValues[2]
    }

    private fun safeCam(id: String): String = id.filter { it.isLetterOrDigit() }.take(8).ifEmpty { "x" }
}

/** Olay günlüğü biçimi: satır başına bir olay, sekmeyle ayrılmış (org.json'suz; test edilebilir). */
object DashEventCodec {
    private const val VERSION = "v1"

    fun encode(events: List<DashEvent>): String = buildString {
        for (e in events) {
            append(VERSION).append('\t')
            append(clean(e.id)).append('\t')
            append(e.timeMs).append('\t')
            append(e.kind.key).append('\t')
            append(e.labels.joinToString(",") { it.key }).append('\t')
            append(clean(e.cameraId ?: "")).append('\t')
            append(e.clipIds.joinToString("|") { clean(it).replace("|", "") }).append('\t')
            append(clean(e.snapshot ?: "")).append('\t')
            append(e.score?.let { String.format(Locale.US, "%.3f", it) } ?: "").append('\t')
            append(clean(e.note)).append('\n')
        }
    }

    fun decode(text: String): List<DashEvent> = text.lineSequence().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size < 10 || p[0] != VERSION) return@mapNotNull null
        val time = p[2].toLongOrNull() ?: return@mapNotNull null
        val kind = DashEventKind.fromKey(p[3]) ?: return@mapNotNull null
        DashEvent(
            id = p[1],
            timeMs = time,
            kind = kind,
            labels = p[4].split(',').mapNotNull { SentryLabel.fromKey(it) }.toSet(),
            cameraId = p[5].ifEmpty { null },
            clipIds = p[6].split('|').filter { it.isNotEmpty() },
            snapshot = p[7].ifEmpty { null },
            score = p[8].toFloatOrNull(),
            note = p[9],
        )
    }.toList()

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
}

object StorageText {
    /** 1536 MB → "1,5 GB"; 900 MB → "900 MB". */
    fun bytes(b: Long): String {
        val mb = b / (1024.0 * 1024.0)
        return if (mb >= 1024.0) String.format(Locale.forLanguageTag("tr"), "%.1f GB", mb / 1024.0) else String.format(Locale.forLanguageTag("tr"), "%.0f MB", mb)
    }

    /** Kota doluluğu 0..1. */
    fun fraction(used: Long, quota: Long): Float = if (quota <= 0) 0f else (used.toDouble() / quota).toFloat().coerceIn(0f, 1f)

    /** Kotaya kaç dakikalık klip sığar (≈). */
    fun minutesFor(quotaBytes: Long, bitRate: Int): Int =
        if (bitRate <= 0) 0 else (quotaBytes * 8L / bitRate / 60L).toInt()
}
