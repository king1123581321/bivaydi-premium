package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.DoorStates
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.Tire
import com.bivaydi.premium.core.vehicle.model.TireSet
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot

/**
 * BYD DiLink çerçeve API'si `android.hardware.bydauto.*` — SAF kısım (Android'siz, birim testli).
 *
 * Kaynaklar ve doğrulama düzeyi: docs/vehicle-controls-research.md §3. Kısaca:
 * - Sınıf/yöntem adları birden çok bağımsız açık kaynak projede ve araçtan alınmış yöntem dökümlerinde aynı
 *   (OverDrive MIT, SharkHub, byd-trip-stats, byd-dashvoice MIT, adricl/byd-tablet-decompiled). Bu araçta
 *   (Seal U EV, DiLink 5 / Android 12) **denenmedi**; tanılama ekranı ilk gerçek sonucu gösterir.
 * - Değer kodlamaları (vites sabitleri, kapı/kilit durumları) önce çalışma anında sınıfın kendi `static final`
 *   sabitlerinden okunur; yoksa aşağıdaki, en az iki kaynakta görülen varsayılanlar kullanılır.
 */
enum class BydAutoDevice(val className: String, val permKey: String, val label: String) {
    SPEED("android.hardware.bydauto.speed.BYDAutoSpeedDevice", "SPEED", "Hız"),
    GEARBOX("android.hardware.bydauto.gearbox.BYDAutoGearboxDevice", "GEARBOX", "Vites"),
    STATISTIC("android.hardware.bydauto.statistic.BYDAutoStatisticDevice", "STATISTIC", "SoC / menzil"),
    TYRE("android.hardware.bydauto.tyre.BYDAutoTyreDevice", "TYRE", "Lastik"),
    INSTRUMENT("android.hardware.bydauto.instrument.BYDAutoInstrumentDevice", "INSTRUMENT", "Gösterge (dış sıcaklık)"),
    LIGHT("android.hardware.bydauto.light.BYDAutoLightDevice", "LIGHT", "Işık (sinyal)"),
    BODYWORK("android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice", "BODYWORK", "Gövde (kapılar)"),
    DOOR_LOCK("android.hardware.bydauto.doorlock.BYDAutoDoorLockDevice", "DOOR_LOCK", "Kapı kilidi"),
    AC("android.hardware.bydauto.ac.BYDAutoAcDevice", "AC", "Klima"),
    ;

    val simpleName: String get() = className.substringAfterLast('.')

    companion object {
        fun ofClassName(name: String): BydAutoDevice? = entries.firstOrNull { it.className == name || it.simpleName == name }
    }
}

/** `android.permission.BYDAUTO_<CİHAZ>_{COMMON,GET,SET}` (adlar birden çok kaynakta doğrulandı; koruma düzeyi aygıta göre değişir). */
object BydAutoPermissions {
    const val PREFIX = "android.permission.BYDAUTO_"
    enum class Kind { COMMON, GET, SET }

    fun name(d: BydAutoDevice, k: Kind): String = "$PREFIX${d.permKey}_${k.name}"

    /** Cihazın okuması için gereken izinler (COMMON = getInstance kapısı; GET = getter kapısı). */
    fun readPermissions(d: BydAutoDevice): List<String> = listOf(name(d, Kind.COMMON), name(d, Kind.GET))

    /** Yalnız konfor cihazının (klima) yazma izni. Diğer cihazların _SET izni ne bildirilir ne verdirilir. */
    val COMFORT_SET: Set<String> = setOf(name(BydAutoDevice.AC, Kind.SET))

    /** Manifestte bildirilen ve `pm grant` ile verdirilmesine izin verilen TAM liste. */
    val DECLARED: List<String> = BydAutoDevice.entries.flatMap { readPermissions(it) } + COMFORT_SET

    private val NAME = Regex("""^android\.permission\.BYDAUTO_[A-Z]+(_[A-Z]+)*_(COMMON|GET|SET)$""")

    /** Biçim doğru mu (BYDAUTO_ ön eki, büyük harf, COMMON/GET/SET son eki). */
    fun isWellFormed(perm: String): Boolean = NAME.matches(perm)

