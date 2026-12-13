package com.bivaydi.premium.feature.navigation.assist

import com.bivaydi.premium.core.ui.scene.SceneAlertLevel
import com.bivaydi.premium.core.ui.scene.SceneObject
import com.bivaydi.premium.core.ui.scene.SceneObjectKind
import com.bivaydi.premium.core.ui.scene.SceneSide
import com.bivaydi.premium.core.ui.scene.SceneWeather
import com.bivaydi.premium.core.ui.scene.SurroundScene
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.feature.navigation.vision.Detection
import com.bivaydi.premium.feature.navigation.vision.ThermalLevel
import com.bivaydi.premium.feature.navigation.vision.VehicleClass
import com.bivaydi.premium.feature.navigation.vision.VisionResult
import kotlin.math.abs
import kotlin.math.sin

/** Sahne girdisi (bir an). Tüm zamanlar aynı saat tabanında (ms). */
data class SceneInput(
    val timestampMs: Long,
    val speedKmh: Float,
    val turnSignal: TurnSignal = TurnSignal.NONE,
    val vision: VisionResult = VisionResult.EMPTY,
    /** Son yeni algılama sonucunun yaşı (ms); null = hiç gelmedi. Bayat sonuç çizilmez. */
    val visionAgeMs: Long? = null,
    val blindSpotLeft: Boolean? = null,
    val blindSpotRight: Boolean? = null,
    /** Open-Meteo WMO kodu; null = bilinmiyor. */
    val weatherCode: Int? = null,
    val isDemo: Boolean = false,
)

/** Ayarlardan her görsel uyarı ayrı ayrı kapatılabilir. */
data class SceneToggles(
    val lead: Boolean = true,
    val pedestrian: Boolean = true,
    val lane: Boolean = true,
    val blindSpot: Boolean = true,
    val weather: Boolean = true,
)

/**
 * Algılama + hız + sinyal + kör nokta + hava → [SurroundScene] (saf Kotlin, Android'siz, birim test edilir).
 *
 * Yalnız GÖRSEL uyarı üretir; ses çalmaz (sesli uyarılar AR ekranındaki [AssistBrain]'de kalır, çift ses olmasın),
 * araca hiçbir komut göndermez. Az ama yerinde: eşik + süre + tutma; düşük güvenli algılamada susar.
 * Kamera yoksa sahne yalnız yol + hız içerir; sahte araç UYDURULMAZ (demo verisinde açıkça "Demo" etiketiyle).
 */
