package com.bivaydi.companion

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.JavascriptInterface

/** "Araç olayları" bildirim kanalı (nöbetçi, şarj bitti). TWA'da Chrome'un push bildirimleri de bu uygulamanın adıyla gelir. */
object Notifications {
    const val CHANNEL = "vehicle_events"
    private var counter = 0

    fun ensureChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, c.getString(R.string.channel_events), NotificationManager.IMPORTANCE_HIGH).apply {
                description = c.getString(R.string.channel_events_desc)
            },
        )
    }

    fun show(c: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(c)
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bivaydi)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        c.getSystemService(NotificationManager::class.java)?.notify(4000 + (counter++ % 50), n)
    }
}

/** WebView kabuğunda PWA'nın çağırabildiği tek köprü: yerel bildirim (yalnız metin, kısaltılmış). */
class WebBridge(private val context: Context) {
    @JavascriptInterface
    fun notify(title: String?, body: String?) {
        Notifications.show(context, title.orEmpty().take(80).ifBlank { "bivaydi" }, body.orEmpty().take(240))
    }
}
