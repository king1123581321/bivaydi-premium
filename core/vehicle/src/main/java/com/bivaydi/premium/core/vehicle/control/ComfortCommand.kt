package com.bivaydi.premium.core.vehicle.control

/**
 * Araç KONFOR komutları (CLAUDE.md, sahibin kararı 2026-12-14). YALNIZ konfor öğeleri modellenir:
 * klima/fan/sıcaklık/buz çözme, koltuk ısıtma-havalandırma, camlar, sunroof/perde, bagaj, iç aydınlatma,
 * ortam ışığı, kapı kilidi. Sürüş dinamiği (direksiyon, fren, gaz, vites, sürüş modu, rejenerasyon, ADAS, ham CAN)
 * burada HİÇ yoktur ve eklenmez.
 */
enum class ComfortFeature(val label: String) {
    CLIMATE_POWER("Klima aç/kapat"),
    CLIMATE_TEMP("Sıcaklık"),
    AC("A/C (soğutma)"),
    FAN("Fan"),
    DEFROST_FRONT("Ön cam buz çözme"),
    DEFROST_REAR("Arka cam ısıtma"),
    SEAT_HEAT("Koltuk ısıtma"),
    SEAT_VENT("Koltuk havalandırma"),
    WINDOWS("Camlar"),
    SUNROOF("Sunroof"),
    SUNSHADE("Güneş perdesi"),
    TRUNK("Bagaj"),
    INTERIOR_LIGHT("İç aydınlatma"),
    AMBIENT_LIGHT("Ortam ışığı"),
    DOOR_LOCK("Kapı kilidi"),
}

enum class SeatPos(val id: String, val label: String) {
    DRIVER("driver", "Sürücü"), PASSENGER("passenger", "Yolcu");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class WindowPos(val id: String, val label: String) {
    DRIVER("driver", "Sürücü camı"), PASSENGER("passenger", "Yolcu camı"),
    REAR_LEFT("rear_left", "Arka sol cam"), REAR_RIGHT("rear_right", "Arka sağ cam"), ALL("all", "Tüm camlar");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class DefrostTarget(val id: String, val label: String) {
    FRONT("front", "Ön cam"), REAR("rear", "Arka cam");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

sealed interface ComfortCommand {
    val feature: ComfortFeature

    data class ClimatePower(val on: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.CLIMATE_POWER
    }
    /** Sürücü bölgesinin hedef sıcaklığı (°C). */
    data class SetTemperature(val celsius: Float) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.CLIMATE_TEMP
    }
    /** Mevcut hedef sıcaklığı 0,5 °C artır/azalt (mevcut değer okunamazsa komut gönderilmez). */
    data class StepTemperature(val up: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.CLIMATE_TEMP
    }
    data class AirConditioning(val on: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.AC
    }
    data class SetFan(val level: Int) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.FAN
    }
    /** Fan kademesi ±1; [wrap] → en üstte en alta döner (alt çubuktaki tek düğme). */
    data class StepFan(val up: Boolean, val wrap: Boolean = false) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.FAN
    }
    data class Defrost(val target: DefrostTarget, val on: Boolean) : ComfortCommand {
        override val feature: ComfortFeature
            get() = if (target == DefrostTarget.FRONT) ComfortFeature.DEFROST_FRONT else ComfortFeature.DEFROST_REAR
    }
    /** 0 = kapalı; üst sınır aracın bildirdiği aralıktır (çoğunlukla 3). */
    data class SeatHeat(val seat: SeatPos, val level: Int) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.SEAT_HEAT
    }
    data class SeatVent(val seat: SeatPos, val level: Int) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.SEAT_VENT
    }
    /** Yalnız P'de ve araç dururken ([ComfortControlPolicy]). */
    data class Window(val which: WindowPos, val open: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.WINDOWS
    }
    data class Sunroof(val open: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.SUNROOF
    }
    data class Sunshade(val open: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.SUNSHADE
    }
    data class Trunk(val open: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.TRUNK
    }
    data class InteriorLight(val on: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.INTERIOR_LIGHT
    }
    /** [rgb] 0xRRGGBB; [brightnessPct] 0–100. İkisi de null olamaz. */
    data class AmbientLight(val rgb: Int?, val brightnessPct: Int?) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.AMBIENT_LIGHT
    }
    /** [lock] false = kilit AÇ: ikinci onay + P + duruş (ve otomasyonda ayrıca ek onay) ister. */
    data class DoorLock(val lock: Boolean) : ComfortCommand {
        override val feature: ComfortFeature get() = ComfortFeature.DOOR_LOCK
    }

    companion object {
        const val TEMP_MIN_C = 15f
        const val TEMP_MAX_C = 33f
        const val TEMP_STEP_C = 0.5f
        const val SEAT_LEVEL_MAX = 3
        const val FAN_LEVEL_MAX = 10
    }
}

