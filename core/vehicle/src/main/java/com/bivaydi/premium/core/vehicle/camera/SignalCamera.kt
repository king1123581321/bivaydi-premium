package com.bivaydi.premium.core.vehicle.camera

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import com.bivaydi.premium.core.vehicle.model.VehicleState

/*
 * Sinyal kamerası: saf karar mantığı (Android'siz, birim testli).
 *
 * Sola/sağa sinyal OKUNUNCA o taraf için kullanıcının eşlediği kamera göstergede ve/veya orta ekranda yuvarlak
 * pencerede açılır; çerçeve sinyal ritmiyle yeşil yanıp söner (aracın kör nokta radarı uyarırsa turuncu, öncelikli).
 * Sinyal bitince [SignalCameraConfig.closeDelayMs] sonra kapanır. Sinyal yalnız OKUNUR; araca komut gönderilmez.
 * Görüntü güvenlik önizlemesidir (kayıt yok, eğlence videosu değil).
 */

/** Pencerenin nerede açılacağı. */
enum class SignalCameraTarget(val label: String) {
    /** Gösterge bağlıysa göstergede, değilse orta ekranda. */
    CLUSTER_ELSE_CENTER("Gösterge, yoksa orta ekran"),
    CLUSTER("Yalnız gösterge"),
    CENTER("Yalnız orta ekran"),
    BOTH("İkisi de");

    companion object {
        fun fromOrdinal(i: Int) = entries.getOrElse(i) { CLUSTER_ELSE_CENTER }
    }
}

/** Pencerenin ekrandaki yeri: sabit sol / sabit sağ / sinyal hangi taraftaysa orası. */
enum class SignalCameraPlacement(val label: String) {
    SIGNAL_SIDE("Sinyal tarafı"),
    LEFT("Sol"),
    RIGHT("Sağ");

    fun resolve(side: BlindSpotSide): BlindSpotSide = when (this) {
        SIGNAL_SIDE -> side
        LEFT -> BlindSpotSide.LEFT
        RIGHT -> BlindSpotSide.RIGHT
    }

    companion object {
        fun fromOrdinal(i: Int) = entries.getOrElse(i) { SIGNAL_SIDE }
    }
}

enum class SignalCameraShape(val label: String) {
    CIRCLE("Daire"),
    ROUNDED("Yuvarlatılmış");

    companion object {
        fun fromOrdinal(i: Int) = entries.getOrElse(i) { CIRCLE }
    }
}

/**
 * Boyut: göstergede kadran alanı yüksekliğinin oranı ([clusterFraction]), orta ekranda dp ([centerDp]).
 * İkisi de [SignalCameraGeometry] ile ekranın bir kısmıyla sınırlanır (taşma yok).
 */
enum class SignalCameraSize(val label: String, val clusterFraction: Float, val centerDp: Int) {
    SMALL("Küçük", 0.56f, 240),
    MEDIUM("Orta", 0.72f, 300),
    LARGE("Büyük", 0.9f, 380);

    companion object {
        fun fromOrdinal(i: Int) = entries.getOrElse(i) { MEDIUM }
    }
}

data class SignalCameraConfig(
    val enabled: Boolean = false,
    val target: SignalCameraTarget = SignalCameraTarget.CLUSTER_ELSE_CENTER,
    val placement: SignalCameraPlacement = SignalCameraPlacement.SIGNAL_SIDE,
    val shape: SignalCameraShape = SignalCameraShape.CIRCLE,
    val size: SignalCameraSize = SignalCameraSize.MEDIUM,
    val closeDelayMs: Long = DEFAULT_CLOSE_DELAY_MS,
    /** 0 = sınırsız; aksi hâlde yalnız bu hızın altında sinyal pencereyi açar (radar uyarısı her hızda). */
    val maxSpeedKmh: Int = 0,
    val hideInReverse: Boolean = true,
    /** Aracın kör nokta radarı (OverDrive `blindSpot`) uyarınca da aç (turuncu çerçeve). */
    val radarAlerts: Boolean = true,
    val leftCameraId: String = "",
    val rightCameraId: String = "",
) {
    fun cameraFor(side: BlindSpotSide): String = if (side == BlindSpotSide.LEFT) leftCameraId else rightCameraId

    companion object {
        const val DEFAULT_CLOSE_DELAY_MS = 1_500L
        val CLOSE_DELAY_OPTIONS_MS = listOf(1_000L, 1_500L, 2_000L, 3_000L)
        val SPEED_LIMIT_OPTIONS = listOf(0, 30, 60, 90)
    }
}

