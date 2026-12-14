package com.bivaydi.premium.core.vehicle.data

import android.content.Context
import android.content.pm.PackageManager
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/** CarPropertyManager'ın tek okuması. Okunamayan her alan null'dır (tahmin yok). */
data class CarPropertyReading(
    val speedKmh: Float?,
    val gear: Gear?,
    val turnSignal: TurnSignalState?,
    val steeringAngleDeg: Float?,
    /** Duvar saati (ms). */
    val timestampMs: Long,
) {
    val hasAny: Boolean get() = speedKmh != null || gear != null || turnSignal != null || steeringAngleDeg != null
}

enum class CarPropStatus(val label: String) {
    READABLE("Okunuyor"),
    UNAVAILABLE("Şu an değer yok"),
    NOT_SUPPORTED("Desteklenmiyor / izin yok"),
    SECURITY_EXCEPTION("SecurityException"),
    ERROR("Hata"),
}

/** Tek bir özelliğin tanılama sonucu. */
data class CarPropResult(
    val name: String,
    val propertyId: Int,
    val permission: String,
    /** İzin bu cihazda tanımlı ve verilmiş mi; izin tanımsızsa (AAOS değil) null. */
    val permissionGranted: Boolean?,
    val status: CarPropStatus,
    val detail: String? = null,
)

/**
 * CarPropertyManager tanılaması (Bağlantı & Tanılama ekranında; sahibi fotoğrafını çekip paylaşabilsin).
 * DiLink 5'in AAOS olduğu garanti değildir: kütüphane yoksa [libraryPresent] false olur, uygulama çalışmaya devam eder.
 */
data class CarPropertyProbe(
    val tried: Boolean,
    val libraryPresent: Boolean,
    val automotiveFeature: Boolean,
    val connected: Boolean,
    val error: String?,
    val props: List<CarPropResult>,
    val probedAtMs: Long,
) {
    val anyReadable: Boolean get() = props.any { it.status == CarPropStatus.READABLE }

    companion object {
        val NotTried = CarPropertyProbe(false, false, false, false, null, emptyList(), 0L)
    }
}

/**
 * VHAL değerlerinin bizim modele eşlenmesi (saf; birim testli).
 * Değerler AOSP `VehicleGear` / `VehicleTurnSignal` sabitleridir. Bilinmeyen değer → null (asla "D" ya da "yok" varsayılmaz).
 */
object CarPropertyMapping {
    // android.car.VehiclePropertyIds (AOSP, herkese açık sabitler)
    const val PERF_VEHICLE_SPEED = 291504647 // 0x11600207, float m/s
    const val CURRENT_GEAR = 289408001 // 0x11400401, int VehicleGear
    const val TURN_SIGNAL_STATE = 289408008 // 0x11400408, int VehicleTurnSignal
    const val PERF_STEERING_ANGLE = 291504649 // 0x11600209, float derece

    const val PERM_SPEED = "android.car.permission.CAR_SPEED"
    const val PERM_POWERTRAIN = "android.car.permission.CAR_POWERTRAIN"
    const val PERM_EXTERIOR_LIGHTS = "android.car.permission.CAR_EXTERIOR_LIGHTS"
    const val PERM_STEERING = "android.car.permission.READ_CAR_STEERING"

    /** VehicleGear: 0 bilinmiyor, 1 N, 2 R, 4 P, 8 D, 0x10…0x1000 = 1.–9. vites (ileri). */
    fun gearOf(raw: Int?): Gear? = when (raw) {
        null, 0 -> null
        1 -> Gear.N
        2 -> Gear.R
        4 -> Gear.P
        8 -> Gear.D
        else -> if (raw in 0x10..0x1000 && Integer.bitCount(raw) == 1) Gear.D else null
    }

    /** VehicleTurnSignal: 0 yok, 1 sağ, 2 sol; iki bit birden (3) = dörtlü. Diğerleri bilinmiyor. */
    fun turnSignalOf(raw: Int?): TurnSignalState? = when (raw) {
        0 -> TurnSignalState.NONE
        1 -> TurnSignalState.RIGHT
        2 -> TurnSignalState.LEFT
        3 -> TurnSignalState.HAZARD
        else -> null
    }

    /** m/s → km/s; geri viteste negatif gelebilir (mutlak değer). Anlamsız değer → null. */
    fun speedKmhOf(mps: Float?): Float? {
        val v = mps?.takeIf { it.isFinite() } ?: return null
        val kmh = kotlin.math.abs(v) * 3.6f
        return kmh.takeIf { it <= 300f }
    }

    fun steeringOf(deg: Float?): Float? = deg?.takeIf { it.isFinite() && it in -1080f..1080f }
}

/**
 * Sinyal lambası yanıp söndüğü için VHAL bazı araçlarda yanma/sönme anlarını raporlar. Son yanık durum
 * [holdMs] boyunca korunur (yaklaşık bir yanıp sönme periyodu). Okuma başarısızsa (null) bilinmiyor döner.
 */