    /**
     * `pm grant <kendi paketimiz> <izin>` için izin adı kabul edilir mi: biçim doğru VE [DECLARED] listesinde.
     * Sürüş dinamiği cihazlarının _SET izni (ör. GEARBOX_SET) listede olmadığından asla geçmez.
     */
    fun isGrantable(perm: String): Boolean = isWellFormed(perm) && perm in DECLARED

    fun grantCommand(ownPackage: String, perm: String): String? =
        if (isGrantable(perm)) "pm grant $ownPackage $perm" else null
}

/**
 * Yansıma çağrı BEYAZ LİSTESİ (CLAUDE.md: sürüş dinamiğine yazma YASAK). [BydAutoSource] ve
 * [com.bivaydi.premium.core.vehicle.control.BydAutoComfortBackend] her `Method.invoke`'dan önce [check] çağırır.
 *
 * - OKUMA: yalnız aşağıdaki getter'lar (cihaz + ad + parametre sayısı TAM eşleşme).
 * - YAZMA: yalnız klima cihazında `start`/`stop`/`setAcWindLevel`/`setAcTemperature` (topluluk kaynağında gerçek
 *   donanımda denenmiş; bkz. araştırma belgesi). Cam/bagaj/sunroof/kilit/ışık setter'ları "bulundu ama doğrulanmadı"
 *   olarak yalnız tanılamada listelenir, ÇAĞRILMAZ.
 * - Ek savunma: adı sürüş dinamiği çağrıştıran ya da ham/genel (set, setInt, setBuffer…) her yazma reddedilir;
 *   yazma yalnız klima cihazında olabilir.
 */
object BydAutoMethodPolicy {
    data class Sig(val device: BydAutoDevice, val method: String, val params: Int)

    sealed interface Verdict {
        object Allowed : Verdict { override fun toString() = "Allowed" }
        data class Rejected(val reason: String, val drivingDynamics: Boolean = false) : Verdict
    }

    val READS: Set<Sig> = setOf(
        Sig(BydAutoDevice.SPEED, "getCurrentSpeed", 0),
        Sig(BydAutoDevice.SPEED, "getSpeedValue", 0),
        Sig(BydAutoDevice.GEARBOX, "getGearboxAutoModeType", 0),
        Sig(BydAutoDevice.STATISTIC, "getElecPercentageValue", 0),
        Sig(BydAutoDevice.STATISTIC, "getElecDrivingRangeValue", 0),
        Sig(BydAutoDevice.TYRE, "getTyrePressureValue", 1),
        Sig(BydAutoDevice.INSTRUMENT, "getOutCarTemperature", 0),
        Sig(BydAutoDevice.LIGHT, "getTurnLightFlashState", 0),
        Sig(BydAutoDevice.BODYWORK, "getDoorState", 1),
        Sig(BydAutoDevice.DOOR_LOCK, "getDoorLockStatus", 1),
        Sig(BydAutoDevice.AC, "getAcStartState", 0),
        Sig(BydAutoDevice.AC, "getAcWindLevel", 0),
        Sig(BydAutoDevice.AC, "getTemprature", 1), // BYD'nin yazımı ("Temprature") böyle
    )

    /** Konfor yazmaları: YALNIZ klima. */
    val COMFORT_WRITES: Set<Sig> = setOf(
        Sig(BydAutoDevice.AC, "start", 1),
        Sig(BydAutoDevice.AC, "stop", 1),
        Sig(BydAutoDevice.AC, "setAcWindLevel", 2),
        Sig(BydAutoDevice.AC, "setAcTemperature", 4),
    )

    /** Araç dökümlerinde görülen ama değer alanı/etkisi doğrulanmamış konfor setter'ları: yalnız tanılamada listelenir. */
    val UNVERIFIED_COMFORT: Map<BydAutoDevice, List<String>> = mapOf(
        BydAutoDevice.BODYWORK to listOf("setWindowOpenPercent", "setWindowControlState", "settingLuggage", "setSunroofState", "setSunroofPosition"),
        BydAutoDevice.DOOR_LOCK to listOf("setAllDoorsLock", "setDoorLockState"),
        BydAutoDevice.LIGHT to listOf("setReadingLightState", "setAmbientLightState", "setAtmosphereLampState"),
        BydAutoDevice.AC to listOf("setAcWindMode", "setAcDefrostState", "setAcCycleMode", "setAcControlMode"),
    )

