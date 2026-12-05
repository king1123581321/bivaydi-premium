package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.Tire
import com.bivaydi.premium.core.vehicle.model.TireSet
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Araç verisi, araca kurulu açık kaynak **OverDrive** uygulamasından (MIT,
 * github.com/yash-srivastava/Overdrive-release) okunur. OverDrive, üçüncü taraf başlatıcılar
 * için yerel bir API sunar: `GET http://127.0.0.1:8080/api/launcher/v1/summary`.
 *
 * - Yalnızca OKUMA: bu sınıf hiçbir komut göndermez (OverDrive'ın araç komutu uçları kullanılmaz).
 * - OverDrive bilmediği değeri `null` döndürür; biz de `null` bırakırız, tahmin etmeyiz.
 * - Art arda [maxFailures] okuma başarısız olursa akış biter; depo kaynağı yeniden seçer.
 */
class OverDriveDataSource(
    private val baseUrl: String = "http://127.0.0.1:8080",
    private val periodMs: Long = 2_000L,
    private val maxFailures: Int = 3,
    private val fetch: (String) -> String? = ::httpGet,
    private val clock: () -> Long = System::currentTimeMillis,
) : VehicleDataSource {

    override val kind = DataSourceKind.OVERDRIVE

    private val summaryUrl get() = "$baseUrl/api/launcher/v1/summary"

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        fetch(summaryUrl)?.let { parse(it, clock()) } != null
    }

    override fun snapshots(): Flow<VehicleSnapshot> = flow {
        var failures = 0
        while (failures < maxFailures) {
            val snap = fetch(summaryUrl)?.let { parse(it, clock()) }
            if (snap == null) failures++ else {
                failures = 0
                emit(snap)
            }
            delay(periodMs)
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        private const val TIMEOUT_MS = 1_500

        fun httpGet(url: String): String? = runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = TIMEOUT_MS
                c.readTimeout = TIMEOUT_MS
                c.setRequestProperty("Accept", "application/json")
                if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
        }.getOrNull()

        /** `summary` yanıtını [VehicleSnapshot]'a çevirir. Geçersiz/hata yanıtında null. */
        fun parse(json: String, nowMs: Long): VehicleSnapshot? {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
            if (root.has("ok") && !root.optBoolean("ok", true)) return null
            if (!root.has("battery") && !root.has("range") && !root.has("state")) return null

            val state = root.optJSONObject("state")
            val range = root.optJSONObject("range")
            val battery = root.optJSONObject("battery")
            val tyres = root.optJSONObject("tyres")
            val power = root.optJSONObject("power")
            val blindSpot = root.optJSONObject("blindSpot") // JSON null / yok → null

            val soc = battery.num("socPct") ?: range.num("socPct")
            val rangeKm = range.num("elecKm") ?: range.num("totalKm")
            val raw = buildMap {
                state?.optStringOrNull("acc")?.let { put("acc", it) }
                state?.optStringOrNull("gear")?.let { put("gear", it) }
                battery.num("tempC")?.let { put("pack_temp_c", it.toString()) }
                range.num("totalKm")?.let { put("range_total_km", it.toString()) }
                // Taraf belirtmeyen kör nokta uyarısı yalnız tanılama için saklanır (kamera bunu kullanmaz).
                blindSpot.num("any")?.let { put("blind_spot_any", it.toInt().toString()) }
            }
            return VehicleSnapshot(
                source = DataSourceKind.OVERDRIVE,
                oemSpeedKmh = null, // summary hız vermiyor; hız GPS'ten gelir
                gear = gearOf(state?.optStringOrNull("gear")),
                socPercent = soc?.takeIf { it in 0f..100f },
                sohPercent = battery.num("healthPct")?.takeIf { it in 1f..100f },
                hvVoltage = null,
                lv12Voltage = null,
                powerKw = power.num("packKw"),
                rangeKm = rangeKm?.takeIf { it in 0f..2000f },
                tires = tiresOf(tyres),
                turnSignal = TurnSignal.NONE,
                timestampMs = nowMs,
                rawReadings = raw,
                usableKwh = battery.num("usableKwh")?.takeIf { it in 10f..200f },
                blindSpotLeft = blindSpot.flag("left"),
                blindSpotRight = blindSpot.flag("right"),
            )
        }

        /**
         * OverDrive `blindSpot` seviyesi: 1 = uyarı (kısa tutma penceresi içinde), 0 = yok.
         * Blok/alan yoksa, null ya da sayı değilse veya negatifse null (bilinmiyor; tahmin edilmez).
         */
        private fun JSONObject?.flag(key: String): Boolean? {
            if (this != null && has(key) && opt(key) is Boolean) return optBoolean(key)
            val v = num(key) ?: return null
            return if (v < 0f) null else v > 0f
        }

        internal fun gearOf(s: String?): Gear = when (s) {
            "P" -> Gear.P
            "R" -> Gear.R
            "N" -> Gear.N
            "D", "S", "M" -> Gear.D
            else -> Gear.UNKNOWN
        }

        /** Dört lastiğin de basıncı varsa set; biri bile yoksa null (eksik veri doldurulmaz). */
        private fun tiresOf(t: JSONObject?): TireSet? {
            val bars = listOf("flBar", "frBar", "rlBar", "rrBar").map { t.num(it)?.takeIf { b -> b in 0.5f..6f } }
            if (bars.any { it == null }) return null
            val (fl, fr, rl, rr) = bars.map { Tire(it!! * 100f, null) }
            return TireSet(fl, fr, rl, rr)
        }

        private fun JSONObject?.num(key: String): Float? {
            if (this == null || !has(key) || isNull(key)) return null
            val v = opt(key) as? Number ?: return null
            return v.toFloat().takeIf { it.isFinite() }
        }

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }
    }
}
