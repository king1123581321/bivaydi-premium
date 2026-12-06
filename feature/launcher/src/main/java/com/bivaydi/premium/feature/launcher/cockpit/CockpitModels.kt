package com.bivaydi.premium.feature.launcher.cockpit

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.widget.Toast
import androidx.compose.runtime.Immutable
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TireSet
import com.bivaydi.premium.core.vehicle.model.TripStats
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.DriveMode
import com.bivaydi.premium.feature.launcher.NavSummary
import com.bivaydi.premium.feature.launcher.isCharging
import com.bivaydi.premium.feature.launcher.resolveDriveMode
import kotlin.math.roundToInt

/**
 * Kokpit (Tesla tarzı) ana ekranının tek, değişmez durum modeli.
 *
 * Kural (CLAUDE.md): doğrulanmamış OEM verisi (vites, batarya, menzil, TPMS, kör nokta) DEMO kaynakta
 * `null`'dır — ekranda gerçek gibi görünmez. Otopilot / hız sabitleyici verisi yoktur, bu yüzden modelde de yoktur.
 */
@Immutable
data class CockpitHomeState(
    /** Gösterilen hız (GPS, yoksa doğrulanmış OEM hızı), tam sayı km/s. */
    val speedKmh: Int,
    /** OSM maxspeed (km/s); bilinmiyorsa null. */
    val speedLimitKmh: Int?,
    /** Vites (OverDrive); bilinmiyor ya da DEMO ise null → P R N D sönük. */
    val gear: Gear?,
    val socPercent: Float?,
    val rangeKm: Int?,
    val isDemo: Boolean,
    val charging: Boolean,
    /** Kişisel menzil (son gerçek sürüşlerin tüketimiyle); yetersiz veri / demo → null. */
    val personalRangeKm: Int?,
    /** ConsumptionTracker: son ~300 km gerçek ortalama (kWh/100 km); yetersiz veri → null. */
    val avgKwhPer100Km: Float?,
    /** Bu yolculuğun net tüketimi (kWh/100 km); yalnız gerçek kaynak ve ≥1 km'de. */
    val tripKwhPer100Km: Float?,
    val tripKm: Double,
    /** Lastik basınçları; yalnız gerçek kaynaktan (DEMO → null, kart gösterilmez). */
    val tires: TireSet?,
    /** Aracın kör nokta radarı (OverDrive); null = veri yok. */
    val blindSpotLeft: Boolean?,
    val blindSpotRight: Boolean?,
    val sentryArmed: Boolean,
    val nav: NavSummary,
    /** Rota (ya da hesaplanmakta olan hedef) var mı. */
    val routeActive: Boolean,
    val mode: DriveMode,
    val network: CockpitNetwork,
    /** Open-Meteo hava sıcaklığı (dış ortam, şehir ölçeği); yoksa null. Araç sensörü değildir. */
    val weatherTempC: Int?,
) {
    val overLimit: Boolean get() = speedLimitKmh != null && speedKmh > speedLimitKmh
    val lowBattery: Boolean get() = socPercent != null && socPercent < LOW_SOC

    companion object {
        const val LOW_SOC = 20f

        fun from(
            state: VehicleState,
            nav: NavSummary,
            routeActive: Boolean,
            trip: TripStats,
            avgKwhPerKm: Double?,
            personalRangeKm: Double?,
            sentryArmed: Boolean,
            network: CockpitNetwork,
            weatherTempC: Int?,
        ): CockpitHomeState {
            val demo = state.isDemo
            val s = state.snapshot
            val speed = state.displaySpeedKmh.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
            val netKwh = trip.energyKwh - trip.regenKwh
            return CockpitHomeState(
                speedKmh = speed.roundToInt(),
                speedLimitKmh = nav.speedLimit?.takeIf { it > 0 },
                gear = s.gear.takeIf { !demo && it != Gear.UNKNOWN },
                socPercent = s.socPercent?.takeIf { !demo && it.isFinite() }?.coerceIn(0f, 100f),
                rangeKm = s.rangeKm?.takeIf { !demo && it.isFinite() && it >= 0f }?.roundToInt(),
                isDemo = demo,
                charging = state.isCharging(),
                personalRangeKm = personalRangeKm?.takeIf { !demo && it.isFinite() && it > 0.0 }?.roundToInt(),
                avgKwhPer100Km = avgKwhPerKm?.takeIf { it.isFinite() && it > 0.0 }?.let { (it * 100.0).toFloat() },
                tripKwhPer100Km = if (!demo && trip.distanceKm >= 1.0 && netKwh > 0.0) (netKwh / trip.distanceKm * 100.0).toFloat() else null,
                tripKm = trip.distanceKm.takeIf { it.isFinite() } ?: 0.0,
                tires = s.tires.takeIf { !demo },
                blindSpotLeft = s.blindSpotLeft.takeIf { !demo },
                blindSpotRight = s.blindSpotRight.takeIf { !demo },
                sentryArmed = sentryArmed,
                nav = nav,
                routeActive = routeActive,
                mode = resolveDriveMode(state),
                network = network,
                weatherTempC = weatherTempC,
            )
        }
    }
}

/** Yalnız okunan bağlantı durumu (ConnectivityDiagnostics); bilinmeyen = null. */
@Immutable
data class CockpitNetwork(
    /** "Wi-Fi", "Hücresel", "Bağlantı yok", "—" … */
    val label: String,
    val wifiOn: Boolean?,
    val bluetoothOn: Boolean?,
) {
    val online: Boolean get() = label.isNotBlank() && label != "—" && label != "Bağlantı yok"

    companion object {
        val Unknown = CockpitNetwork("—", null, null)
    }
}