class SurroundSceneBuilder(
    /** Bunun altındaki algılamalar sahneye hiç konmaz. */
    val minScore: Float = 0.5f,
    val maxObjects: Int = 8,
    val maxDistanceM: Float = 110f,
    /** Sonuç bundan eskiyse kamera yok sayılır. */
    val staleAfterMs: Long = 1_500L,
    /** Kameranın yatay görüş açısı katsayısı: 2·tan(HFOV/2), HFOV ≈ 70°. */
    val hfovK: Float = 1.40f,
    // ---- öndeki araç (≈ zaman aralığı) ----
    val leadMinSpeedKmh: Float = 30f,
    val leadCautionGapS: Float = 1.5f,
    val leadWarningGapS: Float = 0.9f,
    val leadSustainMs: Long = 700L,
    val leadHoldMs: Long = 1_200L,
    // ---- yaya / bisikletli ----
    val pedMinScore: Float = 0.55f,
    val pedMaxDistanceM: Float = 25f,
    val pedMaxLateralM: Float = 2.5f,
    val pedMinSpeedKmh: Float = 5f,
    val pedMinFrames: Int = 2,
    val pedMaxFrameGapMs: Long = 600L,
    val pedHoldMs: Long = 1_500L,
    // ---- şerit ----
    val laneMinConfidence: Float = 0.6f,
    val laneMinSpeedKmh: Float = 60f,
    val laneEdge: Float = 0.33f,
    val laneSustainMs: Long = 300L,
    val laneHoldMs: Long = 1_000L,
    val laneSignalWindowMs: Long = 3_000L,
    /** Şerit kaymasının EMA katsayısı (titreşim azaltma). */
    val laneAlpha: Float = 0.4f,
) {
    private var leadSinceMs: Long? = null
    private var leadLevel = SceneAlertLevel.NONE
    private var leadUntilMs = 0L

    private var pedFrames = 0
    private var pedLastMs: Long? = null
    private var pedUntilMs = 0L

    private var laneSide: SceneSide? = null
    private var laneSinceMs: Long? = null
    private var laneUntilMs = 0L
    private var laneShown: SceneSide? = null
    private var smoothOffset: Float? = null

    private var lastLeftSignalMs: Long? = null
    private var lastRightSignalMs: Long? = null

    fun reset() {
        leadSinceMs = null; leadLevel = SceneAlertLevel.NONE; leadUntilMs = 0L
        pedFrames = 0; pedLastMs = null; pedUntilMs = 0L
        laneSide = null; laneSinceMs = null; laneUntilMs = 0L; laneShown = null; smoothOffset = null
        lastLeftSignalMs = null; lastRightSignalMs = null
    }

    fun build(input: SceneInput, toggles: SceneToggles = SceneToggles()): SurroundScene {
        val now = input.timestampMs
        when (input.turnSignal) {
            TurnSignal.LEFT -> lastLeftSignalMs = now
            TurnSignal.RIGHT -> lastRightSignalMs = now
            TurnSignal.NONE -> Unit
        }
        val speed = if (input.speedKmh.isFinite()) input.speedKmh.coerceAtLeast(0f) else 0f
        val weather = if (toggles.weather) SceneWeather.fromWmoCode(input.weatherCode) else SceneWeather.CLEAR
        val bsLeft = if (toggles.blindSpot) input.blindSpotLeft else null
        val bsRight = if (toggles.blindSpot) input.blindSpotRight else null

        val age = input.visionAgeMs
        val visionLive = input.vision.running && age != null && age in 0..staleAfterMs
        if (!visionLive) {
            // Kamera yok: yalnız yol + hız. Uyarı durumları sıfırlanır (bayat kutudan uyarı çıkmaz).
            resetVisionState()
            if (input.isDemo) return SurroundSceneDemo.scene(now, speed, weather, bsLeft, bsRight)
            return SurroundScene(
                speedKmh = speed, weather = weather, blindSpotLeft = bsLeft, blindSpotRight = bsRight,
                visionActive = false, isDemo = false,
            )
        }

        val vision = input.vision
        val tagged = tag(vision.detections)
        val objects = tagged.map { it.obj }

        // ---- Şerit konumu (yumuşatılmış) ----
        val rawOffset = AssistBrain.laneOffset(vision)?.takeIf { vision.laneConfidence >= laneMinConfidence * 0.8f }
        smoothOffset = when {
            rawOffset == null -> null
            smoothOffset == null -> rawOffset
            else -> laneAlpha * rawOffset + (1f - laneAlpha) * smoothOffset!!
        }
        val offset = smoothOffset

        // ---- Öndeki araç ----
        val lead = objects.filter { it.inOurLane && it.kind != SceneObjectKind.PEDESTRIAN && it.kind != SceneObjectKind.BICYCLE }
            .minByOrNull { it.distanceM }
        val leadAlert = updateLead(now, speed, lead, toggles.lead)

        // ---- Yaya / bisikletli ----
        val ped = objects.filter {
            (it.kind == SceneObjectKind.PEDESTRIAN || it.kind == SceneObjectKind.BICYCLE) &&
                it.distanceM <= pedMaxDistanceM && (it.inOurLane || abs(it.lateralM) <= pedMaxLateralM)
        }.minByOrNull { it.distanceM }
        val pedStrong = ped != null && (tagged.firstOrNull { it.obj === ped }?.score ?: 0f) >= pedMinScore
        val pedAlert = updatePed(now, speed, pedStrong, toggles.pedestrian)

        // ---- Şerit ----
        val laneAlert = updateLane(now, speed, offset, vision.laneConfidence, toggles.lane)

        val marked = objects.map { o ->
            val hl = (leadAlert != SceneAlertLevel.NONE && o === lead) || (pedAlert && o === ped)
            if (hl) o.copy(highlighted = true) else o
        }
        return SurroundScene(
            speedKmh = speed,
            objects = marked,
            laneOffsetFraction = offset,
            blindSpotLeft = bsLeft,
            blindSpotRight = bsRight,
            leadAlert = leadAlert,
            leadDistanceM = lead?.distanceM,
            pedestrianAlert = pedAlert,
            laneAlert = laneAlert,
            weather = weather,
            visionActive = true,
            isDemo = input.isDemo,
        )
    }

    private class Tagged(val obj: SceneObject, val score: Float)

    /** Algılamalar → sahne nesneleri: güveni düşük / mesafesi bilinmeyen / makul olmayanlar atılır. */
    fun toObjects(detections: List<Detection>): List<SceneObject> = tag(detections).map { it.obj }

    private fun tag(detections: List<Detection>): List<Tagged> =
        detections.asSequence()
            .filter { it.score >= minScore }
            .mapNotNull { d ->
                val kind = kindOf(d.cls) ?: return@mapNotNull null
                val dist = d.distanceM ?: return@mapNotNull null
                if (!dist.isFinite() || dist < 1f || dist > maxDistanceM) return@mapNotNull null
                val lateral = ((d.box.centerX - 0.5f) * dist * hfovK).coerceIn(-12f, 12f)
                Tagged(
                    SceneObject(
                        kind = kind,
                        distanceM = dist,
                        lateralM = lateral,
                        inOurLane = d.aheadInLane || abs(lateral) < SurroundScene.DEFAULT_LANE_WIDTH_M * 0.35f,
                    ),
                    d.score,
                )
            }
            .sortedBy { it.obj.distanceM }
            .take(maxObjects)
            .toList()

    private fun updateLead(now: Long, speed: Float, lead: SceneObject?, enabled: Boolean): SceneAlertLevel {
        val gap = lead?.let { AssistBrain.gapFor(it.distanceM, speed) }
        val level = when {
            !enabled || gap == null || speed < leadMinSpeedKmh -> SceneAlertLevel.NONE
            gap < leadWarningGapS -> SceneAlertLevel.WARNING
            gap < leadCautionGapS -> SceneAlertLevel.CAUTION
            else -> SceneAlertLevel.NONE
        }
        if (level == SceneAlertLevel.NONE) {
            leadSinceMs = null
            if (!enabled || now >= leadUntilMs) leadLevel = SceneAlertLevel.NONE
            return leadLevel
        }
        val since = leadSinceMs ?: now.also { leadSinceMs = it }
        if (now - since >= leadSustainMs) {
            leadLevel = level
            leadUntilMs = now + leadHoldMs
        }
        return leadLevel
    }

    private fun updatePed(now: Long, speed: Float, strong: Boolean, enabled: Boolean): Boolean {
        if (!enabled) { pedFrames = 0; pedLastMs = null; pedUntilMs = 0L; return false }
        if (strong && speed >= pedMinSpeedKmh) {
            val last = pedLastMs
            pedFrames = if (last != null && now - last in 0..pedMaxFrameGapMs) pedFrames + 1 else 1
            pedLastMs = now
            if (pedFrames >= pedMinFrames) pedUntilMs = now + pedHoldMs
        } else {
            pedFrames = 0
            pedLastMs = null
        }
        return now < pedUntilMs
    }

    private fun updateLane(now: Long, speed: Float, offset: Float?, confidence: Float, enabled: Boolean): SceneSide? {
        if (!enabled) { laneSide = null; laneSinceMs = null; laneShown = null; laneUntilMs = 0L; return null }
        val side = when {
            offset == null || confidence < laneMinConfidence || speed < laneMinSpeedKmh -> null
            offset <= -laneEdge && !recent(lastLeftSignalMs, now) -> SceneSide.LEFT
            offset >= laneEdge && !recent(lastRightSignalMs, now) -> SceneSide.RIGHT
            else -> null
        }
        if (side == null) {
            laneSide = null; laneSinceMs = null
        } else {
            if (side != laneSide) { laneSide = side; laneSinceMs = now }
            if (now - (laneSinceMs ?: now) >= laneSustainMs) {
                laneShown = side
                laneUntilMs = now + laneHoldMs
            }
        }
        if (now >= laneUntilMs) laneShown = null
        return laneShown
    }

    private fun recent(t: Long?, now: Long) = t != null && now - t < laneSignalWindowMs

    private fun resetVisionState() {
        leadSinceMs = null; leadLevel = SceneAlertLevel.NONE; leadUntilMs = 0L
        pedFrames = 0; pedLastMs = null; pedUntilMs = 0L
        laneSide = null; laneSinceMs = null; laneUntilMs = 0L; laneShown = null; smoothOffset = null
    }

    companion object {
        fun kindOf(c: VehicleClass): SceneObjectKind? = when (c) {
            VehicleClass.CAR -> SceneObjectKind.CAR
            VehicleClass.MOTORCYCLE -> SceneObjectKind.MOTORCYCLE
            VehicleClass.BUS, VehicleClass.TRUCK -> SceneObjectKind.HEAVY
            VehicleClass.PERSON -> SceneObjectKind.PEDESTRIAN
            VehicleClass.BICYCLE -> SceneObjectKind.BICYCLE
            else -> null // hayvan vb.: yalnız nöbetçide kullanılır, sahnede çizilmez
        }
    }
}

