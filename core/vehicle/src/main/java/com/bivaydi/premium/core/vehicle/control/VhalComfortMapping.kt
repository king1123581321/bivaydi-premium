package com.bivaydi.premium.core.vehicle.control

/**
 * Android 12 standart VHAL konfor özellik kimlikleri (android.car.VehiclePropertyIds). Değerler `types.hal`
 * bit düzeninden: kimlik | SYSTEM(0x10000000) | tür | alan. Aynı düzen araçta okunan PERF_VEHICLE_SPEED
 * (0x11600207) ile uyumludur. BYD'ye özgü kimlik YOKTUR (doğrulanmadı; bkz. docs/vehicle-controls-research.md).
 */
object VhalComfortIds {
    const val HVAC_FAN_SPEED = 356517120          // 0x15400500 int, SEAT
    const val HVAC_TEMPERATURE_CURRENT = 358614274 // 0x15600502 float, SEAT (salt okunur)
    const val HVAC_TEMPERATURE_SET = 358614275     // 0x15600503 float, SEAT
    const val HVAC_DEFROSTER = 320865540           // 0x13200504 boolean, WINDOW
    const val HVAC_AC_ON = 354419973               // 0x15200505 boolean, SEAT
    const val HVAC_SEAT_TEMPERATURE = 356517131    // 0x1540050B int, SEAT (− soğutma, + ısıtma)
    const val HVAC_POWER_ON = 354419984            // 0x15200510 boolean, SEAT
    const val HVAC_SEAT_VENTILATION = 356517139    // 0x15400513 int, SEAT
    const val DOOR_POS = 373295872                 // 0x16400B00 int, DOOR (0 kapalı … max açık)
    const val DOOR_LOCK = 371198722                // 0x16200B02 boolean, DOOR (true = kilitli)
    const val WINDOW_POS = 322964416               // 0x13400BC0 int, WINDOW (0 kapalı … max açık)
    const val CABIN_LIGHTS_STATE = 289410817       // 0x11400F01 int, GLOBAL (salt okunur)
    const val CABIN_LIGHTS_SWITCH = 289410818      // 0x11400F02 int, GLOBAL (VehicleLightSwitch)

    // VehicleAreaSeat
    const val SEAT_ROW_1_LEFT = 0x1
    const val SEAT_ROW_1_RIGHT = 0x4
    // VehicleAreaWindow
    const val WIN_FRONT_WINDSHIELD = 0x1
    const val WIN_REAR_WINDSHIELD = 0x2
    const val WIN_ROW_1_LEFT = 0x10
    const val WIN_ROW_1_RIGHT = 0x40
    const val WIN_ROW_2_LEFT = 0x100
    const val WIN_ROW_2_RIGHT = 0x400
    const val WIN_ROOF_TOP_1 = 0x10000
    // VehicleAreaDoor
    const val DOOR_REAR = 0x20000000
    // VehicleLightSwitch
    const val LIGHT_OFF = 0
    const val LIGHT_ON = 1

    const val PERM_CLIMATE = "android.car.permission.CONTROL_CAR_CLIMATE"
    const val PERM_DOORS = "android.car.permission.CONTROL_CAR_DOORS"
    const val PERM_WINDOWS = "android.car.permission.CONTROL_CAR_WINDOWS"
    const val PERM_INTERIOR_LIGHTS = "android.car.permission.CONTROL_CAR_INTERIOR_LIGHTS"

    /** VehiclePropertyAccess: WRITE biti. */
    const val ACCESS_WRITE = 0x2

    fun name(id: Int): String = when (id) {
        HVAC_FAN_SPEED -> "HVAC_FAN_SPEED"; HVAC_TEMPERATURE_CURRENT -> "HVAC_TEMPERATURE_CURRENT"
        HVAC_TEMPERATURE_SET -> "HVAC_TEMPERATURE_SET"; HVAC_DEFROSTER -> "HVAC_DEFROSTER"; HVAC_AC_ON -> "HVAC_AC_ON"
        HVAC_SEAT_TEMPERATURE -> "HVAC_SEAT_TEMPERATURE"; HVAC_POWER_ON -> "HVAC_POWER_ON"
        HVAC_SEAT_VENTILATION -> "HVAC_SEAT_VENTILATION"; DOOR_POS -> "DOOR_POS"; DOOR_LOCK -> "DOOR_LOCK"
        WINDOW_POS -> "WINDOW_POS"; CABIN_LIGHTS_STATE -> "CABIN_LIGHTS_STATE"; CABIN_LIGHTS_SWITCH -> "CABIN_LIGHTS_SWITCH"
        else -> "0x%08X".format(id)
    }
}