/** Kokpit'in kısa metinleri (saf; birim test edilir). */
object CockpitText {
    fun kwh100(v: Float): String = "%.1f".format(v).replace('.', ',')

    fun km(v: Double): String = "%.1f km".format(v).replace('.', ',')

    fun bar(kpa: Float): String = "%.1f".format(kpa / 100f).replace('.', ',')

    /** "Varış 14:32 · 12 km · 18 dk" — bilinen parçalardan. */
    fun etaLine(nav: NavSummary): String = listOfNotNull(
        nav.eta?.let { "Varış $it" },
        nav.remainingKm?.let { "%.0f km".format(it) },
        nav.remainingMin?.let { "$it dk" },
    ).joinToString(" · ")
}

/**
 * Kokpit'in dışarıya açılan eylemleri. HİÇBİRİ araca komut göndermez:
 * - Klima: BYD'nin KENDİ klima ekranını paket yöneticisinin başlatma intent'iyle açar (ayarı kullanıcı orada yapar).
 * - Telefon: çevirici / BT telefon uygulamasını açar.
 * - Ses: Android `AudioManager` medya akışı (ünitenin kendi sesi), araç CAN'ı değil.
 */
object CockpitLaunchers {
    /**
     * Klima ekranı için denenen paketler (DiLink sürümüne göre değişir; doğrulanmamış adaylar).
     * Önce kullanıcı ayarı ([com.bivaydi.premium.core.vehicle.settings.AppSettings.climatePackage]),
     * sonra bu liste, sonra "com.byd" ile başlayan ve adı klima olan başlatılabilir uygulama aranır.
     */
    val CLIMATE_PACKAGES = listOf(
        "com.byd.airconditioner",
        "com.byd.aircondition",
        "com.byd.airconditioning",
        "com.byd.ac",
        "com.byd.hvac",
        "com.byd.climate",
        "com.byd.bydac",
        "com.byd.autoac",
        "com.byd.carac",
    )

    /** Çevirici bulunamazsa denenen BT telefon paketleri (doğrulanmamış adaylar). */
    val PHONE_PACKAGES = listOf(
        "com.byd.bluetooth",
        "com.byd.btphone",
        "com.byd.phone",
        "com.android.bluetooth",
        "com.android.dialer",
    )

    private val CLIMATE_LABEL_HINTS = listOf("klima", "climate", "air condition", "air-condition", "hvac", "a/c", "空调")
    private val CLIMATE_PKG_SEGMENTS = setOf("ac", "hvac", "climate", "aircondition", "airconditioner", "airconditioning", "bydac", "autoac")

    /** Paket/etiket bir BYD klima uygulamasına benziyor mu (saf; birim test edilir). */
    fun looksLikeClimateApp(packageName: String, label: String): Boolean {
        if (!packageName.startsWith("com.byd")) return false
        val l = label.lowercase()
        if (CLIMATE_LABEL_HINTS.any { l.contains(it) }) return true
        return packageName.lowercase().split('.').any { it in CLIMATE_PKG_SEGMENTS }
    }

    /** Paketin başlatma intent'i: önce LAUNCHER, yoksa paketin dışa açık MAIN etkinliği. */
    fun launchIntentFor(context: Context, packageName: String): Intent? {
        if (packageName.isBlank()) return null
        val pm = context.packageManager
        return runCatching {
            pm.getLaunchIntentForPackage(packageName)
                ?: pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).setPackage(packageName), 0)
                    .firstOrNull { it.activityInfo?.exported == true }
                    ?.activityInfo
                    ?.let { Intent(Intent.ACTION_MAIN).setClassName(it.packageName, it.name) }
        }.getOrNull()
    }

    /** BYD klima ekranının intent'i ya da null. */
    fun climateIntent(context: Context, preferredPackage: String): Intent? {
        launchIntentFor(context, preferredPackage.trim())?.let { return it }
        CLIMATE_PACKAGES.forEach { pkg -> launchIntentFor(context, pkg)?.let { return it } }
        val pm = context.packageManager
        val found = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
                .firstOrNull { ri ->
                    val pkg = ri.activityInfo?.packageName ?: return@firstOrNull false
                    looksLikeClimateApp(pkg, runCatching { ri.loadLabel(pm).toString() }.getOrDefault(""))
                }
                ?.activityInfo?.packageName
        }.getOrNull()
        return found?.let { launchIntentFor(context, it) }
    }

    fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    fun openClimate(context: Context, preferredPackage: String) {
        val ok = climateIntent(context, preferredPackage)?.let { start(context, it) } ?: false
        if (!ok) toast(context, "Klima uygulaması bulunamadı")
    }

    fun openPhone(context: Context) {
        if (start(context, Intent(Intent.ACTION_DIAL))) return
        val ok = PHONE_PACKAGES.firstNotNullOfOrNull { launchIntentFor(context, it) }?.let { start(context, it) } ?: false
        if (!ok) toast(context, "Telefon uygulaması bulunamadı")
    }

    /** Medya akışının sesini bir adım değiştirir (sistem ses göstergesiyle). */
    fun adjustMediaVolume(context: Context, up: Boolean) {
        runCatching {
            val am = context.getSystemService(AudioManager::class.java) ?: return
            am.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI,
            )
        }
    }

    fun toast(context: Context, text: String) {
        runCatching { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    }
}

/** Klasik ana ekrandan Kokpit'e hızlı geçiş için `onOpen` kimliği (BivaydiRoot yakalar). */
const val COCKPIT_TOGGLE_ID = "__cockpit"

/** Kokpit "Hedef Ara" çubuğundaki rutin hedef önerisi (kendi rota geçmişimizden; yalnız cihazda). */
@Immutable
data class RouteSuggestionUi(val title: String, val subtitle: String, val kind: Kind) {
    enum class Kind { HOME, WORK, OTHER }
}