class TurnSignalLatch(private val holdMs: Long = HOLD_MS) {
    private var lastActive: TurnSignalState? = null
    private var lastActiveMs = 0L

    fun update(raw: TurnSignalState?, nowMs: Long): TurnSignalState? {
        if (raw == null) { lastActive = null; return null }
        if (raw != TurnSignalState.NONE) {
            lastActive = raw
            lastActiveMs = nowMs
            return raw
        }
        val held = lastActive
        if (held != null && nowMs - lastActiveMs < holdMs) return held
        lastActive = null
        return TurnSignalState.NONE
    }

    companion object { const val HOLD_MS = 1_200L }
}

/**
 * Android Automotive `CarPropertyManager` üzerinden SALT OKUNUR araç verisi (hız, vites, sinyal, direksiyon açısı).
 *
 * - Yalnız `getCarPropertyConfig` / `getProperty` çağrılır; bu sınıfta hiçbir `set*Property` YOKTUR. Konfor yazmaları
 *   (CLAUDE.md 2026-12-14) ayrı sınıftadır: `control/CarPropertyComfortBackend` (ana anahtar + ComfortControlPolicy).
 * - `android.car` derleme bağımlılığı yoktur: sınıflar yansıma ile aranır; manifestte
 *   `<uses-library android:name="android.car" android:required="false"/>` var. AAOS olmayan DiLink'te
 *   kütüphane yoksa (ClassNotFound / NoClassDefFound) ya da izin yoksa (SecurityException) yalnız tanılamada görünür.
 * - Bir değer ancak okuma GERÇEKTEN başarılıysa (status AVAILABLE) kullanılır; aksi hâlde null.
 */