/** Tek bir VHAL yazması. [value]: Boolean, Int ya da Float. */
data class VhalWrite(val propId: Int, val areaId: Int, val value: Any)

/** Araç yapılandırmasının mapping'in gördüğü kısmı (gerçekte CarPropertyConfig; testte sahte). */
interface VhalConfigView {
    /** Özellik yoksa null. */
    fun areaIds(propId: Int): List<Int>?
    fun intRange(propId: Int, areaId: Int): IntRange?
    fun floatRange(propId: Int, areaId: Int): ClosedFloatingPointRange<Float>?
}

sealed interface VhalPlan {
    data class Writes(val writes: List<VhalWrite>) : VhalPlan
    data class Unsupported(val reason: String) : VhalPlan
    data class Invalid(val reason: String) : VhalPlan
}

/** [ComfortCommand] → VHAL yazmaları (saf; birim testli). Sürüş dinamiği kimliği bu tabloda YOKTUR. */
object VhalComfortMapping {
    /** Özelliğin yazılan ana kimliği; null = Android 12 standart VHAL'de karşılığı yok. */
    fun primaryProp(f: ComfortFeature): Int? = when (f) {
        ComfortFeature.CLIMATE_POWER -> VhalComfortIds.HVAC_POWER_ON
        ComfortFeature.CLIMATE_TEMP -> VhalComfortIds.HVAC_TEMPERATURE_SET
        ComfortFeature.AC -> VhalComfortIds.HVAC_AC_ON
        ComfortFeature.FAN -> VhalComfortIds.HVAC_FAN_SPEED
        ComfortFeature.DEFROST_FRONT, ComfortFeature.DEFROST_REAR -> VhalComfortIds.HVAC_DEFROSTER
        ComfortFeature.SEAT_HEAT -> VhalComfortIds.HVAC_SEAT_TEMPERATURE
        ComfortFeature.SEAT_VENT -> VhalComfortIds.HVAC_SEAT_VENTILATION
        ComfortFeature.WINDOWS, ComfortFeature.SUNROOF -> VhalComfortIds.WINDOW_POS
        ComfortFeature.TRUNK -> VhalComfortIds.DOOR_POS
        ComfortFeature.INTERIOR_LIGHT -> VhalComfortIds.CABIN_LIGHTS_SWITCH
        ComfortFeature.DOOR_LOCK -> VhalComfortIds.DOOR_LOCK
        ComfortFeature.SUNSHADE, ComfortFeature.AMBIENT_LIGHT -> null
    }

    /** Özelliğin bu yolda gerektirdiği alan (aynı kimliği paylaşan özellikleri ayırır); null = herhangi biri. */
    fun requiredArea(f: ComfortFeature): Int? = when (f) {
        ComfortFeature.DEFROST_FRONT -> VhalComfortIds.WIN_FRONT_WINDSHIELD
        ComfortFeature.DEFROST_REAR -> VhalComfortIds.WIN_REAR_WINDSHIELD
        ComfortFeature.SUNROOF -> VhalComfortIds.WIN_ROOF_TOP_1
        ComfortFeature.TRUNK -> VhalComfortIds.DOOR_REAR
        ComfortFeature.WINDOWS -> VhalComfortIds.WIN_ROW_1_LEFT
        else -> null
    }

    fun permission(f: ComfortFeature): String? = when (f) {
        ComfortFeature.CLIMATE_POWER, ComfortFeature.CLIMATE_TEMP, ComfortFeature.AC, ComfortFeature.FAN,
        ComfortFeature.DEFROST_FRONT, ComfortFeature.DEFROST_REAR, ComfortFeature.SEAT_HEAT, ComfortFeature.SEAT_VENT -> VhalComfortIds.PERM_CLIMATE
        ComfortFeature.WINDOWS, ComfortFeature.SUNROOF -> VhalComfortIds.PERM_WINDOWS
        ComfortFeature.TRUNK, ComfortFeature.DOOR_LOCK -> VhalComfortIds.PERM_DOORS
        ComfortFeature.INTERIOR_LIGHT -> VhalComfortIds.PERM_INTERIOR_LIGHTS
        ComfortFeature.SUNSHADE, ComfortFeature.AMBIENT_LIGHT -> null
    }

    /** [bit]'i içeren alan (alanlar bit maskesidir: sürücü bölgesi 0x1|0x2 gibi birleşik olabilir). */
    fun areaContaining(areas: List<Int>, bit: Int): Int? = areas.firstOrNull { it and bit == bit }