/** Sinyal durumunun nereden okunduğu ("kaynak yok" ayarda açıkça görünür). */
enum class SignalSourceStatus(val label: String) {
    CAR_PROPERTY("Araç · CarPropertyManager"),
    OVERDRIVE("OverDrive"),
    BYD_AUTO("Araç · BYDAuto"),
    ADB("ADB köprüsü"),
    NONE("Kaynak yok");

    val available: Boolean get() = this != NONE

    companion object {
        /**
         * CarProperty'den GERÇEKTEN okunduysa o; değilse birincil kaynak (OverDrive/ADB) sinyali veriyorsa o.
         * Demo (MOCK) kaynağın simüle sinyali hiçbir zaman kaynak sayılmaz.
         */
        fun of(state: VehicleState): SignalSourceStatus {
            val s = state.snapshot
            if (CarPropertyField.TURN_SIGNAL in s.carPropertyFields) return CAR_PROPERTY
            if (s.turnSignalState == null) return NONE
            if (CarPropertyField.TURN_SIGNAL in s.bydAutoFields) return BYD_AUTO
            return when (s.source) {
                DataSourceKind.OVERDRIVE -> OVERDRIVE
                DataSourceKind.BYD_AUTO -> BYD_AUTO
                DataSourceKind.ADB_BRIDGE -> ADB
                DataSourceKind.MOCK -> NONE
            }
        }

        /** Sinyal okumasının duvar saati (bayatlık için): CarProperty ise kendi zamanı, değilse anlık görüntününki. */
        fun readAtMs(state: VehicleState): Long? = when (of(state)) {
            CAR_PROPERTY -> state.snapshot.carPropertyAtMs
            NONE -> null
            else -> state.snapshot.timestampMs
        }
    }
}

/** Pencere neden kapalı (tanılama satırı ve ayar ekranı için). */
enum class SignalCameraBlock(val label: String) {
    OFF("Kapalı"),
    NO_SOURCE("Sinyal kaynağı yok"),
    NO_CAMERA("Bu taraf için kamera eşlenmedi"),
    REVERSE("Geri viteste gösterilmez"),
    TOO_FAST("Hız eşiğinin üstünde"),
    HAZARD("Dörtlü: taraf yok"),
    IDLE("Sinyal yok"),
}

/** Gösterilecek pencere. [signalSinceMs] = bu sinyal bölümünün başladığı monoton an (yanıp sönme fazı için). */
data class SignalCameraFrame(
    val side: BlindSpotSide,
    val cameraId: String,
    /** Aracın radarı uyarıyor (turuncu, sabit-nabız). */
    val alerting: Boolean,
    /** Sinyal şu an açık (yeşil yanıp söner); false ise kapanış beklemesindeyiz. */
    val signalActive: Boolean,
    val signalSinceMs: Long?,
)

data class SignalCameraTick(
    val frame: SignalCameraFrame?,
    val block: SignalCameraBlock?,
    val source: SignalSourceStatus,
)

/**
 * Aç/kapa kararı. [BlindSpotHold] (kapanış gecikmesi + bayatlık) üstüne: hız eşiği (histerezisli), geri vites,
 * kamera eşlemesi ve kaynak durumu. [update] ~4 Hz çağrılır.
 */
