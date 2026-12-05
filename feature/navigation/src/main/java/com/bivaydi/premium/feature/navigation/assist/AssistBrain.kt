package com.bivaydi.premium.feature.navigation.assist

import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.feature.navigation.vision.VisionResult

/** Sürüş asistanı UYARI türleri. Yalnız görsel + kısa ses; araca hiçbir komut gönderilmez. */
enum class AssistWarning { LANE_LEFT, LANE_RIGHT, HEADWAY }

/**
 * Bir karelik karar çıktısı.
 * @property warning Bu karede YENİ tetiklenen uyarı (yoksa null). Olay niteliğindedir; bir sonraki karede null olur.
 * @property firedAtMs Son tetiklenen uyarının zamanı (aynı saat tabanı; hiç tetiklenmediyse 0).
 * @property gapSeconds Öndeki araca ≈ zaman aralığı (sn); öndeki araç/hız yoksa null. Gösterim içindir.
 * @property laneOffsetFraction Aracın şerit ortasına göre yanal konumu, şerit genişliği cinsinden
 *   (− sol, + sağ; ±0.5 = çizgi üstü). Şerit güvenilir değilse null.
 */
data class AssistState(
    val warning: AssistWarning? = null,
    val gapSeconds: Float? = null,
    val laneOffsetFraction: Float? = null,
    val firedAtMs: Long = 0L,
)

/**
 * Şerit dışına çıkma + takip mesafesi uyarı kararı (saf Kotlin, Android'siz, birim test edilir).
 * Girdiler tek kameradan TAHMİNDİR; bu sınıf yalnız uyarı üretir, araca hiçbir komut göndermez.
 * Az ama yerinde uyarı: eşik + süre + bekleme süresi; düşük güvende susar.
 */
