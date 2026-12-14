package com.bivaydi.premium.core.vehicle.control

import android.content.Context
import com.bivaydi.premium.core.vehicle.data.BydAutoDevice
import com.bivaydi.premium.core.vehicle.data.BydAutoMapping
import com.bivaydi.premium.core.vehicle.data.BydAutoMethodPolicy
import com.bivaydi.premium.core.vehicle.data.BydAutoPermissions
import com.bivaydi.premium.core.vehicle.data.BydAutoReflect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Konfor komutları için BYD çerçeve API'si (`android.hardware.bydauto.ac.BYDAutoAcDevice`) arka ucu — aracın kendi OEM arayüzü.
 *
 * YALNIZ klima: aç/kapa (`start(0)`/`stop(0)`), fan (`setAcWindLevel(kademe, 0)`), sürücü sıcaklığı
 * (`setAcTemperature(bölge, °C, 0, aşama)` iki aşamalı). Kaynak: byd-dashvoice (MIT) — gerçek donanımda (Di2.1H) denenmiş;
 * yöntem imzaları Shark 6 dökümünde (SharkHub) aynı. **Bu araçta (DiLink 5) denenmedi**; her yazma geri okunarak doğrulanır.
 *
 * Cam, sunroof, bagaj, kilit, ışık setter'ları değer alanı doğrulanmadığı için ÇAĞRILMAZ (tanılamada "bulundu ama
 * doğrulanmadı"). Sürüş dinamiği yöntemleri [BydAutoMethodPolicy] tarafından her çağrıdan önce reddedilir.
 */