/** Kullanıcıya gösterilen kısa metinler (günlük, otomasyon özeti). */
object ComfortText {
    private fun onOff(b: Boolean) = if (b) "aç" else "kapat"
    private fun num(f: Float) = if (f == Math.round(f).toFloat()) Math.round(f).toString() else "%.1f".format(f)

    fun label(c: ComfortCommand): String = when (c) {
        is ComfortCommand.ClimatePower -> "Klima ${onOff(c.on)}"
        is ComfortCommand.SetTemperature -> "Sıcaklık ${num(c.celsius)} °C"
        is ComfortCommand.StepTemperature -> if (c.up) "Sıcaklık +" else "Sıcaklık −"
        is ComfortCommand.AirConditioning -> "A/C ${onOff(c.on)}"
        is ComfortCommand.SetFan -> "Fan kademe ${c.level}"
        is ComfortCommand.StepFan -> if (c.up) "Fan +" else "Fan −"
        is ComfortCommand.Defrost -> "${c.target.label} buz çözme ${onOff(c.on)}"
        is ComfortCommand.SeatHeat -> "${c.seat.label} koltuk ısıtma ${if (c.level == 0) "kapalı" else "kademe ${c.level}"}"
        is ComfortCommand.SeatVent -> "${c.seat.label} koltuk havalandırma ${if (c.level == 0) "kapalı" else "kademe ${c.level}"}"
        is ComfortCommand.Window -> "${c.which.label} ${if (c.open) "aç" else "kapat"}"
        is ComfortCommand.Sunroof -> "Sunroof ${onOff(c.open)}"
        is ComfortCommand.Sunshade -> "Güneş perdesi ${onOff(c.open)}"
        is ComfortCommand.Trunk -> "Bagaj ${onOff(c.open)}"
        is ComfortCommand.InteriorLight -> "İç ışık ${onOff(c.on)}"
        is ComfortCommand.AmbientLight -> "Ortam ışığı" +
            (c.rgb?.let { " #%06X".format(it and 0xFFFFFF) } ?: "") + (c.brightnessPct?.let { " %$it" } ?: "")
        is ComfortCommand.DoorLock -> if (c.lock) "Kilitle" else "Kilidi aç"
    }
}

/**
 * Sürüş dinamiği sözcükleri: otomasyon JSON'unda konfor komutu adı bunlardan birini içerirse "yasak" işaretlenir.
 * (Konfor komut listesi kapalıdır; bu süzgeç yalnız açıklayıcı ret mesajı ve yapay zekâ düzeltme metni içindir.)
 */
object DrivingDynamicsFilter {
    private val TOKENS = setOf(
        "steer", "steering", "direksiyon", "brake", "fren", "throttle", "gaz", "accel", "gear", "vites", "regen", "rejen",
        "adas", "cruise", "lane", "serit", "autopilot", "otonom", "autonomous", "torque", "tork", "motor", "can", "canbus",
        "vhal", "suspension", "suspansiyon", "abs", "esp", "esc", "traction",
    )
    private val SUBSTRINGS = listOf(
        "direksiyon", "steer", "brake", "throttle", "accelerat", "drive_mode", "driving_mode", "surus_modu", "regen", "rejen",
        "cruise", "autopilot", "otonom", "autonom", "canbus", "can_bus", "can_write", "set_property", "power_mode", "brake_feel",
        "park_assist", "lane_keep", "speed_limit",
    )

    fun normalize(s: String): String = s.trim().lowercase()
        .replace('ı', 'i').replace('ş', 's').replace('ğ', 'g').replace('ü', 'u').replace('ö', 'o').replace('ç', 'c')
        .replace(Regex("[\\s\\-.]+"), "_")

    fun isDrivingDynamics(name: String): Boolean {
        val n = normalize(name)
        if (n.split('_').any { it in TOKENS }) return true
        return SUBSTRINGS.any { n.contains(it) }
    }
}

