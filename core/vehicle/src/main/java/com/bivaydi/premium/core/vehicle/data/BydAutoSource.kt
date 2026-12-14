package com.bivaydi.premium.core.vehicle.data

import android.content.Context
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.DoorStates
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * BYD çerçeve API'si (`android.hardware.bydauto.*`) üzerinden SALT OKUNUR araç verisi: hız, vites, SoC, menzil,
 * sinyal, lastik basıncı, dış sıcaklık, kapı ve kilit durumu.
 *
 * - Sınıflar yoksa (ör. bu sınıfları taşımayan yazılım) sessizce "yok": [probe] `classesFound=false`, akış hemen biter.
 * - Hiçbir setter çağrılmaz (yalnız [BydAutoMethodPolicy.READS]). Konfor yazmaları ayrı sınıfta
 *   (`control/BydAutoComfortBackend`, yalnız klima, ana anahtar + ComfortControlPolicy).
 * - Kaynak önceliği depoda: OverDrive > **BYDAuto** > CarProperty > ADB > demo. Bu kaynak birincil seçilirse
 *   anlık görüntünün kaynağı [DataSourceKind.BYD_AUTO] olur (isDemo false); vermediği alanlar null kalır.
 */
class BydAutoSource(
    context: Context,
    private val periodMs: Long = 500L,
    private val maxFailures: Int = 20,
    private val clock: () -> Long = System::currentTimeMillis,
) : VehicleDataSource {
    private val r = BydAutoReflect.get(context)
    private val probeLock = Mutex()

    override val kind = DataSourceKind.BYD_AUTO

    private val _probe = MutableStateFlow(BydAutoProbe.NotTried)
    val probe: StateFlow<BydAutoProbe> = _probe.asStateFlow()

    private val _latest = MutableStateFlow<BydAutoReading?>(null)
    /** Son başarılı okuma (depo birleştirmesi için). */
    val latest: StateFlow<BydAutoReading?> = _latest.asStateFlow()

    /** Yeniden tarar (ör. ADB ile izin verildikten sonra). */
    suspend fun probeNow(reset: Boolean = false): BydAutoProbe = probeLock.withLock {
        if (reset) r.reset()
        runProbe()
    }

    private fun fresh(x: BydAutoReading?): BydAutoReading? = x?.takeIf { clock() - it.timestampMs in -1_000L..FRESH_MS && it.hasAny }

    /** Birincil kaynak olarak: okuma döngüsü taze veri üretiyorsa. */
    override suspend fun isAvailable(): Boolean = fresh(_latest.value) != null

    /** Birincil kaynak akışı: [readings] döngüsünün son değerinden; veri bayatlayınca biter (depo yeniden seçer). */
    override fun snapshots(): Flow<VehicleSnapshot> = flow {
        while (true) {
            val x = fresh(_latest.value) ?: break
            emit(BydAutoMapping.snapshotOf(x))
            delay(1_000L)
        }
    }

    /**
     * Okuma döngüsü (depo bir kez başlatır). Okunabilir cihaz yoksa hemen biter; art arda [maxFailures] tur
     * hiçbir değer gelmezse biter.
     */
    fun readings(): Flow<BydAutoReading> = flow {
        val p = probeNow()
        if (!p.anyReadable) return@flow
        val latch = TurnSignalLatch()
        var failures = 0
        while (failures < maxFailures) {
            val now = clock()
            val raw = readOnce(now)
            val x = raw.copy(turnSignal = if (raw.turnSignal == null) null else latch.update(raw.turnSignal, now))
            if (x.hasAny) {
                failures = 0
                _latest.value = x
                emit(x)
            } else failures++
            delay(periodMs)
        }
        _latest.value = null
    }.flowOn(Dispatchers.IO)

    private fun okDevices(): Set<BydAutoDevice> = _probe.value.devices.filter { it.instanceOk }.map { it.device }.toSet()

    private suspend fun readOnce(now: Long): BydAutoReading {
        val ok = okDevices()
        suspend fun n(d: BydAutoDevice, m: String, vararg a: Int): Number? = if (d in ok) r.number(d, m, *a) else null

        val speed = BydAutoMapping.speedKmhOf(n(BydAutoDevice.SPEED, "getSpeedValue") ?: n(BydAutoDevice.SPEED, "getCurrentSpeed"))
        val gear: Gear? = BydAutoMapping.gearOf(n(BydAutoDevice.GEARBOX, "getGearboxAutoModeType")?.toInt(), r.constants(BydAutoDevice.GEARBOX))
        val soc = BydAutoMapping.socOf(n(BydAutoDevice.STATISTIC, "getElecPercentageValue"))
        val range = BydAutoMapping.rangeOf(n(BydAutoDevice.STATISTIC, "getElecDrivingRangeValue"))
        val tires = if (BydAutoDevice.TYRE in ok) {
            val a = tyreAreas()
            BydAutoMapping.tiresOf(
                n(BydAutoDevice.TYRE, "getTyrePressureValue", a[0]), n(BydAutoDevice.TYRE, "getTyrePressureValue", a[1]),
                n(BydAutoDevice.TYRE, "getTyrePressureValue", a[2]), n(BydAutoDevice.TYRE, "getTyrePressureValue", a[3]),
            )
        } else null
        val outside = BydAutoMapping.outsideTempOf(n(BydAutoDevice.INSTRUMENT, "getOutCarTemperature"))
        val signal: TurnSignalState? = BydAutoMapping.turnSignalOf(n(BydAutoDevice.LIGHT, "getTurnLightFlashState")?.toInt())
        val doors = if (BydAutoDevice.BODYWORK in ok) readDoors(ok) else null
        val locked = if (BydAutoDevice.DOOR_LOCK in ok) {
            val c = r.constants(BydAutoDevice.DOOR_LOCK)
            BydAutoMapping.lockedOf(
                n(BydAutoDevice.DOOR_LOCK, "getDoorLockStatus", lockArea())?.toInt(),
                c["DOOR_LOCK_STATE_LOCK"] ?: BydAutoMapping.LOCK_DEFAULT,
                c["DOOR_LOCK_STATE_UNLOCK"] ?: BydAutoMapping.UNLOCK_DEFAULT,
            )
        } else null
        return BydAutoReading(speed, gear, soc, range, signal, tires, outside, doors, locked, now)
    }

    private fun tyreAreas(): IntArray {
        val c = r.constants(BydAutoDevice.TYRE)
        val keys = listOf("TYRE_COMMAND_AREA_LEFT_FRONT", "TYRE_COMMAND_AREA_RIGHT_FRONT", "TYRE_COMMAND_AREA_LEFT_REAR", "TYRE_COMMAND_AREA_RIGHT_REAR")
        return IntArray(4) { i -> c[keys[i]] ?: BydAutoMapping.TYRE_AREA_DEFAULTS.getValue(keys[i]) }
    }

    /** Sürücü kapısı kilit alanı: sabit küçük bir alan numarasıysa o, değilse 1 (OverDrive `getDoorLockStatus(1)`). */
    private fun lockArea(): Int = r.constants(BydAutoDevice.DOOR_LOCK)["DOOR_LOCK_COMMAND_AREA_LEFT_FRONT"]?.takeIf { it in 1..16 } ?: 1

    private suspend fun readDoors(ok: Set<BydAutoDevice>): DoorStates? {
        if (BydAutoDevice.BODYWORK !in ok) return null
        val c = r.constants(BydAutoDevice.BODYWORK)
        val open = c["BODYWORK_STATE_OPEN"] ?: BydAutoMapping.DOOR_OPEN_DEFAULT
        val closed = c["BODYWORK_STATE_CLOSED"] ?: BydAutoMapping.DOOR_CLOSED_DEFAULT
        suspend fun door(vararg names: String, fallback: Int? = null): Boolean? {
            val area = names.firstNotNullOfOrNull { c[it] } ?: fallback ?: return null
            return BydAutoMapping.doorOpenOf(r.int(BydAutoDevice.BODYWORK, "getDoorState", area), open, closed)
        }
        // Varsayılan alan numaraları yalnız kaynakta görülenler (LF=1, LR=3, HOOD=5); diğerleri yalnız sınıf sabitinden.
        val d = DoorStates(
            frontLeft = door("BODYWORK_CMD_DOOR_LEFT_FRONT", fallback = 1),
            frontRight = door("BODYWORK_CMD_DOOR_RIGHT_FRONT"),
            rearLeft = door("BODYWORK_CMD_DOOR_LEFT_REAR", fallback = 3),
            rearRight = door("BODYWORK_CMD_DOOR_RIGHT_REAR"),
            trunk = door("BODYWORK_CMD_DOOR_LUGGAGE", "BODYWORK_CMD_DOOR_BACK", "BODYWORK_CMD_DOOR_TRUNK"),
            hood = door("BODYWORK_CMD_DOOR_HOOD", fallback = 5),
        )
        return d.takeIf { it.hasAny }
    }

    private suspend fun runProbe(): BydAutoProbe {
        val now = clock()
        r.resolve()
        if (r.loader == null) {
            return publish(
                BydAutoProbe(
                    true, null, emptyList(),
                    "BYDAuto sınıfları bulunamadı (çerçevede ve ${BydAutoReflect.CANDIDATE_PACKAGES.joinToString()} paketlerinde yok)",
                    now,
                ),
            )
        }
        val list = BydAutoDevice.entries.map { d -> probeDevice(d) }
        val note = when {
            list.none { it.classFound } -> "Sınıf yükleyici bulundu ama cihaz sınıfları yok"
            list.none { it.instanceOk } -> "Sınıflar var, getInstance başarısız (izin / gizli API). Ayrıntı cihaz satırlarında."
            else -> null
        }
        return publish(BydAutoProbe(true, r.classSource, list, note, clock()))
    }

    private fun publish(p: BydAutoProbe): BydAutoProbe { _probe.value = p; return p }

    private suspend fun probeDevice(d: BydAutoDevice): BydDeviceStatus {
        val perms = (BydAutoPermissions.readPermissions(d) + (if (d == BydAutoDevice.AC) BydAutoPermissions.COMFORT_SET.toList() else emptyList()))
            .map { r.permissionState(it) }
        if (r.classOf(d) == null) return BydDeviceStatus(d, false, false, "sınıf yok", perms)
        val inst = r.instance(d)
        val unverified = BydAutoMethodPolicy.UNVERIFIED_COMFORT[d].orEmpty().filter { r.hasMethod(d, it) }
        if (inst == null) return BydDeviceStatus(d, true, false, r.instanceError(d), perms, unverifiedSetters = unverified)
        val samples = sampleCalls(d).map { (label, method, args) ->
            val v = when (val c = r.call(d, method, *args)) {
                is BydAutoReflect.Call.Ok -> c.value?.toString() ?: "null"
                is BydAutoReflect.Call.Fail -> "✗ ${c.detail}"
            }
            label to v
        }
        return BydDeviceStatus(d, true, true, null, perms, samples, unverified)
    }

    private fun sampleCalls(d: BydAutoDevice): List<Triple<String, String, IntArray>> = when (d) {
        BydAutoDevice.SPEED -> listOf(Triple("getSpeedValue", "getSpeedValue", IntArray(0)), Triple("getCurrentSpeed", "getCurrentSpeed", IntArray(0)))
        BydAutoDevice.GEARBOX -> listOf(Triple("getGearboxAutoModeType", "getGearboxAutoModeType", IntArray(0)))
        BydAutoDevice.STATISTIC -> listOf(
            Triple("SoC %", "getElecPercentageValue", IntArray(0)),
            Triple("Menzil km", "getElecDrivingRangeValue", IntArray(0)),
        )
        BydAutoDevice.TYRE -> listOf(Triple("Ön sol basınç", "getTyrePressureValue", intArrayOf(tyreAreas()[0])))
        BydAutoDevice.INSTRUMENT -> listOf(Triple("Dış sıcaklık", "getOutCarTemperature", IntArray(0)))
        BydAutoDevice.LIGHT -> listOf(Triple("Sinyal", "getTurnLightFlashState", IntArray(0)))
        BydAutoDevice.BODYWORK -> listOf(Triple("Sürücü kapısı", "getDoorState", intArrayOf(r.constants(d)["BODYWORK_CMD_DOOR_LEFT_FRONT"] ?: 1)))
        BydAutoDevice.DOOR_LOCK -> listOf(Triple("Sürücü kilidi", "getDoorLockStatus", intArrayOf(lockArea())))
        BydAutoDevice.AC -> listOf(
            Triple("Klima", "getAcStartState", IntArray(0)),
            Triple("Fan", "getAcWindLevel", IntArray(0)),
            Triple("Sürücü sıcaklığı", "getTemprature", intArrayOf(r.constants(d)["AC_TEMPERATURE_MAIN"] ?: 1)),
        )
    }

    companion object {
        const val FRESH_MS = 3_000L
    }
}