    /** Ham / genel kanal adları (özellik kimliğiyle her şeye yazabilir): asla. */
    private val RAW_NAMES = setOf("set", "setint", "setbuffer", "setdouble", "setfloat", "setstring", "setbytes", "setintarray", "postevent", "sendcommand")

    /** Sürüş dinamiği / güvenlik çağrışımlı parçalar (küçük harfe çevrilmiş yöntem adında aranır). */
    private val DRIVING_TOKENS = listOf(
        "gear", "drive", "driving", "regen", "feedback", "steer", "brake", "epb", "throttle", "accelerat", "pedal", "torque",
        "motor", "engine", "adas", "cruise", "lane", "pilot", "autonom", "park", "esp", "esc", "abs", "tcs", "traction",
        "suspension", "damp", "speed", "powermode", "power_mode", "energymode", "sportmode", "ecomode", "simulate", "test",
        "ota", "can", "raw", "uds", "diag",
    )

    /** Yazma için hiç izin verilmeyen cihazlar (yalnız okunur). */
    private val READ_ONLY_DEVICES = setOf(
        BydAutoDevice.SPEED, BydAutoDevice.GEARBOX, BydAutoDevice.STATISTIC, BydAutoDevice.TYRE, BydAutoDevice.INSTRUMENT,
    )

    fun isGetter(method: String): Boolean = method.startsWith("get") || method.startsWith("is")

    /** Yöntem adı sürüş dinamiği / ham kanal çağrıştırıyor mu (yalnız yazmalarda uygulanır). */
    fun isDrivingDynamicsWrite(method: String): Boolean {
        val n = method.lowercase()
        if (n in RAW_NAMES) return true
        return DRIVING_TOKENS.any { n.contains(it) }
    }

    fun check(device: BydAutoDevice?, method: String, params: Int): Verdict {
        if (device == null) return Verdict.Rejected("bilinmeyen BYDAuto sınıfı")
        val sig = Sig(device, method, params)
        if (isGetter(method)) {
            return if (sig in READS) Verdict.Allowed else Verdict.Rejected("okuma beyaz listesinde yok: ${device.simpleName}.$method/$params")
        }
        if (isDrivingDynamicsWrite(method)) {
            return Verdict.Rejected("sürüş dinamiği / ham kanal yazması: ${device.simpleName}.$method — hiçbir koşulda", drivingDynamics = true)
        }
        if (device in READ_ONLY_DEVICES) return Verdict.Rejected("${device.simpleName} yalnız okunur", drivingDynamics = device == BydAutoDevice.GEARBOX)
        return if (sig in COMFORT_WRITES) Verdict.Allowed else Verdict.Rejected("konfor yazma beyaz listesinde yok: ${device.simpleName}.$method/$params")
    }

    fun check(className: String, method: String, params: Int): Verdict = check(BydAutoDevice.ofClassName(className), method, params)
}

/** BYDAuto'dan tek okuma; okunamayan/anlamsız her alan null (tahmin yok). */
data class BydAutoReading(
    val speedKmh: Float? = null,
    val gear: Gear? = null,
    val socPercent: Float? = null,
    val rangeKm: Float? = null,
    val turnSignal: TurnSignalState? = null,
    val tires: TireSet? = null,
    val outsideTempC: Float? = null,
    val doors: DoorStates? = null,
    val locked: Boolean? = null,
    val timestampMs: Long = 0L,
) {
    val hasAny: Boolean
        get() = speedKmh != null || gear != null || socPercent != null || rangeKm != null || turnSignal != null ||
            tires != null || outsideTempC != null || doors != null || locked != null
}

/**
 * Ham BYDAuto değerlerinin modele eşlenmesi (saf; birim testli). [consts] çalışma anında sınıftan okunan
 * `static final int` sabitleridir; yoksa varsayılanlar (kaynaklı) kullanılır.
 */