class BydAutoComfortBackend(
    context: Context,
    private val verifyDelayMs: Long = 800L,
    private val phaseDelayMs: Long = 500L,
) : ComfortBackend {
    private val r = BydAutoReflect.get(context)
    override val name: String = "BYDAuto (klima)"

    private val ac = BydAutoDevice.AC
    private fun c(n: String): Int? = r.constants(ac)[n]
    private val zoneDriver: Int get() = c("AC_TEMPERATURE_MAIN") ?: 1
    private val powerOn: Int get() = c("AC_POWER_ON") ?: BydAutoMapping.AC_POWER_ON_DEFAULT
    private val powerOff: Int get() = c("AC_POWER_OFF") ?: BydAutoMapping.AC_POWER_OFF_DEFAULT

    private fun unsupported(f: ComfortFeature, why: String) = FeatureSupport(f, SupportLevel.UNSUPPORTED, false, why)

    override suspend fun probe(): ComfortDiagnostics = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        r.resolve()
        if (r.classOf(ac) == null) {
            val why = if (r.loader == null) "BYDAuto sınıfları yok" else "BYDAutoAcDevice sınıfı yok"
            return@withContext ComfortDiagnostics(name, why, ComfortFeature.entries.map { unsupported(it, why) }, now)
        }
        val setPerm = r.permissionState(BydAutoPermissions.name(ac, BydAutoPermissions.Kind.SET))
        val inst = r.instance(ac)
        val instErr = r.instanceError(ac)
        val list = mutableListOf<FeatureSupport>()
        suspend fun add(f: ComfortFeature, getter: String, args: IntArray, setter: String) {
            if (inst == null) {
                val sec = instErr?.contains("SecurityException") == true
                list += FeatureSupport(f, if (sec) SupportLevel.NO_PERMISSION else SupportLevel.UNSUPPORTED, false, instErr ?: "getInstance başarısız")
                return
            }
            if (!r.hasMethod(ac, setter)) { list += unsupported(f, "$setter yok"); return }
            val read = r.call(ac, getter, *args)
            val readable = read is BydAutoReflect.Call.Ok && read.value is Number
            val permText = when (setPerm.granted) {
                true -> "SET izni var"
                false -> "SET izni yok (${setPerm.protection ?: "?"})"
                null -> "SET izni tanımsız"
            }
            val readText = when (read) {
                is BydAutoReflect.Call.Ok -> "okunan: ${read.value}"
                is BydAutoReflect.Call.Fail -> "okunamadı: ${read.detail}"
            }
            // Yazılabilir sayılması için: okuma çalışıyor (geri okuma doğrulaması şart) VE SET izni reddedilmiş değil.
            val level = when {
                read is BydAutoReflect.Call.Fail && read.security -> SupportLevel.NO_PERMISSION
                !readable -> SupportLevel.UNSUPPORTED
                setPerm.granted == false -> SupportLevel.NO_PERMISSION
                else -> SupportLevel.WRITABLE
            }
            list += FeatureSupport(f, level, readable, "$setter · $readText · $permText · araçta doğrulanmadı")
        }
        add(ComfortFeature.CLIMATE_POWER, "getAcStartState", IntArray(0), "start")
        add(ComfortFeature.FAN, "getAcWindLevel", IntArray(0), "setAcWindLevel")
        add(ComfortFeature.CLIMATE_TEMP, "getTemprature", intArrayOf(zoneDriver), "setAcTemperature")
        val done = list.map { it.feature }.toSet()
        val foundUnverified = unverifiedFound()
        ComfortFeature.entries.filter { it !in done }.forEach { f ->
            list += unsupported(f, "BYDAuto yolu doğrulanmadı — çağrılmaz")
        }
        val w = list.count { it.level == SupportLevel.WRITABLE }
        val summary = buildString {
            append(if (w > 0) "$w klima özelliği yazılabilir (araçta doğrulanmadı)" else "Klima yazılamıyor")
            if (foundUnverified.isNotEmpty()) append(" · Bulundu ama doğrulanmadı: ${foundUnverified.joinToString()}")
        }
        ComfortDiagnostics(name, summary, list, now)
    }

    /** Sınıflarda bulunan ama doğrulanmadığı için çağrılmayan konfor setter'ları ("Cihaz.yöntem"). */
    fun unverifiedFound(): List<String> = BydAutoDevice.entries.flatMap { d ->
        BydAutoMethodPolicy.UNVERIFIED_COMFORT[d].orEmpty().filter { r.hasMethod(d, it) }.map { "${d.simpleName}.$it" }
    }

    override suspend fun readState(): ComfortReadState = withContext(Dispatchers.IO) {
        val power = BydAutoMapping.acPowerOf(r.int(ac, "getAcStartState"), powerOn, powerOff)
        val fan = r.int(ac, "getAcWindLevel")?.takeIf { it in 0..FAN_MAX }
        val temp = r.number(ac, "getTemprature", zoneDriver)?.toFloat()?.takeIf { it in TEMP_MIN..TEMP_MAX }
        ComfortReadState(
            power = power, setTempC = temp, tempRange = TEMP_MIN..TEMP_MAX,
            fan = fan, fanRange = 1..FAN_MAX, readAtMs = System.currentTimeMillis(),
        )
    }

    private fun result(call: BydAutoReflect.Call, what: String): ComfortResult? = when (call) {
        is BydAutoReflect.Call.Ok -> null
        is BydAutoReflect.Call.Fail -> when {
            call.rejected -> ComfortResult.Denied(call.detail)
            call.security -> ComfortResult.NoPermission("$what: ${call.detail}")
            else -> ComfortResult.Failed("$what: ${call.detail}")
        }
    }

    private suspend fun verify(expectedOk: suspend () -> Boolean?, label: String): ComfortResult {
        delay(verifyDelayMs)
        val v = expectedOk()
        return ComfortResult.Done(v, "$label · BYDAuto" + when (v) { true -> " · geri okuma doğruladı"; false -> " · araç değeri değiştirmedi"; null -> "" })
    }

    override suspend fun execute(cmd: ComfortCommand): ComfortResult = withContext(Dispatchers.IO) {
        when (cmd) {
            is ComfortCommand.ClimatePower -> {
                val call = r.call(ac, if (cmd.on) "start" else "stop", SOURCE_UI)
                result(call, "Klima")?.let { return@withContext it }
                verify({ BydAutoMapping.acPowerOf(r.int(ac, "getAcStartState"), powerOn, powerOff)?.let { it == cmd.on } }, ComfortText.label(cmd))
            }
            is ComfortCommand.SetFan -> setFan(cmd.level, ComfortText.label(cmd))
            is ComfortCommand.StepFan -> {
                val cur = r.int(ac, "getAcWindLevel") ?: return@withContext ComfortResult.Failed("Mevcut fan kademesi okunamadı; komut gönderilmedi")
                val next = when {
                    cmd.up && cur >= FAN_MAX -> if (cmd.wrap) 1 else FAN_MAX
                    cmd.up -> (cur + 1).coerceAtLeast(1)
                    else -> (cur - 1).coerceAtLeast(1)
                }
                setFan(next, ComfortText.label(cmd))
            }
            is ComfortCommand.SetTemperature -> setTemp(cmd.celsius.roundToInt(), ComfortText.label(cmd))
            is ComfortCommand.StepTemperature -> {
                val cur = r.number(ac, "getTemprature", zoneDriver)?.toFloat()?.takeIf { it in TEMP_MIN..TEMP_MAX }
                    ?: return@withContext ComfortResult.Failed("Mevcut sıcaklık okunamadı; komut gönderilmedi")
                setTemp(cur.roundToInt() + if (cmd.up) 1 else -1, ComfortText.label(cmd))
            }
            else -> ComfortResult.Unsupported("${cmd.feature.label}: BYDAuto yolu doğrulanmadı")
        }
    }

    private suspend fun setFan(level: Int, label: String): ComfortResult {
        if (level <= 0) return ComfortResult.Unsupported("Fan 0 yerine klimayı kapatın")
        val l = level.coerceIn(1, FAN_MAX)
        result(r.call(ac, "setAcWindLevel", l, SOURCE_UI), "Fan")?.let { return it }
        return verify({ r.int(ac, "getAcWindLevel")?.let { it == l } }, label)
    }

    /** İki aşamalı yazma: aşama 1 (hazırla) → ~500 ms → aşama 2 (uygula); dönüş kodu güvenilmez, geri okuma esastır. */
    private suspend fun setTemp(celsius: Int, label: String): ComfortResult {
        val t = celsius.coerceIn(TEMP_MIN.toInt(), TEMP_MAX.toInt())
        result(r.call(ac, "setAcTemperature", zoneDriver, t, SOURCE_UI, PHASE_ARM), "Sıcaklık")?.let { return it }
        delay(phaseDelayMs)
        result(r.call(ac, "setAcTemperature", zoneDriver, t, SOURCE_UI, PHASE_COMMIT), "Sıcaklık")?.let { return it }
        return verify({ r.number(ac, "getTemprature", zoneDriver)?.toFloat()?.let { it.roundToInt() == t } }, label)
    }

    companion object {
        const val SOURCE_UI = 0
        const val PHASE_ARM = 1
        const val PHASE_COMMIT = 2
        const val FAN_MAX = 7
        const val TEMP_MIN = 17f
        const val TEMP_MAX = 30f
    }
}
