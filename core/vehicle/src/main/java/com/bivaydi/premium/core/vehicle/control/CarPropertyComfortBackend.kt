package com.bivaydi.premium.core.vehicle.control

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.lang.reflect.InvocationTargetException

/**
 * Konfor komutları için Android Automotive `CarPropertyManager` arka ucu (CLAUDE.md 2026-12-14: aracın kendi OEM arayüzü).
 *
 * - `android.car` derleme bağımlılığı yok: yansıma. Kütüphane / araç servisi yoksa her şey "desteklenmiyor".
 * - Yalnız [VhalComfortMapping]'in ürettiği konfor kimlikleri yazılır; sürüş dinamiği kimliği bu sınıfa ULAŞAMAZ
 *   (komut modeli onları içermez). Ham CAN yok.
 * - `CONTROL_CAR_*` izinleri büyük olasılıkla signature|privileged'dir (doğrulanmadı; docs/vehicle-controls-research.md):
 *   izin yoksa tanılamada "İzin yok" görünür ve komut `SecurityException` ile reddedilir; uygulama çalışmaya devam eder.
 * - Her yazmadan sonra [verifyDelayMs] beklenip değer geri okunur (doğrulama).
 */
class CarPropertyComfortBackend(
    context: Context,
    private val verifyDelayMs: Long = 800L,
) : ComfortBackend {
    private val app = context.applicationContext
    override val name: String = "CarPropertyManager"

    @Volatile private var car: Any? = null
    @Volatile private var manager: Any? = null
    private val lock = Any()

    private sealed interface Read {
        data class Ok(val value: Any?) : Read
        data class Fail(val security: Boolean, val detail: String) : Read
    }

    private fun unwrap(t: Throwable): Throwable {
        var c: Throwable = t
        while (c is InvocationTargetException && c.targetException != null) c = c.targetException
        return c
    }

    private fun msg(t: Throwable) = "${t.javaClass.simpleName}: ${t.message ?: ""}".trim()

    private fun isConnected(): Boolean {
        val c = car ?: return false
        return try { c.javaClass.getMethod("isConnected").invoke(c) as? Boolean ?: false } catch (_: Throwable) { false }
    }

    /** Bağlanır; sorun varsa açıklama döner. */
    private fun connect(): String? {
        synchronized(lock) { return connectLocked() }
    }

    private fun connectLocked(): String? {
        if (manager != null && isConnected()) return null
        val carClass: Class<*> = try {
            Class.forName("android.car.Car")
        } catch (t: Throwable) {
            return "android.car kütüphanesi yok (${t.javaClass.simpleName})"
        }
        return try {
            val c = carClass.getMethod("createCar", Context::class.java).invoke(null, app)
                ?: return "Car.createCar null döndü (araç servisi yok)"
            val svc = try { carClass.getField("PROPERTY_SERVICE").get(null) as? String } catch (_: Throwable) { null } ?: "property"
            val m = carClass.getMethod("getCarManager", String::class.java).invoke(c, svc) ?: return "PROPERTY_SERVICE yöneticisi yok"
            car = c
            manager = m
            null
        } catch (t: Throwable) {
            car = null
            manager = null
            msg(unwrap(t))
        }
    }

    private fun config(id: Int): Any? {
        val m = manager ?: return null
        return try { m.javaClass.getMethod("getCarPropertyConfig", Int::class.javaPrimitiveType).invoke(m, id) } catch (_: Throwable) { null }
    }

    private fun access(cfg: Any): Int? = try { (cfg.javaClass.getMethod("getAccess").invoke(cfg) as? Number)?.toInt() } catch (_: Throwable) { null }

    private inner class ReflectConfig : VhalConfigView {
        private val cache = HashMap<Int, Any?>()
        fun cfg(id: Int): Any? = if (cache.containsKey(id)) cache[id] else config(id).also { cache[id] = it }

        override fun areaIds(propId: Int): List<Int>? {
            val c = cfg(propId) ?: return null
            val ids = try { c.javaClass.getMethod("getAreaIds").invoke(c) as? IntArray } catch (_: Throwable) { null }
            // Genel (GLOBAL) özelliklerde alan listesi boş/0 olabilir.
            return ids?.toList()?.ifEmpty { listOf(0) } ?: listOf(0)
        }

        private fun bound(propId: Int, areaId: Int, method: String): Number? {
            val c = cfg(propId) ?: return null
            return try { c.javaClass.getMethod(method, Int::class.javaPrimitiveType).invoke(c, areaId) as? Number } catch (_: Throwable) { null }
        }

        override fun intRange(propId: Int, areaId: Int): IntRange? {
            val lo = bound(propId, areaId, "getMinValue")?.toInt()
            val hi = bound(propId, areaId, "getMaxValue")?.toInt()
            return if (lo == null || hi == null || hi <= lo) null else lo..hi
        }

        override fun floatRange(propId: Int, areaId: Int): ClosedFloatingPointRange<Float>? {
            val lo = bound(propId, areaId, "getMinValue")?.toFloat()
            val hi = bound(propId, areaId, "getMaxValue")?.toFloat()
            return if (lo == null || hi == null || !(hi > lo)) null else lo..hi
        }
    }

    private fun read(id: Int, area: Int): Read {
        val m = manager ?: return Read.Fail(false, "bağlı değil")
        return try {
            val v = m.javaClass.getMethod("getProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).invoke(m, id, area)
                ?: return Read.Fail(false, "değer yok")
            val status = try { (v.javaClass.getMethod("getStatus").invoke(v) as? Number)?.toInt() } catch (_: Throwable) { null } ?: 0
            if (status != 0) return Read.Fail(false, "status=$status")
            Read.Ok(v.javaClass.getMethod("getValue").invoke(v))
        } catch (t: Throwable) {
            val c = unwrap(t)
            Read.Fail(c is SecurityException, msg(c))
        }
    }

    private fun value(id: Int, area: Int): Any? = (read(id, area) as? Read.Ok)?.value

    /** Tek yazma; hata yoksa null, varsa sonuç. */
    private fun write(w: VhalWrite): ComfortResult? {
        val m = manager ?: return ComfortResult.Unsupported("CarPropertyManager bağlı değil")
        val i = Int::class.javaPrimitiveType
        return try {
            when (val v = w.value) {
                is Boolean -> m.javaClass.getMethod("setBooleanProperty", i, i, Boolean::class.javaPrimitiveType).invoke(m, w.propId, w.areaId, v)
                is Int -> m.javaClass.getMethod("setIntProperty", i, i, i).invoke(m, w.propId, w.areaId, v)
                is Float -> m.javaClass.getMethod("setFloatProperty", i, i, Float::class.javaPrimitiveType).invoke(m, w.propId, w.areaId, v)
                else -> return ComfortResult.Failed("Desteklenmeyen değer türü")
            }
            null
        } catch (t: Throwable) {
            val c = unwrap(t)
            when (c) {
                is SecurityException -> ComfortResult.NoPermission("${VhalComfortIds.name(w.propId)}: ${msg(c)}")
                is IllegalArgumentException -> ComfortResult.Unsupported("${VhalComfortIds.name(w.propId)}: ${msg(c)}")
                is NoSuchMethodException -> ComfortResult.Unsupported("Bu Android'de set yöntemi yok: ${c.message}")
                else -> ComfortResult.Failed("${VhalComfortIds.name(w.propId)}: ${msg(c)}")
            }
        }
    }

    private fun permissionGranted(perm: String): Boolean? = try {
        app.packageManager.getPermissionInfo(perm, 0)
        app.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        null // izin bu cihazda tanımlı değil
    }

    override suspend fun probe(): ComfortDiagnostics = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val err = connect()
        if (err != null || manager == null) {
            val why = err ?: "CarPropertyManager alınamadı"
            return@withContext ComfortDiagnostics(name, why, ComfortFeature.entries.map { FeatureSupport(it, SupportLevel.UNSUPPORTED, false, why) }, now)
        }
        val cfgView = ReflectConfig()
        val list = ComfortFeature.entries.map { f -> probeFeature(f, cfgView) }
        val w = list.count { it.level == SupportLevel.WRITABLE }
        val np = list.count { it.level == SupportLevel.NO_PERMISSION }
        val summary = when {
            w > 0 -> "$w özellik yazılabilir"
            np > 0 -> "Araç özellikleri bildiriyor ama yazma izni yok ($np özellik)"
            else -> "Hiçbir konfor özelliği yazılabilir değil"
        }
        ComfortDiagnostics(name, summary, list, now)
    }

    private fun probeFeature(f: ComfortFeature, cfgView: ReflectConfig): FeatureSupport {
        val prop = VhalComfortMapping.primaryProp(f)
            ?: return FeatureSupport(f, SupportLevel.UNSUPPORTED, false, "Android 12 standart VHAL'de kimlik yok")
        val cfg = cfgView.cfg(prop)
            ?: return FeatureSupport(f, SupportLevel.UNSUPPORTED, false, "Araç ${VhalComfortIds.name(prop)} bildirmiyor")
        val areas = cfgView.areaIds(prop) ?: listOf(0)
        val req = VhalComfortMapping.requiredArea(f)
        val area = if (req != null) VhalComfortMapping.areaContaining(areas, req) else (VhalComfortMapping.driverZone(areas) ?: 0)
        if (area == null) return FeatureSupport(f, SupportLevel.UNSUPPORTED, false, "${VhalComfortIds.name(prop)}: uygun alan yok")
        val perm = VhalComfortMapping.permission(f)
        val granted = perm?.let { permissionGranted(it) }
        val r = read(prop, area)
        val readable = r is Read.Ok
        val writableAccess = access(cfg)?.let { it and VhalComfortIds.ACCESS_WRITE != 0 } ?: false
        val pname = VhalComfortIds.name(prop)
        val permText = when (granted) { true -> "izin var"; false -> "izin yok ($perm)"; null -> "izin tanımsız ($perm)" }
        val readText = when (r) { is Read.Ok -> "okunan: ${r.value}"; is Read.Fail -> "okunamadı: ${r.detail}" }
        val level = when {
            !writableAccess -> if (readable) SupportLevel.READ_ONLY else SupportLevel.UNSUPPORTED
            granted != true -> SupportLevel.NO_PERMISSION
            else -> SupportLevel.WRITABLE
        }
        return FeatureSupport(f, level, readable, "$pname · $permText · $readText")
    }

    override suspend fun readState(): ComfortReadState = withContext(Dispatchers.IO) {
        if (connect() != null) return@withContext ComfortReadState()
        val cv = ReflectConfig()
        fun zone(id: Int): Int? = cv.areaIds(id)?.let { VhalComfortMapping.driverZone(it) }
        fun bool(id: Int, area: Int?): Boolean? = area?.let { value(id, it) as? Boolean }
        fun seats(id: Int): Map<SeatPos, Int> {
            val areas = cv.areaIds(id) ?: return emptyMap()
            val out = LinkedHashMap<SeatPos, Int>()
            for (s in SeatPos.entries) {
                val a = VhalComfortMapping.areaContaining(areas, VhalComfortMapping.seatBit(s)) ?: continue
                (value(id, a) as? Number)?.toInt()?.let { out[s] = it }
            }
            return out
        }
        val tz = zone(VhalComfortIds.HVAC_TEMPERATURE_SET)
        val fz = zone(VhalComfortIds.HVAC_FAN_SPEED)
        val defAreas = cv.areaIds(VhalComfortIds.HVAC_DEFROSTER)
        val seatArea = cv.areaIds(VhalComfortIds.HVAC_SEAT_TEMPERATURE)?.let { VhalComfortMapping.areaContaining(it, VhalComfortIds.SEAT_ROW_1_LEFT) }
        val ventArea = cv.areaIds(VhalComfortIds.HVAC_SEAT_VENTILATION)?.let { VhalComfortMapping.areaContaining(it, VhalComfortIds.SEAT_ROW_1_LEFT) }
        val doorAreas: List<Int> = cv.areaIds(VhalComfortIds.DOOR_LOCK)?.filter { it and (VhalComfortIds.DOOR_REAR or 0x10000000) == 0 } ?: emptyList()
        val locks: List<Boolean> = doorAreas.mapNotNull { value(VhalComfortIds.DOOR_LOCK, it) as? Boolean }
        ComfortReadState(
            power = bool(VhalComfortIds.HVAC_POWER_ON, zone(VhalComfortIds.HVAC_POWER_ON)),
            setTempC = tz?.let { (value(VhalComfortIds.HVAC_TEMPERATURE_SET, it) as? Number)?.toFloat() },
            tempRange = tz?.let { cv.floatRange(VhalComfortIds.HVAC_TEMPERATURE_SET, it) },
            cabinTempC = zone(VhalComfortIds.HVAC_TEMPERATURE_CURRENT)?.let { (value(VhalComfortIds.HVAC_TEMPERATURE_CURRENT, it) as? Number)?.toFloat() },
            ac = bool(VhalComfortIds.HVAC_AC_ON, zone(VhalComfortIds.HVAC_AC_ON)),
            fan = fz?.let { (value(VhalComfortIds.HVAC_FAN_SPEED, it) as? Number)?.toInt() },
            fanRange = fz?.let { cv.intRange(VhalComfortIds.HVAC_FAN_SPEED, it) },
            defrostFront = defAreas?.let { VhalComfortMapping.areaContaining(it, VhalComfortIds.WIN_FRONT_WINDSHIELD) }?.let { value(VhalComfortIds.HVAC_DEFROSTER, it) as? Boolean },
            defrostRear = defAreas?.let { VhalComfortMapping.areaContaining(it, VhalComfortIds.WIN_REAR_WINDSHIELD) }?.let { value(VhalComfortIds.HVAC_DEFROSTER, it) as? Boolean },
            seatHeat = seats(VhalComfortIds.HVAC_SEAT_TEMPERATURE),
            seatHeatRange = seatArea?.let { cv.intRange(VhalComfortIds.HVAC_SEAT_TEMPERATURE, it) },
            seatVent = seats(VhalComfortIds.HVAC_SEAT_VENTILATION),
            seatVentRange = ventArea?.let { cv.intRange(VhalComfortIds.HVAC_SEAT_VENTILATION, it) },
            // Tüm kapılar okunup hepsi aynıysa; karışık ya da okunamıyorsa null.
            locked = locks.takeIf { it.isNotEmpty() && it.size == doorAreas.size && it.distinct().size == 1 }?.first(),
            interiorLight = (value(VhalComfortIds.CABIN_LIGHTS_SWITCH, 0) as? Number)?.toInt()?.let { it == VhalComfortIds.LIGHT_ON },
            readAtMs = System.currentTimeMillis(),
        )
    }

    override suspend fun execute(cmd: ComfortCommand): ComfortResult = withContext(Dispatchers.IO) {
        connect()?.let { return@withContext ComfortResult.Unsupported(it) }
        val cv = ReflectConfig()
        val plan = VhalComfortMapping.plan(cmd, cv) { id, area -> value(id, area) }
        val writes = when (plan) {
            is VhalPlan.Unsupported -> return@withContext ComfortResult.Unsupported(plan.reason)
            is VhalPlan.Invalid -> return@withContext ComfortResult.Failed(plan.reason)
            is VhalPlan.Writes -> plan.writes
        }
        for (w in writes) write(w)?.let { return@withContext it }
        delay(verifyDelayMs)
        // Geri okuma: her yazma hedefini gösteriyor mu.
        val notes = ArrayList<String>()
        var verified: Boolean? = true
        for (w in writes) {
            val r = read(w.propId, w.areaId)
            val actual = (r as? Read.Ok)?.value
            when {
                r !is Read.Ok -> { if (verified == true) verified = null; notes += "${VhalComfortIds.name(w.propId)} geri okunamadı" }
                VhalComfortMapping.matches(w.value, actual) -> Unit
                VhalComfortMapping.isMotion(w.propId) -> { if (verified == true) verified = null; notes += "hedef ${w.value}, okunan $actual (hareket sürüyor olabilir)" }
                else -> { verified = false; notes += "hedef ${w.value}, okunan $actual" }
            }
        }
        val target = writes.joinToString { "${VhalComfortIds.name(it.propId)}[0x${Integer.toHexString(it.areaId)}]=${it.value}" }
        ComfortResult.Done(verified, if (notes.isEmpty()) "$target · geri okuma eşleşti" else "$target · ${notes.joinToString("; ")}")
    }
}
