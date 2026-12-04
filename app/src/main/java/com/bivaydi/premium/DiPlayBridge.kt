package com.bivaydi.premium

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager

/**
 * DiPlay ile birlikte çalışma. CarPlay görüntüsünü (Apple MFi doğrulaması gerektirdiği için)
 * DiPlay alır ve göstergeye o taşır; bu uygulama o sırada göstergeyi boşaltır.
 * Paket adı sabitlenmez: yüklü uygulamalar arasında etiketi "DiPlay" olan bulunur.
 */
object DiPlayBridge {
    private const val APPLE_VENDOR_ID = 0x05AC

    private fun findLaunchIntent(ctx: Context): Intent? {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val match = pm.queryIntentActivities(main, PackageManager.MATCH_ALL).firstOrNull { ri ->
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault("")
            label.contains("DiPlay", ignoreCase = true) || ri.activityInfo.packageName.contains("diplay", ignoreCase = true)
        } ?: return null
        return pm.getLaunchIntentForPackage(match.activityInfo.packageName)
    }

    fun isInstalled(ctx: Context): Boolean = runCatching { findLaunchIntent(ctx) != null }.getOrDefault(false)

    fun launch(ctx: Context): Boolean = runCatching {
        val i = findLaunchIntent(ctx) ?: return false
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    /** Kablolu CarPlay için iPhone USB'ye takılı mı (izin gerektirmez; yalnız aygıt listesi). */
    fun iPhoneOnUsb(ctx: Context): Boolean = runCatching {
        val um = ctx.getSystemService(UsbManager::class.java) ?: return false
        um.deviceList.values.any { it.vendorId == APPLE_VENDOR_ID }
    }.getOrDefault(false)
}