class SignalCameraGate {
    private var cfg: SignalCameraConfig? = null
    private var hold = BlindSpotHold()
    private var signalSide: BlindSpotSide? = null
    private var signalSinceMs: Long? = null
    private var showing = false

    fun reset() {
        hold.reset()
        signalSide = null
        signalSinceMs = null
        showing = false
    }

    /**
     * [nowWallMs] duvar saati (veri bayatlığı), [nowMs] monoton saat (elapsedRealtime; gecikme ve yanıp sönme).
     */
    fun update(config: SignalCameraConfig, state: VehicleState, nowWallMs: Long, nowMs: Long): SignalCameraTick {
        if (config.closeDelayMs != cfg?.closeDelayMs) {
            hold = BlindSpotHold(closeDelayMs = config.closeDelayMs.coerceIn(0L, 10_000L))
            reset()
        }
        cfg = config
        val source = SignalSourceStatus.of(state)
        if (!config.enabled) { reset(); return SignalCameraTick(null, SignalCameraBlock.OFF, source) }

        val s = state.snapshot
        val gearReal = !state.isDemo || CarPropertyField.GEAR in s.carPropertyFields
        if (config.hideInReverse && gearReal && s.gear == Gear.R) {
            reset(); return SignalCameraTick(null, SignalCameraBlock.REVERSE, source)
        }

        val leftChosen = config.leftCameraId.isNotBlank()
        val rightChosen = config.rightCameraId.isNotBlank()
        val radar = if (config.radarAlerts && !state.isDemo) {
            hold.alertingSide(s.blindSpotLeft, s.blindSpotRight, leftChosen, rightChosen, s.timestampMs, nowWallMs)
        } else null

        val signal = if (source.available) state.turnSignal else null
        val rawSide = BlindSpotHold.signalSide(signal, true, true, SignalSourceStatus.readAtMs(state), nowWallMs)
        val limit = config.maxSpeedKmh
        // Histerezis: pencere açıkken eşik +HYSTERESIS; eşik çevresinde gidip gelen hız pencereyi titretmez.
        val tooFast = limit > 0 && state.displaySpeedKmh > limit + (if (showing) SPEED_HYSTERESIS_KMH else 0f)
        val chosen = { side: BlindSpotSide -> if (side == BlindSpotSide.LEFT) leftChosen else rightChosen }
        val signalOk = rawSide?.takeIf { !tooFast && chosen(it) }

        if (signalOk != signalSide) {
            signalSide = signalOk
            signalSinceMs = if (signalOk != null) nowMs else null
        }

        val d = hold.update(nowMs, radar ?: signalOk, alerting = radar != null)
        val frame = d?.let { shown ->
            val id = config.cameraFor(shown.side)
            val active = signalOk == shown.side
            if (id.isBlank()) null
            else SignalCameraFrame(shown.side, id, shown.alerting, signalActive = active, signalSinceMs = if (active) signalSinceMs else null)
        }
        showing = frame != null
        if (frame != null) return SignalCameraTick(frame, null, source)

        val block = when {
            !source.available && radar == null -> SignalCameraBlock.NO_SOURCE
            signal == TurnSignalState.HAZARD -> SignalCameraBlock.HAZARD
            rawSide != null && !chosen(rawSide) -> SignalCameraBlock.NO_CAMERA
            rawSide != null && tooFast -> SignalCameraBlock.TOO_FAST
            else -> SignalCameraBlock.IDLE
        }
        return SignalCameraTick(null, block, source)
    }

    companion object {
        const val SPEED_HYSTERESIS_KMH = 5f
    }
}

/**
 * Çerçeve ritmi. Aracın lamba fazı okunamadığından (CarProperty ~4 Hz, mandallı) ritim sinyal başlangıcından
 * üretilir: [PERIOD_MS] ≈ 86 çakma/dk, ECE R48'in 90±30/dk aralığında. Lambayla eş zamanlı olduğu iddia edilmez.
 */
