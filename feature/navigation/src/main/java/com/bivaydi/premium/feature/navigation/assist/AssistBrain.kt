package com.bivaydi.premium.feature.navigation.assist

import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.feature.navigation.vision.Detection
import com.bivaydi.premium.feature.navigation.vision.LaneFit
import com.bivaydi.premium.feature.navigation.vision.VisionResult

/** Sürüş asistanı UYARI türleri. Yalnız görsel + kısa ses; araca hiçbir komut gönderilmez. */
enum class AssistWarning {
    LANE_LEFT,
    LANE_RIGHT,
    HEADWAY,
    /** ≈ çarpışma zamanı kısa (tahmini, deneysel) — yalnız uyarı. */
    COLLISION,
    /** Dururken öndeki araç uzaklaştı — yalnız bildirim. */
    LEAD_DEPARTED,
}

/**
 * Bir karelik karar çıktısı.
 * @property warning Bu karede YENİ tetiklenen uyarı (yoksa null). Olay niteliğindedir; bir sonraki karede null olur.
 * @property firedAtMs Son tetiklenen uyarının zamanı (aynı saat tabanı; hiç tetiklenmediyse 0).
 * @property gapSeconds Öndeki araca ≈ zaman aralığı (sn); öndeki araç/hız yoksa null. Gösterim içindir.
 * @property laneOffsetFraction Aracın şerit ortasına göre yanal konumu, şerit genişliği cinsinden
 *   (− sol, + sağ; ±0.5 = çizgi üstü). Şerit güvenilir değilse null.
 * @property leadDistanceM Öndeki araca yumuşatılmış ≈ mesafe (m); yoksa null.
 * @property ttcSeconds ≈ çarpışma zamanı (sn); yaklaşma yoksa / iz olgun değilse null. Gösterim içindir.
 * @property collisionRisk Çarpışma uyarısı açıkken koşul bu karede sürüyor mu (görsel vurguyu tutmak için).
 */
data class AssistState(
    val warning: AssistWarning? = null,
    val gapSeconds: Float? = null,
    val laneOffsetFraction: Float? = null,
    val firedAtMs: Long = 0L,
    val leadDistanceM: Float? = null,
    val ttcSeconds: Float? = null,
    val collisionRisk: Boolean = false,
)