object BydAutoMapping {
    // BYDAutoGearboxDevice.GEARBOX_AUTO_MODE_* (luizfasiqueira/byd-car-sdk + Car-Staus-Helper stub'ları aynı)
    val GEAR_DEFAULTS = mapOf("GEARBOX_AUTO_MODE_P" to 1, "GEARBOX_AUTO_MODE_R" to 2, "GEARBOX_AUTO_MODE_N" to 3, "GEARBOX_AUTO_MODE_D" to 4, "GEARBOX_AUTO_MODE_M" to 5)
    // BYDAutoBodyworkDevice (adricl stub'ı): BODYWORK_STATE_CLOSED=0, OPEN=1, UNDEFINED=255
    const val DOOR_CLOSED_DEFAULT = 0
    const val DOOR_OPEN_DEFAULT = 1
    // BYDAutoDoorLockDevice (adricl stub'ı; OverDrive aynı alan): STATE_UNLOCK=1, STATE_LOCK=2, INVALID=0
    const val LOCK_DEFAULT = 2
    const val UNLOCK_DEFAULT = 1
    // BYDAutoTyreDevice.TYRE_COMMAND_AREA_* (iki stub aynı)
    val TYRE_AREA_DEFAULTS = mapOf("TYRE_COMMAND_AREA_LEFT_FRONT" to 1, "TYRE_COMMAND_AREA_RIGHT_FRONT" to 2, "TYRE_COMMAND_AREA_LEFT_REAR" to 3, "TYRE_COMMAND_AREA_RIGHT_REAR" to 4)
    // BYDAutoAcDevice.AC_POWER_ON/OFF (iki stub aynı)
    const val AC_POWER_ON_DEFAULT = 1
    const val AC_POWER_OFF_DEFAULT = 0

    fun gearOf(raw: Int?, consts: Map<String, Int> = emptyMap()): Gear? {
        if (raw == null) return null
        fun c(n: String): Int? = consts[n] ?: GEAR_DEFAULTS[n]
        return when (raw) {
            c("GEARBOX_AUTO_MODE_P") -> Gear.P
            c("GEARBOX_AUTO_MODE_R") -> Gear.R
            c("GEARBOX_AUTO_MODE_N") -> Gear.N
            c("GEARBOX_AUTO_MODE_D"), c("GEARBOX_AUTO_MODE_M") -> Gear.D
            consts["GEARBOX_AUTO_MODE_S"] -> Gear.D
            else -> null
        }
    }

    /** km/s (bazı yazılımlarda int, bazılarında double). Negatif → mutlak; >300 anlamsız. */
    fun speedKmhOf(v: Number?): Float? {
        val f = v?.toFloat()?.takeIf { it.isFinite() } ?: return null
        return kotlin.math.abs(f).takeIf { it <= 300f }
    }

    /** % (double). 0 anlamsız kabul edilir (D5'te ilk okumada 0 görülüyor). */
    fun socOf(v: Number?): Float? = v?.toFloat()?.takeIf { it.isFinite() && it > 0f && it <= 100f }

    fun rangeOf(v: Number?): Float? = v?.toFloat()?.takeIf { it.isFinite() && it > 0f && it <= 2000f }

    /** Ham int kPa (OverDrive `BydVehicleData`). 50–600 dışı anlamsız. */
    fun tyreKpaOf(v: Number?): Float? = v?.toFloat()?.takeIf { it.isFinite() && it in 50f..600f }

    fun tiresOf(fl: Number?, fr: Number?, rl: Number?, rr: Number?): TireSet? {
        val k = listOf(fl, fr, rl, rr).map { tyreKpaOf(it) }
        if (k.any { it == null }) return null
        return TireSet(Tire(k[0]!!, null), Tire(k[1]!!, null), Tire(k[2]!!, null), Tire(k[3]!!, null))
    }

    /**
     * Dış sıcaklık °C. Tam 0 kabul EDİLMEZ: DiLink 5'te dinleyici kaydedilmeden 0 okunduğu bildirildi
     * (byd-trip-stats DILINK5-PORT); gerçek 0 °C bu yüzden "—" görünür (bilinçli).
     */
    fun outsideTempOf(v: Number?): Float? = v?.toFloat()?.takeIf { it.isFinite() && it != 0f && it in -40f..60f }

    /** `getTurnLightFlashState`: bit0 = sol, bit1 = sağ (OverDrive `BydEvent`). Diğer değerler bilinmiyor. */
    fun turnSignalOf(raw: Int?): TurnSignalState? = when (raw) {
        0 -> TurnSignalState.NONE
        1 -> TurnSignalState.LEFT
        2 -> TurnSignalState.RIGHT
        3 -> TurnSignalState.HAZARD
        else -> null
    }