/**
 * Otomasyon JSON'u ↔ [ComfortCommand]. Biçim düz: `{"type":"comfort","command":"climate_temp","celsius":22}`.
 * Bilinmeyen komut adı reddedilir; sürüş dinamiği çağrıştıran ad "yasak" olarak reddedilir.
 */
object ComfortCommandCodec {
    val COMMANDS: List<String> = listOf(
        "climate_power", "climate_temp", "climate_temp_step", "ac", "fan", "fan_step", "defrost", "seat_heat", "seat_vent",
        "window", "sunroof", "sunshade", "trunk", "interior_light", "ambient_light", "door_lock",
    )

    sealed interface Decoded {
        data class Ok(val command: ComfortCommand) : Decoded
        data class Error(val field: String, val message: String, val drivingDynamics: Boolean = false) : Decoded
    }

    private fun bool(m: Map<*, *>, k: String): Boolean? = when (val v = m[k]) {
        is Boolean -> v
        is String -> when (v.trim().lowercase()) { "true", "1", "evet", "on", "open", "acik" -> true; "false", "0", "hayir", "off", "close", "kapali" -> false; else -> null }
        is Number -> v.toInt() != 0
        else -> null
    }
    private fun dbl(m: Map<*, *>, k: String): Double? = when (val v = m[k]) {
        is Number -> v.toDouble().takeIf { it.isFinite() }
        is String -> v.trim().replace(',', '.').toDoubleOrNull()
        else -> null
    }
    private fun int(m: Map<*, *>, k: String): Int? = dbl(m, k)?.let { Math.round(it).toInt() }
    private fun str(m: Map<*, *>, k: String): String? = (m[k] as? String)?.trim()

    private fun need(field: String, what: String): Decoded = Decoded.Error(field, what)

    fun decode(m: Map<*, *>): Decoded {
        val raw = str(m, "command") ?: return need("command", "Konfor komutu gerekli (${COMMANDS.joinToString()})")
        val cmd = DrivingDynamicsFilter.normalize(raw)
        if (cmd !in COMMANDS) {
            return if (DrivingDynamicsFilter.isDrivingDynamics(cmd)) {
                Decoded.Error("command", "\"$raw\" sürüş dinamiği komutudur; hiçbir koşulda gönderilmez. Reddedildi.", drivingDynamics = true)
            } else Decoded.Error("command", "Bilinmeyen konfor komutu \"$raw\" (izinli: ${COMMANDS.joinToString()})")
        }
        fun onOf(key: String = "on"): Boolean? = bool(m, key)
        val c: ComfortCommand = when (cmd) {
            "climate_power" -> ComfortCommand.ClimatePower(onOf() ?: return need("on", "on: true/false"))
            "climate_temp" -> {
                val t = dbl(m, "celsius") ?: return need("celsius", "Sıcaklık (°C) gerekli")
                if (t < ComfortCommand.TEMP_MIN_C || t > ComfortCommand.TEMP_MAX_C) return need("celsius", "Sıcaklık 15–33 °C")
                ComfortCommand.SetTemperature(t.toFloat())
            }
            "climate_temp_step" -> ComfortCommand.StepTemperature(bool(m, "up") ?: return need("up", "up: true/false"))
            "ac" -> ComfortCommand.AirConditioning(onOf() ?: return need("on", "on: true/false"))
            "fan" -> {
                val l = int(m, "level") ?: return need("level", "Fan kademesi gerekli")
                if (l !in 0..ComfortCommand.FAN_LEVEL_MAX) return need("level", "Fan kademesi 0–${ComfortCommand.FAN_LEVEL_MAX}")
                ComfortCommand.SetFan(l)
            }
            "fan_step" -> ComfortCommand.StepFan(bool(m, "up") ?: return need("up", "up: true/false"), bool(m, "wrap") ?: false)
            "defrost" -> {
                val t = DefrostTarget.of(str(m, "target")?.lowercase() ?: "front") ?: return need("target", "target: front ya da rear")
                ComfortCommand.Defrost(t, onOf() ?: return need("on", "on: true/false"))
            }
            "seat_heat", "seat_vent" -> {
                val s = SeatPos.of(str(m, "seat")?.lowercase() ?: "driver") ?: return need("seat", "seat: driver ya da passenger")
                val l = int(m, "level") ?: return need("level", "Kademe gerekli (0 = kapalı)")
                if (l !in 0..ComfortCommand.SEAT_LEVEL_MAX) return need("level", "Kademe 0–${ComfortCommand.SEAT_LEVEL_MAX}")
                if (cmd == "seat_heat") ComfortCommand.SeatHeat(s, l) else ComfortCommand.SeatVent(s, l)
            }
            "window" -> {
                val w = WindowPos.of(str(m, "which")?.lowercase() ?: "all") ?: return need("which", "which: ${WindowPos.entries.joinToString { it.id }}")
                ComfortCommand.Window(w, bool(m, "open") ?: return need("open", "open: true/false"))
            }
            "sunroof" -> ComfortCommand.Sunroof(bool(m, "open") ?: return need("open", "open: true/false"))
            "sunshade" -> ComfortCommand.Sunshade(bool(m, "open") ?: return need("open", "open: true/false"))
            "trunk" -> ComfortCommand.Trunk(bool(m, "open") ?: return need("open", "open: true/false"))
            "interior_light" -> ComfortCommand.InteriorLight(onOf() ?: return need("on", "on: true/false"))
            "ambient_light" -> {
                val colorText = str(m, "color")
                val rgb: Int? = colorText?.let { parseColor(it) ?: return need("color", "Renk \"#RRGGBB\" biçiminde olmalı") }
                val b = int(m, "brightness")
                if (b != null && b !in 0..100) return need("brightness", "Parlaklık 0–100")
                if (rgb == null && b == null) return need("color", "color ya da brightness gerekli")
                ComfortCommand.AmbientLight(rgb, b)
            }
            "door_lock" -> ComfortCommand.DoorLock(bool(m, "lock") ?: return need("lock", "lock: true (kilitle) / false (kilidi aç)"))
            else -> return Decoded.Error("command", "Bilinmeyen konfor komutu \"$raw\"")
        }
        return Decoded.Ok(c)
    }