object SignalBlink {
    const val PERIOD_MS = 700L
    const val ON_MS = 350L
    const val ON_ALPHA = 1f
    const val OFF_ALPHA = 0.22f
    /** Sinyal bitti, pencere kapanmayı bekliyor: sabit, sönük. */
    const val HOLD_ALPHA = 0.45f

    fun isOn(nowMs: Long, sinceMs: Long): Boolean = Math.floorMod(nowMs - sinceMs, PERIOD_MS) < ON_MS

    fun rimAlpha(frame: SignalCameraFrame, nowMs: Long): Float {
        val since = frame.signalSinceMs
        return when {
            frame.alerting -> ON_ALPHA
            !frame.signalActive || since == null -> HOLD_ALPHA
            isOn(nowMs, since) -> ON_ALPHA
            else -> OFF_ALPHA
        }
    }

    /** Bir sonraki ritim değişimine kalan süre (çizim döngüsünü gereksiz yere hızlı çevirmemek için). */
    fun msToNextEdge(nowMs: Long, sinceMs: Long): Long {
        val phase = Math.floorMod(nowMs - sinceMs, PERIOD_MS)
        return if (phase < ON_MS) ON_MS - phase else PERIOD_MS - phase
    }
}

/** Hangi ekranda gösterileceği (saf). [clusterLive] = gösterge penceremiz şu an bağlı mı. */
object SignalCameraRouting {
    fun onCluster(target: SignalCameraTarget, clusterLive: Boolean): Boolean =
        clusterLive && target != SignalCameraTarget.CENTER

    fun onCenter(target: SignalCameraTarget, clusterLive: Boolean): Boolean = when (target) {
        SignalCameraTarget.CENTER, SignalCameraTarget.BOTH -> true
        SignalCameraTarget.CLUSTER_ELSE_CENTER -> !clusterLive
        SignalCameraTarget.CLUSTER -> false
    }
}

/** Pencere boyutu (dp, saf). Daire kare; yuvarlatılmış dikdörtgen 4:3. Ekranın bir kısmıyla sınırlı. */
object SignalCameraGeometry {
    const val ROUNDED_ASPECT = 4f / 3f
    /** Gösterge: pencere genişliği kadran alanının en çok bu oranı (hız/yön okunur kalsın). */
    const val CLUSTER_MAX_WIDTH_FRACTION = 0.34f
    /** Orta ekran: kısa kenarın en çok bu oranı. */
    const val CENTER_MAX_FRACTION = 0.45f

    data class Extent(val widthDp: Float, val heightDp: Float)

    fun cluster(size: SignalCameraSize, shape: SignalCameraShape, areaWidthDp: Float, areaHeightDp: Float): Extent =
        fit(areaHeightDp * size.clusterFraction, shape, areaWidthDp * CLUSTER_MAX_WIDTH_FRACTION, areaHeightDp)

    fun center(size: SignalCameraSize, shape: SignalCameraShape, screenWidthDp: Float, screenHeightDp: Float): Extent {
        val cap = minOf(screenWidthDp, screenHeightDp) * CENTER_MAX_FRACTION
        return fit(minOf(size.centerDp.toFloat(), cap), shape, screenWidthDp * CENTER_MAX_FRACTION, cap)
    }

    private fun fit(height: Float, shape: SignalCameraShape, maxWidth: Float, maxHeight: Float): Extent {
        val aspect = if (shape == SignalCameraShape.CIRCLE) 1f else ROUNDED_ASPECT
        var h = height.coerceAtMost(maxHeight).coerceAtLeast(0f)
        if (h * aspect > maxWidth) h = maxWidth / aspect
        return Extent(h * aspect, h)
    }
}

/**
 * Kamera açma tekrar denemesi: açılamayan kimlik [backoffMs] boyunca yeniden denenmez (her sinyalde Camera2'yi
 * zorlamayız; DiLink 5'te Camera2 üçüncü taraf uygulamayı reddedebilir).
 */
class SignalCameraRetry(private val backoffMs: Long = BACKOFF_MS) {
    private val failedAt = mutableMapOf<String, Long>()

