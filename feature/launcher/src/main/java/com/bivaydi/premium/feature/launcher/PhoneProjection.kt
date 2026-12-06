package com.bivaydi.premium.feature.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager

/*
 * Telefon yansıtma kısayolları (ana ekran medya alanı): Apple CarPlay, Android Auto, DiPlay.
 * Resmî adlar yalnız metin olarak kullanılır; Apple/Google logosu YOK (kendi çizdiğimiz telefon+araç glifi).
 * Bu uygulama yansıtmayı kendisi yapmaz: CarPlay'i (Apple MFi) DiPlay alır, Android Auto'yu kurulu bir alıcı uygulama.
 * Yalnız o uygulamaların başlatıcı ekranları AÇILIR; araca ya da onlara komut gönderilmez.
 */

/** Yansıtma hedefi. [title] resmî ad (yalnız metin). */
enum class ProjectionTarget(val title: String, val short: String) {
    CARPLAY("Apple CarPlay", "CarPlay"),
    ANDROID_AUTO("Android Auto", "Android Auto"),
    DIPLAY("DiPlay", "DiPlay"),
}

/** Başlatıcıda görünen bir etkinlik (paket + sınıf + etiket); Android'den bağımsız → birim testli seçim. */
data class LaunchableApp(val packageName: String, val activityName: String, val label: String)

/** Hangi yüklü uygulamanın hangi hedefi açacağı (saf mantık). */
object ProjectionResolver {
    const val DIPLAY_PACKAGE = "com.shihab.diplay"

    /**
     * Bilinen Android Auto alıcıları (öncelik sırasıyla). Doğrulanmamış adaylar: yalnız varlık sorgulanır ve
     * başlatıcı etkinlikleri açılır. Liste manifestteki `<queries>` ile aynı tutulur.
     */
    val ANDROID_AUTO_PACKAGES = listOf(
        "com.zjinnova.zlink",
        "cn.manstep.phonemirrorBox",
        "com.ts.androidauto",
    )
    val ANDROID_AUTO_PREFIXES = listOf("com.carlinkit.")

    /** Telefon tarafı uygulamaları: araç ekranında alıcı DEĞİLDİR, seçilmez. */
    private val PHONE_SIDE = setOf("com.google.android.projection.gearhead")

    private fun mentionsAndroidAuto(label: String): Boolean {
        val l = label.lowercase()
        return "android auto" in l || "androidauto" in l
    }

    private fun mentionsCarPlay(label: String): Boolean = "carplay" in label.lowercase().replace(" ", "")

    fun isDiPlay(a: LaunchableApp): Boolean =
        a.packageName == DIPLAY_PACKAGE || a.packageName.contains("diplay", ignoreCase = true) ||
            a.label.contains("DiPlay", ignoreCase = true)

    /** DiPlay etkinlikleri: önce bilinen paket. */
    private fun diPlayApps(apps: List<LaunchableApp>) =
        apps.filter(::isDiPlay).sortedBy { if (it.packageName == DIPLAY_PACKAGE) 0 else 1 }

    fun resolve(target: ProjectionTarget, apps: List<LaunchableApp>): LaunchableApp? {
        val diplay = diPlayApps(apps)
        return when (target) {
            // DiPlay'in ayrı bir "CarPlay" etkinliği varsa o; yoksa DiPlay'in ana ekranı (CarPlay'i o başlatır).
            ProjectionTarget.CARPLAY -> diplay.firstOrNull { mentionsCarPlay(it.label) } ?: mainDiPlay(diplay)
            ProjectionTarget.DIPLAY -> mainDiPlay(diplay)
            ProjectionTarget.ANDROID_AUTO -> androidAuto(apps, diplay)
        }
    }

    private fun mainDiPlay(diplay: List<LaunchableApp>): LaunchableApp? =
        diplay.firstOrNull { !mentionsCarPlay(it.label) && !mentionsAndroidAuto(it.label) } ?: diplay.firstOrNull()

