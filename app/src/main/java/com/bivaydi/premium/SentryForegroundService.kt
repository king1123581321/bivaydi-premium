package com.bivaydi.premium

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ekran kapalıyken de ivmeölçer darbe izlemesini sürdüren ön plan servisi.
 * Android 14+ için `specialUse` türü bildirilir; DiLink (Android 12) bu türü zorunlu tutmaz.
 */
class SentryForegroundService : LifecycleService() {

    companion object {
        private const val CHANNEL = "sentry"
        private const val ID_RUNNING = 1001
        private const val ID_IMPACT = 1002

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, SentryForegroundService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SentryForegroundService::class.java))
        }
    }

    private val container get() = (application as BivaydiApp).container

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.sentry_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val notification = build(getString(R.string.sentry_running), ongoing = true)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_RUNNING, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID_RUNNING, notification)
        }
        if (!container.sentry.armed.value) container.sentry.arm()

        lifecycleScope.launch {
            container.sentry.detector.events.collect { e ->
                val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(e.wallClockMs))
                runCatching {
                    nm.notify(ID_IMPACT, build("${getString(R.string.sentry_impact)} · $ts · %.2f m/s²".format(e.magnitude), ongoing = false))
                }
            }
        }
    }

    override fun onDestroy() {
        container.sentry.disarm()
        super.onDestroy()
    }

    private fun build(text: String, ongoing: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(ongoing)
            .setContentIntent(open)
            .build()
    }
}