class AssistBrain(
    val laneMinSpeedKmh: Float = 60f,
    val laneMinConfidence: Float = 0.6f,
    val laneConfidentForMs: Long = 500L,
    /** Araç merkezi çizgiye şerit genişliğinin bu oranı kadar yaklaşınca. */
    val laneEdgeFraction: Float = 0.15f,
    /** Çizgiye doğru en az bu yanal hız (şerit genişliği/sn) — gürültüyü eler. */
    val laneMinLateralSpeed: Float = 0.05f,
    val laneSignalSideWindowMs: Long = 3_000L,
    val laneSignalAnyWindowMs: Long = 5_000L,
    val laneCooldownMs: Long = 8_000L,
    val headwayMinSpeedKmh: Float = 30f,
    val headwayMinGapS: Float = 1.0f,
    val headwaySustainMs: Long = 2_000L,
    val headwayCooldownMs: Long = 20_000L,
) {
    private var confidentSinceMs: Long? = null
    private var prevOffset: Float? = null
    private var prevOffsetMs: Long = 0L
    private var lateralVel: Float = 0f

    private var lastLeftSignalMs: Long? = null
    private var lastRightSignalMs: Long? = null

    private var lastLaneLeftFireMs: Long? = null
    private var lastLaneRightFireMs: Long? = null

    private var headwayLowSinceMs: Long? = null
    private var lastHeadwayFireMs: Long? = null

    private var lastFiredMs: Long = 0L

    /** Tüm durum (bekleme süreleri dahil) sıfırlanır. */
    fun reset() {
        confidentSinceMs = null
        prevOffset = null
        lateralVel = 0f
        lastLeftSignalMs = null
        lastRightSignalMs = null
        lastLaneLeftFireMs = null
        lastLaneRightFireMs = null
        headwayLowSinceMs = null
        lastHeadwayFireMs = null
        lastFiredMs = 0L
    }

    fun update(
        timestampMs: Long,
        speedKmh: Float,
        turnSignal: TurnSignal,
        vision: VisionResult,
        laneEnabled: Boolean = true,
        headwayEnabled: Boolean = true,
    ): AssistState {
        when (turnSignal) {
            TurnSignal.LEFT -> lastLeftSignalMs = timestampMs
            TurnSignal.RIGHT -> lastRightSignalMs = timestampMs
            TurnSignal.NONE -> Unit
        }

        // ---- Takip mesafesi ----
        val gap = if (vision.running) gapSeconds(vision, speedKmh) else null
        var fired: AssistWarning? = null
        val headwayLow = gap != null && speedKmh >= headwayMinSpeedKmh && gap < headwayMinGapS
        if (headwayLow) {
            val since = headwayLowSinceMs ?: timestampMs.also { headwayLowSinceMs = it }
            val cooled = lastHeadwayFireMs?.let { timestampMs - it >= headwayCooldownMs } ?: true
            if (headwayEnabled && timestampMs - since >= headwaySustainMs && cooled) {
                fired = AssistWarning.HEADWAY
                lastHeadwayFireMs = timestampMs
            }
        } else {
            headwayLowSinceMs = null
        }

        // ---- Şerit ----
        val offset = if (vision.running) laneOffset(vision) else null
        val confident = offset != null && vision.laneConfidence >= laneMinConfidence
        if (confident) {
            if (confidentSinceMs == null) confidentSinceMs = timestampMs
        } else {
            confidentSinceMs = null
        }
        // Yanal hız: ardışık karelerden, EMA ile yumuşatılmış (şerit genişliği/sn).
        val prev = prevOffset
        val dtMs = timestampMs - prevOffsetMs
        if (offset != null && prev != null && dtMs in 1..1_000) {
            val inst = (offset - prev) / (dtMs / 1000f)
            lateralVel = VEL_ALPHA * inst + (1f - VEL_ALPHA) * lateralVel
        } else {
            lateralVel = 0f
        }
        prevOffset = offset
        prevOffsetMs = timestampMs

        if (fired == null && laneEnabled && offset != null && confident && speedKmh >= laneMinSpeedKmh) {
            val since = confidentSinceMs ?: timestampMs
            val anySignal = listOfNotNull(lastLeftSignalMs, lastRightSignalMs).maxOrNull()
            val anySuppressed = anySignal != null && timestampMs - anySignal < laneSignalAnyWindowMs
            if (timestampMs - since >= laneConfidentForMs && !anySuppressed) {
                val edge = 0.5f - laneEdgeFraction
                if (offset <= -edge && lateralVel <= -laneMinLateralSpeed &&
                    !recent(lastLeftSignalMs, timestampMs, laneSignalSideWindowMs) &&
                    !recent(lastLaneLeftFireMs, timestampMs, laneCooldownMs)
                ) {
                    fired = AssistWarning.LANE_LEFT
                    lastLaneLeftFireMs = timestampMs
                } else if (offset >= edge && lateralVel >= laneMinLateralSpeed &&
                    !recent(lastRightSignalMs, timestampMs, laneSignalSideWindowMs) &&
                    !recent(lastLaneRightFireMs, timestampMs, laneCooldownMs)
                ) {
                    fired = AssistWarning.LANE_RIGHT
                    lastLaneRightFireMs = timestampMs
                }
            }
        }

        if (fired != null) lastFiredMs = timestampMs
        return AssistState(
            warning = fired,
            gapSeconds = gap,
            laneOffsetFraction = if (confident) offset else null,
            firedAtMs = lastFiredMs,
        )
    }

    private fun recent(t: Long?, now: Long, window: Long): Boolean = t != null && now - t < window

    companion object {
        private const val VEL_ALPHA = 0.5f
        /** Aracın kamera görüntüsündeki yatay konumu (kare merkezi ≈ araç merkezi). */
        const val CAR_X = 0.5
        /** Değerlendirme satırı: karenin alt kenarı (kaputa en yakın). */
        const val EVAL_Y = 1.0
        private const val MIN_GAP_SPEED_KMH = 5f

        /**
         * Aracın şerit ortasına göre yanal konumu (şerit genişliği cinsinden; − sol, + sağ).
         * İki çizgi de yoksa / geometri tutarsızsa null.
         */
        fun laneOffset(vision: VisionResult): Float? {
            val l = vision.leftFit ?: return null
            val r = vision.rightFit ?: return null
            val xl = l.xAt(EVAL_Y)
            val xr = r.xAt(EVAL_Y)
            val width = xr - xl
            if (width < 0.05) return null
            val off = ((CAR_X - (xl + xr) / 2.0) / width).toFloat()
            return if (off < -0.75f || off > 0.75f) null else off
        }

        /** Öndeki araç: kendi şeridimizde, mesafesi bilinen en yakın algılama. */
        fun leadDistanceM(vision: VisionResult): Float? =
            vision.detections.filter { it.aheadInLane && it.distanceM != null }.minOfOrNull { it.distanceM!! }

        /** ≈ zaman aralığı (sn) = mesafe / hız (m/sn); hız çok düşükse ya da öndeki araç yoksa null. */
        fun gapSeconds(vision: VisionResult, speedKmh: Float): Float? {
            if (speedKmh < MIN_GAP_SPEED_KMH) return null
            val d = leadDistanceM(vision) ?: return null
            return d / (speedKmh / 3.6f)
        }
    }
}