    fun mayOpen(cameraId: String, nowMs: Long): Boolean {
        val t = failedAt[cameraId] ?: return true
        return nowMs - t >= backoffMs
    }

    fun failed(cameraId: String, nowMs: Long) { failedAt[cameraId] = nowMs }
    fun succeeded(cameraId: String) { failedAt.remove(cameraId) }

    companion object {
        const val BACKOFF_MS = 15_000L
    }
}

/** Eşleme sihirbazında bir kameranın rolü. */
enum class CameraRole { LEFT, RIGHT, NONE }

/**
 * Kamera kimliği eşleme sihirbazı (saf, değişmez). Camera2 listesindeki kameralar sırayla önizlenir; kullanıcı her
 * biri için "sol ayna tarafı" / "sağ ayna tarafı" / "bu değil" der. Bir rol tek kameraya verilir (yenisi eskisini alır).
 * DiLink'te kimlik → fiziksel kamera eşlemesi doğrulanmadığından bu tek doğruluk kaynağıdır; tahmin yapılmaz.
 */
data class CameraMappingWizard(
    val ids: List<String>,
    val index: Int = 0,
    val leftId: String = "",
    val rightId: String = "",
) {
    val current: String? get() = ids.getOrNull(index)
    val done: Boolean get() = index >= ids.size
    /** "2 / 5" gibi; liste boşsa "0 / 0". */
    val progress: String get() = "${(index + 1).coerceAtMost(ids.size)} / ${ids.size}"

    fun roleOf(id: String): CameraRole = when (id) {
        leftId -> CameraRole.LEFT
        rightId -> CameraRole.RIGHT
        else -> CameraRole.NONE
    }

    fun assign(role: CameraRole): CameraMappingWizard {
        val id = current ?: return this
        var l = leftId
        var r = rightId
        when (role) {
            CameraRole.LEFT -> { l = id; if (r == id) r = "" }
            CameraRole.RIGHT -> { r = id; if (l == id) l = "" }
            CameraRole.NONE -> { if (l == id) l = ""; if (r == id) r = "" }
        }
        return copy(index = index + 1, leftId = l, rightId = r)
    }

    fun back(): CameraMappingWizard = copy(index = (index - 1).coerceAtLeast(0))

    companion object {
        /** Kayıtlı eşlemeyle başlar; listede olmayan (kaybolmuş) kimlikler düşer. */
        fun start(ids: List<String>, savedLeft: String, savedRight: String) = CameraMappingWizard(
            ids = ids.distinct(),
            leftId = savedLeft.takeIf { it in ids }.orEmpty(),
            rightId = savedRight.takeIf { it in ids && it != savedLeft }.orEmpty(),
        )
    }
}

/** Tek satırlık tanılama metni (saf). */
object SignalCameraDiagLine {
    fun of(tick: SignalCameraTick?, camera: String?, clusterLive: Boolean, target: SignalCameraTarget): String {
        val parts = mutableListOf<String>()
        parts += "Sinyal: " + (tick?.source?.label ?: SignalSourceStatus.NONE.label)
        val f = tick?.frame
        parts += when {
            f != null -> "Açık · ${if (f.side == BlindSpotSide.LEFT) "sol" else "sağ"} · kamera ${f.cameraId}" +
                if (f.alerting) " · radar" else if (!f.signalActive) " · kapanıyor" else ""
            tick?.block != null -> tick.block.label
            else -> "Bekliyor"
        }
        parts += when {
            SignalCameraRouting.onCluster(target, clusterLive) && SignalCameraRouting.onCenter(target, clusterLive) -> "gösterge + orta ekran"
            SignalCameraRouting.onCluster(target, clusterLive) -> "gösterge"
            SignalCameraRouting.onCenter(target, clusterLive) -> "orta ekran"
            else -> "gösterge bağlı değil"
        }
        if (!camera.isNullOrBlank()) parts += camera
        return parts.joinToString(" · ")
    }
}