/**
 * Şerit dışına çıkma, takip mesafesi, ≈ çarpışma zamanı ve "öndeki araç kalktı" uyarı kararı
 * (saf Kotlin, Android'siz, birim test edilir). Girdiler tek kameradan TAHMİNDİR; bu sınıf yalnız
 * uyarı üretir, araca hiçbir komut göndermez. Az ama yerinde uyarı: eşik + süre + bekleme süresi;
 * düşük güvende susar.
 *
 * Zamansal yumuşatma: öndeki araç mesafesi [LeadRangeTracker] (Kalman; mesafe + yaklaşma hızı),
 * şerit polinomları [LaneFitTracker] ile sakinleştirilir.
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
    /** Şerit polinomlarını Kalman ile yumuşat. */
    val smoothLanes: Boolean = true,
    val headwayMinSpeedKmh: Float = 30f,
    val headwayMinGapS: Float = 1.0f,
    val headwaySustainMs: Long = 2_000L,
    val headwayCooldownMs: Long = 20_000L,
    // ---- ≈ çarpışma uyarısı (deneysel; tutucu eşikler) ----
    val collisionMinSpeedKmh: Float = 30f,
    val collisionTtcS: Float = 2.0f,
    /** Koşul art arda bu kadar karede (ölçümlü) sağlanmalı. */
    val collisionFrames: Int = 3,
    /** Öndeki araç algılamasının en düşük güveni. */
    val collisionMinScore: Float = 0.5f,
    /** Yaklaşma hızı tahmini için izin en az bu kadar ölçüm görmüş olması. */
    val collisionMinTrackUpdates: Int = 5,
    /** Ardışık iki kare arası bundan uzunsa ardışıklık bozulur. */
    val collisionMaxFrameGapMs: Long = 500L,
    val collisionCooldownMs: Long = 8_000L,
    // ---- öndeki araç kalktı ----
    /** Bu hızın altı "duruyor" sayılır. */
    val departStopKmh: Float = 3f,
    /** Bu hızın üstüne çıkınca durma sayacı / bildirim yeniden kurulur (GPS titremesine karşı histerezis). */
    val departRearmKmh: Float = 8f,
    val departStoppedForMs: Long = 3_000L,
    /** Öndeki araç en az bu süre (ms) dururken görülmüş olmalı. */
    val departSeenForMs: Long = 1_000L,
    val departDeltaM: Float = 3f,
    /** Başlangıçta öndeki araç en fazla bu kadar yakın olmalı (kuyrukta bekleme). */
    val departMaxBaselineM: Float = 20f,
    val departMinScore: Float = 0.5f,
    /** Bildirim anında öndeki araç en az bu hızla (m/sn) uzaklaşıyor olmalı. */
    val departMinRangeRateMps: Float = 0.3f,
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

    private val leftLane = LaneFitTracker()
    private val rightLane = LaneFitTracker()
    private val lead = LeadRangeTracker()

    private var collisionCount = 0
    private var collisionLastMs: Long? = null
    private var lastCollisionFireMs: Long? = null

    private var stoppedSinceMs: Long? = null
    private var departBaselineM: Float? = null
    private var departBaselineSinceMs: Long = 0L
    private var departGeneration: Int = -1
    private var departLatched = false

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
        leftLane.reset()
        rightLane.reset()
        lead.reset()
        collisionCount = 0
        collisionLastMs = null
        lastCollisionFireMs = null
        resetDepart()
        lastFiredMs = 0L
    }

    fun update(
        timestampMs: Long,
        speedKmh: Float,
        turnSignal: TurnSignal,
        vision: VisionResult,
        laneEnabled: Boolean = true,
        headwayEnabled: Boolean = true,
        collisionEnabled: Boolean = false,
        departEnabled: Boolean = false,
    ): AssistState {
        when (turnSignal) {
            TurnSignal.LEFT -> lastLeftSignalMs = timestampMs
            TurnSignal.RIGHT -> lastRightSignalMs = timestampMs
            TurnSignal.NONE -> Unit
        }
        val speed = if (speedKmh.isFinite()) speedKmh else 0f

        // ---- Öndeki araç izi (Kalman) ----
        val leadDet = if (vision.running) leadDetection(vision) else null
        val track = if (vision.running) {
            lead.update(timestampMs, leadDet?.distanceM, leadDet?.score ?: 1f)
        } else {
            lead.reset(); null
        }
        val leadM = track?.distanceM

        var fired: AssistWarning? = null

        // ---- ≈ Çarpışma zamanı (öncelikli) ----
        val ttc = track?.takeIf { it.updates >= collisionMinTrackUpdates }
            ?.let { CollisionMath.timeToCollisionS(it.distanceM, it.rangeRateMps, speed) }
        val prevCollisionMs = collisionLastMs
        val consecutive = prevCollisionMs != null && timestampMs - prevCollisionMs in 0..collisionMaxFrameGapMs
        val collisionFrame = track != null && !track.coasting && leadDet != null &&
            leadDet.score >= collisionMinScore && speed >= collisionMinSpeedKmh &&
            ttc != null && ttc < collisionTtcS
        if (collisionFrame) {
            collisionCount = if (consecutive) collisionCount + 1 else 1
            collisionLastMs = timestampMs
        } else {
            collisionCount = 0
            collisionLastMs = null
        }
        val collisionRisk = collisionEnabled && collisionCount >= collisionFrames
        if (collisionRisk && !recent(lastCollisionFireMs, timestampMs, collisionCooldownMs)) {
            fired = AssistWarning.COLLISION
            lastCollisionFireMs = timestampMs
            // Aynı olay için ardından ikinci bir "mesafe" uyarısı çalmasın.
            lastHeadwayFireMs = timestampMs
        }

        // ---- Takip mesafesi ----
        val gap = leadM?.let { gapFor(it, speed) }
        val headwayLow = gap != null && speed >= headwayMinSpeedKmh && gap < headwayMinGapS
        if (headwayLow) {
            val since = headwayLowSinceMs ?: timestampMs.also { headwayLowSinceMs = it }
            val cooled = lastHeadwayFireMs?.let { timestampMs - it >= headwayCooldownMs } ?: true
            if (fired == null && headwayEnabled && timestampMs - since >= headwaySustainMs && cooled) {
                fired = AssistWarning.HEADWAY
                lastHeadwayFireMs = timestampMs
            }
        } else {
            headwayLowSinceMs = null
        }

        // ---- Şerit ----
        val (lFit, rFit) = if (!vision.running) {
            leftLane.reset(); rightLane.reset(); null to null
        } else if (smoothLanes) {
            leftLane.update(vision.leftFit, timestampMs) to rightLane.update(vision.rightFit, timestampMs)
        } else {
            vision.leftFit to vision.rightFit
        }
        val offset = if (vision.running) laneOffset(lFit, rFit) else null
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

        if (fired == null && laneEnabled && offset != null && confident && speed >= laneMinSpeedKmh) {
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

        // ---- Öndeki araç kalktı (yalnız dururken) ----
        val departNow = updateDepart(timestampMs, speed, track, leadDet, departEnabled)
        if (fired == null && departNow) fired = AssistWarning.LEAD_DEPARTED

        if (fired != null) lastFiredMs = timestampMs
        return AssistState(
            warning = fired,
            gapSeconds = gap,
            laneOffsetFraction = if (confident) offset else null,
            firedAtMs = lastFiredMs,
            leadDistanceM = leadM,
            ttcSeconds = ttc,
            collisionRisk = collisionRisk,
        )
    }

    /** "Öndeki araç kalktı": bu karede bildirilmeli mi. Durak başına en fazla bir kez. */
    private fun updateDepart(
        now: Long,
        speed: Float,
        track: LeadTrack?,
        det: Detection?,
        enabled: Boolean,
    ): Boolean {
        if (!enabled || speed >= departRearmKmh) {
            resetDepart()
            return false
        }
        if (speed > departStopKmh) return false // ara bölge: sayaç sürer ama karar yok
        val stopped = stoppedSinceMs ?: now.also { stoppedSinceMs = it }
        if (departLatched) return false
        // İz yoksa / başka hedefe geçtiyse taban yeniden kurulur.
        if (track == null || track.generation != departGeneration) {
            departBaselineM = null
            departGeneration = track?.generation ?: -1
        }
        if (track == null || track.coasting || det == null || det.score < departMinScore) return false
        val base = departBaselineM
        if (base == null || track.distanceM < base) {
            if (base == null) departBaselineSinceMs = now
            departBaselineM = track.distanceM
            return false
        }
        val fire = now - stopped >= departStoppedForMs &&
            now - departBaselineSinceMs >= departSeenForMs &&
            base <= departMaxBaselineM &&
            track.distanceM - base > departDeltaM &&
            track.rangeRateMps >= departMinRangeRateMps
        if (fire) departLatched = true
        return fire
    }

    private fun resetDepart() {
        stoppedSinceMs = null
        departBaselineM = null
        departBaselineSinceMs = 0L
        departGeneration = -1
        departLatched = false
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
        fun laneOffset(vision: VisionResult): Float? = laneOffset(vision.leftFit, vision.rightFit)

        fun laneOffset(left: LaneFit?, right: LaneFit?): Float? {
            val l = left ?: return null
            val r = right ?: return null
            val xl = l.xAt(EVAL_Y)
            val xr = r.xAt(EVAL_Y)
            val width = xr - xl
            if (!width.isFinite() || width < 0.05) return null
            val off = ((CAR_X - (xl + xr) / 2.0) / width).toFloat()
            return if (off < -0.75f || off > 0.75f) null else off
        }

        /** Öndeki araç algılaması: kendi şeridimizde, mesafesi bilinen en yakın. */
        fun leadDetection(vision: VisionResult): Detection? =
            vision.detections.filter { it.aheadInLane && it.distanceM != null && it.distanceM.isFinite() }
                .minByOrNull { it.distanceM!! }

        /** Öndeki araç: kendi şeridimizde, mesafesi bilinen en yakın algılamanın ham mesafesi. */
        fun leadDistanceM(vision: VisionResult): Float? = leadDetection(vision)?.distanceM

        /** ≈ zaman aralığı (sn) = mesafe / hız (m/sn); hız çok düşükse null. */
        fun gapFor(distanceM: Float, speedKmh: Float): Float? {
            if (speedKmh < MIN_GAP_SPEED_KMH) return null
            return distanceM / (speedKmh / 3.6f)
        }

        /** ≈ zaman aralığı (sn), ham (yumuşatılmamış) mesafeden; öndeki araç yoksa null. */
        fun gapSeconds(vision: VisionResult, speedKmh: Float): Float? {
            val d = leadDistanceM(vision) ?: return null
            return gapFor(d, speedKmh)
        }
    }
}