    /** Kapı: açık → true, kapalı → false, diğer (255 = tanımsız vb.) → null. */
    fun doorOpenOf(raw: Int?, open: Int = DOOR_OPEN_DEFAULT, closed: Int = DOOR_CLOSED_DEFAULT): Boolean? = when (raw) {
        null -> null
        open -> true
        closed -> false
        else -> null
    }

    fun lockedOf(raw: Int?, lock: Int = LOCK_DEFAULT, unlock: Int = UNLOCK_DEFAULT): Boolean? = when (raw) {
        null -> null
        lock -> true
        unlock -> false
        else -> null
    }

    fun acPowerOf(raw: Int?, on: Int = AC_POWER_ON_DEFAULT, off: Int = AC_POWER_OFF_DEFAULT): Boolean? = when (raw) {
        null -> null
        on -> true
        off -> false
        else -> null
    }
}

/** Bir BYDAuto izninin bu cihazdaki durumu. */
data class BydPermState(
    val name: String,
    /** İzin bu cihazda tanımlı mı. */
    val defined: Boolean,
    /** "normal" / "dangerous" / "signature" / "signature|privileged"…; tanımsızsa null. */
    val protection: String?,
    val granted: Boolean?,
) {
    /** Çalışma anında `pm grant` ile verilebilir ve henüz verilmemiş mi. */
    val needsAdbGrant: Boolean get() = defined && granted == false && protection == "dangerous" && BydAutoPermissions.isGrantable(name)
}

data class BydDeviceStatus(
    val device: BydAutoDevice,
    val classFound: Boolean,
    val instanceOk: Boolean,
    val error: String?,
    val permissions: List<BydPermState>,
    /** Örnek okunan değerler (ad → değer ya da hata). */
    val samples: List<Pair<String, String>> = emptyList(),
    /** Sınıfta bulunan ama doğrulanmadığı için ÇAĞRILMAYAN konfor setter'ları. */
    val unverifiedSetters: List<String> = emptyList(),
) {
    val readable: Boolean get() = instanceOk && samples.any { !it.second.startsWith("✗") }
}

/** BYDAuto tanılaması (Bağlantı & Tanılama → Araç verisi kaynakları). */
data class BydAutoProbe(
    val tried: Boolean,
    /** Sınıfların nereden yüklendiği ("çerçeve (boot classpath)" ya da "paket: …"); bulunamadıysa null. */
    val classSource: String?,
    val devices: List<BydDeviceStatus>,
    val note: String?,
    val probedAtMs: Long,
) {
    val classesFound: Boolean get() = devices.any { it.classFound }
    val anyReadable: Boolean get() = devices.any { it.readable }
    val missingGrants: List<String> get() = devices.flatMap { d -> d.permissions.filter { it.needsAdbGrant }.map { it.name } }.distinct()

    companion object {
        val NotTried = BydAutoProbe(false, null, emptyList(), null, 0L)
    }
}

/** Birincil kaynak olarak BYDAuto okumasının anlık görüntüsü (saf). Vermediği alanlar null. */
fun BydAutoMapping.snapshotOf(x: BydAutoReading): VehicleSnapshot = VehicleSnapshot(
    source = DataSourceKind.BYD_AUTO,
    oemSpeedKmh = x.speedKmh,
    gear = x.gear ?: Gear.UNKNOWN,
    socPercent = x.socPercent,
    sohPercent = null,
    hvVoltage = null,
    lv12Voltage = null,
    powerKw = null,
    rangeKm = x.rangeKm,
    tires = x.tires,
    turnSignal = when (x.turnSignal) {
        TurnSignalState.LEFT -> TurnSignal.LEFT
        TurnSignalState.RIGHT -> TurnSignal.RIGHT
        TurnSignalState.NONE, TurnSignalState.HAZARD, null -> TurnSignal.NONE
    },
    timestampMs = x.timestampMs,
    turnSignalState = x.turnSignal,
    outsideTempC = x.outsideTempC,
    doors = x.doors,
    locked = x.locked,
)
