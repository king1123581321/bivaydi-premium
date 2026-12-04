package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

fun interface ShellExecutor {
    /** Komutu çalıştırır, stdout döner; başarısızsa null. */
    fun run(command: String, timeoutMs: Long): String?
}

/** Uygulamanın kendi UID'siyle çalışır. `service call autoservice` normalde burada izin hatası verir. */
class RuntimeShellExecutor : ShellExecutor {
    override fun run(command: String, timeoutMs: Long): String? = runCatching {
        val p = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val finished = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) { p.destroy(); return null }
        p.inputStream.bufferedReader().use { it.readText() }
    }.getOrNull()
}

data class ParcelResult(val status: Int, val words: List<Int>) {
    val firstValue: Int? get() = words.getOrNull(0)
}

/**
 * `service call` çıktısını ayrıştırır, örn.:
 *   Result: Parcel(00000000 0000001e   '........')
 *   Result: Parcel(\n  0x00000000: 00000000 3f800000 '........')
 * İlk 32-bit kelime durum kodu (0 = OK), sonrakiler dönüş değerleri.
 */
object ServiceCallParser {
    private val hexWord = Regex("""(?<![0-9a-fA-Fx])[0-9a-fA-F]{8}(?![0-9a-fA-F])""")

    fun parse(output: String?): ParcelResult? {
        if (output == null) return null
        val start = output.indexOf("Parcel(")
        if (start < 0) return null
        val end = output.lastIndexOf(')').takeIf { it > start } ?: output.length
        val body = output.substring(start + 7, end)
            .replace(Regex("""'[^']*'"""), " ")
            .replace(Regex("""0x[0-9a-fA-F]+:"""), " ")
        val words = hexWord.findAll(body).map { it.value.toLong(16).toInt() }.toList()
        if (words.isEmpty()) return null
        return ParcelResult(status = words.first(), words = words.drop(1))
    }
}

/**
 * Komutlar DiPlay `docs/BYD_NAVIGATION.md` belgesinden alınmıştır (DiLink 5.1'de test edilmiş):
 *   hız:  service call autoservice 7 i32 1013 i32 -1807745016
 *   vites: service call autoservice 5 i32 1011 i32 555745336
 * Bu komutlar yalnızca ADB shell (UID 2000) ile çalışır. Uygulama UID'siyle `isAvailable()`
 * false döner ve repository otomatik olarak [MockVehicleDataSource]'a düşer.
 *
 * DOĞRULANMAMIŞ: hız değerinin ölçeği (int mi float-bit mi) ve vites ham değer → P/R/N/D
 * eşlemesi. Bu yüzden ham değerler `rawReadings` içinde gösterilir ve [gearMap]
 * araçta kalibre edilerek doldurulmalıdır. Boş eşleme = Gear.UNKNOWN (güvenli taraf).
 */
class AdbBridgeDataSource(
    private val shell: ShellExecutor = RuntimeShellExecutor(),
    private val periodMs: Long = 1_000L,
    private val gearMap: Map<Int, Gear> = emptyMap(),
    private val clock: () -> Long = System::currentTimeMillis,
) : VehicleDataSource {

    companion object {
        const val CMD_SPEED = "service call autoservice 7 i32 1013 i32 -1807745016"
        const val CMD_GEAR = "service call autoservice 5 i32 1011 i32 555745336"
        private const val TIMEOUT_MS = 1_500L
    }

    override val kind = DataSourceKind.ADB_BRIDGE

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        val r = ServiceCallParser.parse(shell.run(CMD_SPEED, TIMEOUT_MS))
        r != null && r.status == 0 && r.firstValue != null
    }

    fun readOnce(): VehicleSnapshot {
        val speed = ServiceCallParser.parse(shell.run(CMD_SPEED, TIMEOUT_MS))
        val gear = ServiceCallParser.parse(shell.run(CMD_GEAR, TIMEOUT_MS))
        val rawSpeed = speed?.takeIf { it.status == 0 }?.firstValue
        val rawGear = gear?.takeIf { it.status == 0 }?.firstValue
        return VehicleSnapshot(
            source = kind,
            oemSpeedKmh = rawSpeed?.let(::interpretSpeed),
            gear = rawGear?.let { gearMap[it] } ?: Gear.UNKNOWN,
            socPercent = null, sohPercent = null, hvVoltage = null, lv12Voltage = null,
            powerKw = null, rangeKm = null, tires = null,
            turnSignal = TurnSignal.NONE,
            timestampMs = clock(),
            rawReadings = buildMap {
                rawSpeed?.let { put("speed_raw", "0x%08x".format(it)) }
                rawGear?.let { put("gear_raw", it.toString()) }
            },
        )
    }

    /** Float-bit yorumu makul aralıktaysa onu, değilse tam sayıyı kullanır; ikisi de değilse null. */
    internal fun interpretSpeed(raw: Int): Float? {
        val asFloat = Float.fromBits(raw)
        if (asFloat.isFinite() && asFloat in 0.1f..300f) return asFloat
        if (raw in 0..300) return raw.toFloat()
        return null
    }

    override fun snapshots(): Flow<VehicleSnapshot> = flow {
        while (true) {
            emit(readOnce())
            delay(periodMs)
        }
    }.flowOn(Dispatchers.IO)
}
