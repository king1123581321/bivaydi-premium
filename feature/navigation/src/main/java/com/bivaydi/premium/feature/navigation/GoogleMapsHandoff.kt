package com.bivaydi.premium.feature.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * GMS / microG + Google Haritalar kuruluysa rotayı ona devreder; yoksa uygulama kendi
 * Leaflet + OSM + OSRM haritasıyla sıfır hatayla çalışmaya devam eder.
 */
object GoogleMapsHandoff {
    const val MAPS_PACKAGE = "com.google.android.apps.maps"
    const val GMS_PACKAGE = "com.google.android.gms"

    private fun installed(ctx: Context, pkg: String) = runCatching {
        ctx.packageManager.getPackageInfo(pkg, 0); true
    }.getOrDefault(false)

    /** Google Haritalar ve (GMS ya da microG'nin sağladığı) com.google.android.gms varsa true. */
    fun isAvailable(ctx: Context): Boolean = installed(ctx, MAPS_PACKAGE) && installed(ctx, GMS_PACKAGE)

    fun navigate(ctx: Context, req: RouteRequest?): Boolean = runCatching {
        val uri = if (req != null) Uri.parse("google.navigation:q=${req.latitude},${req.longitude}&mode=d")
        else Uri.parse("geo:0,0?q=")
        val i = Intent(Intent.ACTION_VIEW, uri).setPackage(MAPS_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        true
    }.getOrDefault(false)
}