    fun seatBit(s: SeatPos): Int = if (s == SeatPos.DRIVER) VhalComfortIds.SEAT_ROW_1_LEFT else VhalComfortIds.SEAT_ROW_1_RIGHT

    fun windowBits(w: WindowPos): List<Int> = when (w) {
        WindowPos.DRIVER -> listOf(VhalComfortIds.WIN_ROW_1_LEFT)
        WindowPos.PASSENGER -> listOf(VhalComfortIds.WIN_ROW_1_RIGHT)
        WindowPos.REAR_LEFT -> listOf(VhalComfortIds.WIN_ROW_2_LEFT)
        WindowPos.REAR_RIGHT -> listOf(VhalComfortIds.WIN_ROW_2_RIGHT)
        WindowPos.ALL -> listOf(VhalComfortIds.WIN_ROW_1_LEFT, VhalComfortIds.WIN_ROW_1_RIGHT, VhalComfortIds.WIN_ROW_2_LEFT, VhalComfortIds.WIN_ROW_2_RIGHT)
    }

    /** Sürücü bölgesi alanı: 0x1 bitini içeren, yoksa ilk alan. */
    fun driverZone(areas: List<Int>): Int? = areaContaining(areas, VhalComfortIds.SEAT_ROW_1_LEFT) ?: areas.firstOrNull()