class CarPropertySource(
    context: Context,
    private val periodMs: Long = 250L,
    private val maxFailures: Int = 20,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val app = context.applicationContext

    private val _probe = MutableStateFlow(CarPropertyProbe.NotTried)
    val probe: StateFlow<CarPropertyProbe> = _probe.asStateFlow()

    @Volatile private var car: Any? = null
    @Volatile private var manager: Any? = null
    private var mGetConfig: Method? = null
    private var mGetProperty: Method? = null

    private data class Spec(val name: String, val id: Int, val permission: String)

    private val specs = listOf(
        Spec("PERF_VEHICLE_SPEED", CarPropertyMapping.PERF_VEHICLE_SPEED, CarPropertyMapping.PERM_SPEED),
        Spec("CURRENT_GEAR", CarPropertyMapping.CURRENT_GEAR, CarPropertyMapping.PERM_POWERTRAIN),
        Spec("TURN_SIGNAL_STATE", CarPropertyMapping.TURN_SIGNAL_STATE, CarPropertyMapping.PERM_EXTERIOR_LIGHTS),
        Spec("PERF_STEERING_ANGLE", CarPropertyMapping.PERF_STEERING_ANGLE, CarPropertyMapping.PERM_STEERING),
    )

    private sealed interface Read {
        data class Ok(val value: Any?) : Read
        data class Fail(val status: CarPropStatus, val detail: String?) : Read
    }

    /** Bağlanır (gerekirse) ve dört özelliği bir kez dener. Sonucu [probe]'a yazar. */
    suspend fun probeNow(): CarPropertyProbe = withContext(Dispatchers.IO) { runProbe() }

    /**
     * Okunabilir özellik varsa ~[periodMs]'de bir okuma yayar. Hiçbiri okunamıyorsa ya da art arda
     * [maxFailures] tur hiçbir değer gelmezse akış biter (depo daha sonra yeniden dener).
     */
    fun readings(): Flow<CarPropertyReading> = flow {
        val p = runProbe()
        if (!p.anyReadable) return@flow
        val readable = p.props.filter { it.status == CarPropStatus.READABLE }.map { it.propertyId }.toSet()
        val latch = TurnSignalLatch()
        var failures = 0
        while (failures < maxFailures) {
            val now = clock()
            val r = CarPropertyReading(
                speedKmh = if (CarPropertyMapping.PERF_VEHICLE_SPEED in readable)
                    CarPropertyMapping.speedKmhOf(floatOf(read(CarPropertyMapping.PERF_VEHICLE_SPEED))) else null,
                gear = if (CarPropertyMapping.CURRENT_GEAR in readable)
                    CarPropertyMapping.gearOf(intOf(read(CarPropertyMapping.CURRENT_GEAR))) else null,
                turnSignal = if (CarPropertyMapping.TURN_SIGNAL_STATE in readable)
                    latch.update(CarPropertyMapping.turnSignalOf(intOf(read(CarPropertyMapping.TURN_SIGNAL_STATE))), now) else null,
                steeringAngleDeg = if (CarPropertyMapping.PERF_STEERING_ANGLE in readable)
                    CarPropertyMapping.steeringOf(floatOf(read(CarPropertyMapping.PERF_STEERING_ANGLE))) else null,
                timestampMs = now,
            )
            if (r.hasAny) { failures = 0; emit(r) } else failures++
            delay(periodMs)
        }
    }.flowOn(Dispatchers.IO)

    private fun permissionState(perm: String): Boolean? = try {
        app.packageManager.getPermissionInfo(perm, 0)
        app.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        null // izin bu cihazda tanımlı değil (AAOS değil)
    }

    private fun automotive(): Boolean = try {
        app.packageManager.hasSystemFeature("android.hardware.type.automotive")
    } catch (_: Throwable) { false }

    @Synchronized
    private fun runProbe(): CarPropertyProbe {
        val auto = automotive()
        val carClass: Class<*> = try {
            Class.forName("android.car.Car")
        } catch (t: Throwable) { // ClassNotFoundException / NoClassDefFoundError / LinkageError
            return publish(CarPropertyProbe(true, false, auto, false, "android.car kütüphanesi yok (${t.javaClass.simpleName})", emptyList(), clock()))
        }
        val err = connect(carClass)
        if (err != null || manager == null) {
            return publish(CarPropertyProbe(true, true, auto, false, err ?: "CarPropertyManager alınamadı", emptyList(), clock()))
        }
        val results = specs.map { s ->
            val granted = permissionState(s.permission)
            when (val r = read(s.id)) {
                is Read.Ok -> {
                    val ok = r.value is Number
                    CarPropResult(s.name, s.id, s.permission, granted,
                        if (ok) CarPropStatus.READABLE else CarPropStatus.ERROR,
                        if (ok) "değer: ${r.value}" else "beklenmeyen tür: ${r.value?.javaClass?.name}")
                }
                is Read.Fail -> CarPropResult(s.name, s.id, s.permission, granted, r.status, r.detail)
            }
        }
        return publish(CarPropertyProbe(true, true, auto, isConnected(), null, results, clock()))
    }

    private fun publish(p: CarPropertyProbe): CarPropertyProbe { _probe.value = p; return p }

    private fun connect(carClass: Class<*>): String? {
        if (manager != null && isConnected()) return null
        return try {
            // createCar(Context): Android 10+ eşzamanlı bağlanır; arka plan iş parçacığında çağrılır.
            val c = carClass.getMethod("createCar", Context::class.java).invoke(null, app)
                ?: return "Car.createCar null döndü (araç servisi yok)"
            val svc = try { carClass.getField("PROPERTY_SERVICE").get(null) as? String } catch (_: Throwable) { null } ?: "property"
            val m = carClass.getMethod("getCarManager", String::class.java).invoke(c, svc)
                ?: return "PROPERTY_SERVICE yöneticisi yok"
            mGetConfig = try { m.javaClass.getMethod("getCarPropertyConfig", Int::class.javaPrimitiveType) } catch (_: Throwable) { null }
            mGetProperty = m.javaClass.getMethod("getProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            car = c
            manager = m
            null
        } catch (t: Throwable) {
            val cause = unwrap(t)
            manager = null
            car = null
            "${cause.javaClass.simpleName}: ${cause.message ?: ""}".trim()
        }
    }

    private fun isConnected(): Boolean {
        val c = car ?: return false
        return try {
            c.javaClass.getMethod("isConnected").invoke(c) as? Boolean ?: false
        } catch (_: Throwable) { false }
    }

    /** Yalnız OKUMA: config sorgusu + `getProperty(id, area=0)` (genel alan). */
    private fun read(id: Int): Read {
        val m = manager ?: return Read.Fail(CarPropStatus.ERROR, "bağlı değil")
        val getProperty = mGetProperty ?: return Read.Fail(CarPropStatus.ERROR, "getProperty yok")
        val config = try { mGetConfig?.invoke(m, id) } catch (_: Throwable) { null }
        return try {
            val v = getProperty.invoke(m, id, 0)
                ?: return Read.Fail(if (config == null) CarPropStatus.NOT_SUPPORTED else CarPropStatus.UNAVAILABLE, "değer null")
            val status = try { v.javaClass.getMethod("getStatus").invoke(v) as? Int } catch (_: Throwable) { null } ?: 0
            if (status != 0) return Read.Fail(CarPropStatus.UNAVAILABLE, "status=$status")
            Read.Ok(v.javaClass.getMethod("getValue").invoke(v))
        } catch (t: Throwable) {
            val cause = unwrap(t)
            val msg = "${cause.javaClass.simpleName}: ${cause.message ?: ""}".trim()
            when {
                cause is SecurityException -> Read.Fail(CarPropStatus.SECURITY_EXCEPTION, cause.message)
                config == null -> Read.Fail(CarPropStatus.NOT_SUPPORTED, msg)
                else -> Read.Fail(CarPropStatus.ERROR, msg)
            }
        }
    }

    private fun floatOf(r: Read): Float? = ((r as? Read.Ok)?.value as? Number)?.toFloat()
    private fun intOf(r: Read): Int? = ((r as? Read.Ok)?.value as? Number)?.toInt()

    private fun unwrap(t: Throwable): Throwable {
        var c: Throwable = t
        while (c is InvocationTargetException && c.targetException != null) c = c.targetException
        return c
    }
}