/** Sahnenin çizim hızı (≤ 30): görüntü YZ'nin ısı tablosuyla ([RateGovernor]) birlikte düşer. */
object SceneFps {
    fun forThermal(level: ThermalLevel): Int = when (level) {
        ThermalLevel.NONE, ThermalLevel.LIGHT -> 30
        ThermalLevel.MODERATE -> 15
        ThermalLevel.SEVERE -> 8
        // Kritik ve üstü: animasyon yok, sahne yalnız veri değişince çizilir.
        ThermalLevel.CRITICAL, ThermalLevel.EMERGENCY, ThermalLevel.SHUTDOWN -> 0
    }
}

/**
 * Demo sahnesi: YALNIZ araç verisi demo (MOCK) iken ve kamera yokken. Her zaman `isDemo = true` → "Demo" etiketi.
 * Belirlenimli (zamana bağlı) senaryo: önde bir otomobil, sağ şeritte bir tır, ara sıra solda motosiklet.
 */
object SurroundSceneDemo {
    fun scene(
        tMs: Long,
        speedKmh: Float,
        weather: SceneWeather = SceneWeather.CLEAR,
        blindSpotLeft: Boolean? = null,
        blindSpotRight: Boolean? = null,
    ): SurroundScene {
        val t = (tMs % 60_000L) / 1000.0
        val lead = (28.0 + 10.0 * sin(t / 6.0)).toFloat()
        val truck = (14.0 + 30.0 * ((t / 20.0) % 1.0)).toFloat()
        val objects = buildList {
            add(SceneObject(SceneObjectKind.CAR, lead, 0f, inOurLane = true))
            add(SceneObject(SceneObjectKind.HEAVY, truck, 3.5f, inOurLane = false))
            if ((t % 20.0) < 9.0) add(SceneObject(SceneObjectKind.MOTORCYCLE, (6.0 + t % 20.0).toFloat(), -3.4f, inOurLane = false))
        }
        return SurroundScene(
            speedKmh = speedKmh,
            objects = objects,
            laneOffsetFraction = (0.08 * sin(t / 3.0)).toFloat(),
            blindSpotLeft = blindSpotLeft,
            blindSpotRight = blindSpotRight,
            leadDistanceM = lead,
            weather = weather,
            visionActive = false,
            isDemo = true,
        )
    }
}

/**
 * Vites D'de Sürüş sahnesine otomatik geçiş kararı (saf). Yalnız ayar açıkken ve vites GERÇEK kaynaktan geliyorken
 * (demo değil). Yalnız geçiş anında karar verir: kullanıcı sahneden çıktıysa D'de kaldıkça tekrar açılmaz.
 * UNKNOWN vites okuması titreşim sayılır ve yok sayılır.
 */
object DriveSceneAutoSwitch {
    enum class Action { OPEN, CLOSE, NONE }

    fun decide(
        enabled: Boolean,
        trustedGear: Boolean,
        prevGear: Gear?,
        gear: Gear,
        sceneOpen: Boolean,
    ): Action {
        if (!enabled || !trustedGear || gear == Gear.UNKNOWN || prevGear == gear) return Action.NONE
        return when {
            gear == Gear.D && !sceneOpen -> Action.OPEN
            gear != Gear.D && prevGear == Gear.D && sceneOpen -> Action.CLOSE
            else -> Action.NONE
        }
    }
}