    /**
     * Komutun yazma planı. [current]: (kimlik, alan) → güncel değer (adım komutları için); okunamazsa null →
     * adım komutu GÖNDERİLMEZ (tahmin yok).
     */
    fun plan(cmd: ComfortCommand, cfg: VhalConfigView, current: (Int, Int) -> Any?): VhalPlan {
        val prop = primaryProp(cmd.feature) ?: return VhalPlan.Unsupported("Android 12 standart VHAL'de ${cmd.feature.label} kimliği yok")
        val areas = cfg.areaIds(prop) ?: return VhalPlan.Unsupported("Araç ${VhalComfortIds.name(prop)} özelliğini bildirmiyor")
        fun one(area: Int?, value: Any): VhalPlan =
            if (area == null) VhalPlan.Unsupported("${cmd.feature.label}: uygun alan yok") else VhalPlan.Writes(listOf(VhalWrite(prop, area, value)))
        return when (cmd) {
            is ComfortCommand.ClimatePower -> one(driverZone(areas), cmd.on)
            is ComfortCommand.AirConditioning -> one(driverZone(areas), cmd.on)
            is ComfortCommand.SetTemperature -> {
                val a = driverZone(areas) ?: return VhalPlan.Unsupported("Sıcaklık alanı yok")
                val r = cfg.floatRange(prop, a)
                if (r != null && cmd.celsius !in r) VhalPlan.Invalid("Sıcaklık aracın aralığında değil (${r.start}–${r.endInclusive} °C)")
                else one(a, cmd.celsius)
            }
            is ComfortCommand.StepTemperature -> {
                val a = driverZone(areas) ?: return VhalPlan.Unsupported("Sıcaklık alanı yok")
                val cur = (current(prop, a) as? Number)?.toFloat() ?: return VhalPlan.Invalid("Mevcut sıcaklık okunamadı; adım gönderilmedi")
                val r = cfg.floatRange(prop, a) ?: (ComfortCommand.TEMP_MIN_C..ComfortCommand.TEMP_MAX_C)
                val next = (cur + if (cmd.up) ComfortCommand.TEMP_STEP_C else -ComfortCommand.TEMP_STEP_C).coerceIn(r.start, r.endInclusive)
                if (next == cur) VhalPlan.Invalid("Sıcaklık zaten sınırda (${cur} °C)") else one(a, next)
            }
            is ComfortCommand.SetFan -> {
                val a = driverZone(areas) ?: return VhalPlan.Unsupported("Fan alanı yok")
                val r = cfg.intRange(prop, a)
                if (r != null && cmd.level !in r) VhalPlan.Invalid("Fan kademesi aracın aralığında değil (${r.first}–${r.last})") else one(a, cmd.level)
            }
            is ComfortCommand.StepFan -> {
                val a = driverZone(areas) ?: return VhalPlan.Unsupported("Fan alanı yok")
                val r = cfg.intRange(prop, a) ?: return VhalPlan.Invalid("Fan aralığı okunamadı")
                val cur = (current(prop, a) as? Number)?.toInt() ?: return VhalPlan.Invalid("Mevcut fan kademesi okunamadı")
                val next = when {
                    cmd.up && cur >= r.last -> if (cmd.wrap) r.first else r.last
                    cmd.up -> cur + 1
                    cur <= r.first -> r.first
                    else -> cur - 1
                }
                if (next == cur) VhalPlan.Invalid("Fan zaten sınırda ($cur)") else one(a, next)
            }
            is ComfortCommand.Defrost -> {
                val bit = if (cmd.target == DefrostTarget.FRONT) VhalComfortIds.WIN_FRONT_WINDSHIELD else VhalComfortIds.WIN_REAR_WINDSHIELD
                one(areaContaining(areas, bit), cmd.on)
            }
            is ComfortCommand.SeatHeat, is ComfortCommand.SeatVent -> {
                val seat = if (cmd is ComfortCommand.SeatHeat) cmd.seat else (cmd as ComfortCommand.SeatVent).seat
                val level = if (cmd is ComfortCommand.SeatHeat) cmd.level else (cmd as ComfortCommand.SeatVent).level
                val a = areaContaining(areas, seatBit(seat)) ?: return VhalPlan.Unsupported("${seat.label} koltuğu için alan yok")
                val r = cfg.intRange(prop, a)
                // HVAC_SEAT_TEMPERATURE: pozitif ısıtma. Aralığın üstü bilinmiyorsa kademe 0–3 kabul edilmez (tahmin yok).
                if (r == null) VhalPlan.Invalid("Koltuk kademe aralığı okunamadı")
                else if (level !in 0..r.last) VhalPlan.Invalid("Kademe aracın aralığında değil (0–${r.last})")
                else one(a, level)
            }
            is ComfortCommand.Window -> {
                val writes = ArrayList<VhalWrite>()
                for (bit in windowBits(cmd.which)) {
                    val a = areaContaining(areas, bit) ?: continue
                    val target = if (cmd.open) (cfg.intRange(prop, a)?.last ?: return VhalPlan.Invalid("Cam açıklık aralığı okunamadı")) else 0
                    writes += VhalWrite(prop, a, target)
                }
                if (writes.isEmpty()) VhalPlan.Unsupported("${cmd.which.label}: araç bu camı bildirmiyor") else VhalPlan.Writes(writes)
            }
            is ComfortCommand.Sunroof -> {
                val a = areaContaining(areas, VhalComfortIds.WIN_ROOF_TOP_1) ?: return VhalPlan.Unsupported("Araç sunroof alanı bildirmiyor")
                val target = if (cmd.open) (cfg.intRange(prop, a)?.last ?: return VhalPlan.Invalid("Sunroof aralığı okunamadı")) else 0
                one(a, target)
            }
            is ComfortCommand.Trunk -> {
                val a = areaContaining(areas, VhalComfortIds.DOOR_REAR) ?: return VhalPlan.Unsupported("Araç bagaj kapağı alanı bildirmiyor")
                val target = if (cmd.open) (cfg.intRange(prop, a)?.last ?: return VhalPlan.Invalid("Bagaj aralığı okunamadı")) else 0
                one(a, target)
            }
            is ComfortCommand.InteriorLight -> one(areas.firstOrNull() ?: 0, if (cmd.on) VhalComfortIds.LIGHT_ON else VhalComfortIds.LIGHT_OFF)
            is ComfortCommand.DoorLock -> {
                // Bagaj/kaput alanları kilit listesine girmez; yalnız yolcu kapıları.
                val doors = areas.filter { it and (VhalComfortIds.DOOR_REAR or 0x10000000) == 0 }
                if (doors.isEmpty()) VhalPlan.Unsupported("Araç kapı kilidi alanı bildirmiyor")
                else VhalPlan.Writes(doors.map { VhalWrite(prop, it, cmd.lock) })
            }
            is ComfortCommand.Sunshade, is ComfortCommand.AmbientLight ->
                VhalPlan.Unsupported("Android 12 standart VHAL'de ${cmd.feature.label} kimliği yok")
        }
    }

    /** Konum (POS) özellikleri hareket ettiği için geri okuma hemen hedefi göstermeyebilir. */
    fun isMotion(propId: Int): Boolean = propId == VhalComfortIds.WINDOW_POS || propId == VhalComfortIds.DOOR_POS

    /** Geri okuma hedefle eşleşiyor mu. */
    fun matches(target: Any, actual: Any?): Boolean = when (target) {
        is Boolean -> actual == target
        is Int -> when (actual) {
            is Int -> actual == target
            is Number -> actual.toDouble() == target.toDouble()
            else -> false
        }
        is Float -> (actual as? Number)?.toFloat()?.let { kotlin.math.abs(it - target) <= 0.26f } ?: false
        else -> false
    }
}