    private fun androidAuto(apps: List<LaunchableApp>, diplay: List<LaunchableApp>): LaunchableApp? {
        // 1) DiPlay Android Auto'yu da destekliyorsa (ayrı etiketli etkinlik)
        diplay.firstOrNull { mentionsAndroidAuto(it.label) }?.let { return it }
        val candidates = apps.filter { it.packageName !in PHONE_SIDE }
        // 2) bilinen paketler, sırayla
        ANDROID_AUTO_PACKAGES.forEach { pkg -> candidates.firstOrNull { it.packageName == pkg }?.let { return it } }
        // 3) bilinen önekler (Carlinkit)
        candidates.firstOrNull { a -> ANDROID_AUTO_PREFIXES.any { a.packageName.startsWith(it) } }?.let { return it }
        // 4) genel: etiketi "Android Auto" geçen başlatıcı etkinliği
        return candidates.firstOrNull { mentionsAndroidAuto(it.label) }
    }
}

/** Kartta gösterilen bağlantı durumu (saf). */
data class ProjectionStatus(
    val diplayInstalled: Boolean = false,
    /** Android Auto'yu açacak uygulamanın etiketi; yoksa null. */
    val androidAutoLabel: String? = null,
    /** Kablolu CarPlay için iPhone USB'ye takılı mı (izinsiz aygıt listesi). */
    val iPhoneOnUsb: Boolean = false,
    /** DiPlay canlı CarPlay haritası akıyor mu (EMBED_MAP akış durumu). */
    val carPlayStreaming: Boolean = false,
) {
    enum class Kind { Connected, Ready, Missing }

    data class Line(val text: String, val kind: Kind) {
        val available: Boolean get() = kind != Kind.Missing
    }

    companion object {
        /** Yüklü uygulamalardan durum (saf; USB ve akış bilgisi çağırandan). */
        fun from(apps: List<LaunchableApp>, iPhoneOnUsb: Boolean, streaming: Boolean) = ProjectionStatus(
            diplayInstalled = ProjectionResolver.resolve(ProjectionTarget.DIPLAY, apps) != null,
            androidAutoLabel = ProjectionResolver.resolve(ProjectionTarget.ANDROID_AUTO, apps)
                ?.let { a -> a.label.ifBlank { a.packageName } },
            iPhoneOnUsb = iPhoneOnUsb,
            carPlayStreaming = streaming,
        )
    }

    fun line(target: ProjectionTarget): Line = when (target) {
        ProjectionTarget.CARPLAY -> when {
            !diplayInstalled -> Line("DiPlay yüklü değil", Kind.Missing)
            carPlayStreaming -> Line("Bağlı · harita akıyor", Kind.Connected)
            iPhoneOnUsb -> Line("iPhone USB'de", Kind.Connected)
            else -> Line("iPhone'u USB ile bağlayın", Kind.Ready)
        }
        ProjectionTarget.ANDROID_AUTO ->
            if (androidAutoLabel != null) Line("Hazır · $androidAutoLabel", Kind.Ready)
            else Line("Android Auto alıcısı yüklü değil", Kind.Missing)
        ProjectionTarget.DIPLAY -> when {
            !diplayInstalled -> Line("Yüklü değil", Kind.Missing)
            carPlayStreaming -> Line("CarPlay haritası paylaşılıyor", Kind.Connected)
            else -> Line("Hazır", Kind.Ready)
        }
    }
}

/** PackageManager / USB tarafı. Hatalar yutulur (DiLink sürümleri farklı davranabilir). */
object PhoneProjection {
    private const val APPLE_VENDOR_ID = 0x05AC

    fun launchableApps(ctx: Context): List<LaunchableApp> = runCatching {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(main, PackageManager.MATCH_ALL).map { ri ->
            LaunchableApp(
                ri.activityInfo.packageName, ri.activityInfo.name,
                runCatching { ri.loadLabel(pm).toString() }.getOrDefault(""),
            )
        }.filter { it.packageName != ctx.packageName }
    }.getOrDefault(emptyList())

    fun iPhoneOnUsb(ctx: Context): Boolean = runCatching {
        val um = ctx.getSystemService(UsbManager::class.java) ?: return false
        um.deviceList.values.any { it.vendorId == APPLE_VENDOR_ID }
    }.getOrDefault(false)

    /** Hedefin başlatıcı etkinliğini açar; bulunamazsa / açılamazsa false. */
    fun launch(ctx: Context, target: ProjectionTarget, apps: List<LaunchableApp> = launchableApps(ctx)): Boolean = runCatching {
        val app = ProjectionResolver.resolve(target, apps) ?: return false
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(app.packageName, app.activityName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        ctx.startActivity(intent)
        true
    }.getOrDefault(false)
}