    fun parseColor(s: String): Int? {
        val h = s.trim().removePrefix("#")
        if (h.length != 6 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return h.toInt(16)
    }

    /** "type" anahtarı OLMADAN alanlar; çağıran `"type":"comfort"` ekler. */
    fun encode(c: ComfortCommand): LinkedHashMap<String, Any?> = when (c) {
        is ComfortCommand.ClimatePower -> linkedMapOf("command" to "climate_power", "on" to c.on)
        is ComfortCommand.SetTemperature -> linkedMapOf("command" to "climate_temp", "celsius" to c.celsius.toDouble())
        is ComfortCommand.StepTemperature -> linkedMapOf("command" to "climate_temp_step", "up" to c.up)
        is ComfortCommand.AirConditioning -> linkedMapOf("command" to "ac", "on" to c.on)
        is ComfortCommand.SetFan -> linkedMapOf("command" to "fan", "level" to c.level)
        is ComfortCommand.StepFan -> linkedMapOf("command" to "fan_step", "up" to c.up, "wrap" to c.wrap)
        is ComfortCommand.Defrost -> linkedMapOf("command" to "defrost", "target" to c.target.id, "on" to c.on)
        is ComfortCommand.SeatHeat -> linkedMapOf("command" to "seat_heat", "seat" to c.seat.id, "level" to c.level)
        is ComfortCommand.SeatVent -> linkedMapOf("command" to "seat_vent", "seat" to c.seat.id, "level" to c.level)
        is ComfortCommand.Window -> linkedMapOf("command" to "window", "which" to c.which.id, "open" to c.open)
        is ComfortCommand.Sunroof -> linkedMapOf("command" to "sunroof", "open" to c.open)
        is ComfortCommand.Sunshade -> linkedMapOf("command" to "sunshade", "open" to c.open)
        is ComfortCommand.Trunk -> linkedMapOf("command" to "trunk", "open" to c.open)
        is ComfortCommand.InteriorLight -> linkedMapOf("command" to "interior_light", "on" to c.on)
        is ComfortCommand.AmbientLight -> linkedMapOf<String, Any?>("command" to "ambient_light").apply {
            c.rgb?.let { put("color", "#%06X".format(it and 0xFFFFFF)) }
            c.brightnessPct?.let { put("brightness", it) }
        }
        is ComfortCommand.DoorLock -> linkedMapOf("command" to "door_lock", "lock" to c.lock)
    }
}
