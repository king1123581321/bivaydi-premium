package com.bivaydi.premium.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import com.bivaydi.premium.MainActivity
import com.bivaydi.premium.R
import com.bivaydi.premium.core.vehicle.home.HomeRedirectPolicy

/**
 * Ana ekran tuşu yönlendirmesi: hafif ön plan servisi. Her [HomeRedirectPolicy.POLL_MS] ms'de kısa bir pencere için
 * `UsageStatsManager.queryEvents` okur; sistem başlatıcısı öne gelince (ve [HomeRedirectPolicy] izin verirse)
 * bivaydi'yi öne getirir.
 *
 * targetSdk 31 (DiLink 5.0 / Android 12): ön plan servis türü ve `FOREGROUND_SERVICE_*` izinleri gerekmez;
 * POST_NOTIFICATIONS da gerekmez. Bildirim kanalı en düşük önemdedir (ses/rozet yok).
 */
class HomeRedirectService : Service() {

    companion object {
        private const val CHANNEL = "home_redirect"
        private const val NOTIFICATION_ID = 1101
        /** İzin/anahtar denetimi her N turda bir (≈ 4 sn). */
        private const val CHECK_EVERY = 10
        /** Başlatıcı listesi yenileme aralığı. */
        private const val LAUNCHER_REFRESH_MS = 60_000L

        @Volatile var running: Boolean = false
            private set

        /** [HomeRedirect.noteOpeningSystemHome] → servis iş parçacığı tüketir. 0 = istek yok. */
        @Volatile internal var selfLaunchRequestMs: Long = 0L
    }

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var policy: HomeRedirectPolicy? = null
    private var launchers: Set<String> = emptySet()
    private var launchersAtMs = 0L
    private var lastQueryEndMs = 0L
    private var ticks = 0
    private val event = UsageEvents.Event()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        startForeground(NOTIFICATION_ID, buildNotification())
        val t = HandlerThread("home-redirect").also { it.start() }
        thread = t
        handler = Handler(t.looper).also { it.post(tick) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService her çağrıldığında yeniden ön plana alınmalı (aksi hâlde sistem ANR sayar).
        startForeground(NOTIFICATION_ID, buildNotification())
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        handler = null
        thread = null
        super.onDestroy()
    }

    private val tick = object : Runnable {
        override fun run() {
            val ctx = this@HomeRedirectService
            if (ticks++ % CHECK_EVERY == 0 && !HomeRedirect.shouldRun(ctx)) {
                stopSelf()
                return
            }
            runCatching { poll() }
            handler?.postDelayed(this, HomeRedirectPolicy.POLL_MS)
        }
    }

    private fun currentPolicy(now: Long): HomeRedirectPolicy? {
        // İlk turda ve sonra en çok dakikada bir (bulunamadıysa da her turda yeniden denenmez).
        if (launchersAtMs == 0L || now - launchersAtMs > LAUNCHER_REFRESH_MS || HomeRedirect.consumeRescan()) {
            launchersAtMs = now
            var fresh = HomeRedirect.systemLaunchers(this)
            // Paket görünürlüğü yüzünden bulunamadıysa: yerel ADB ile salt okunur sorgu (bu iş parçacığında engeller).
            if (fresh.isEmpty()) runCatching { HomeRedirect.detectViaShell(this) }.getOrNull()?.let { fresh = setOf(it) }
            // Başlatıcı değişmediyse durum (kaçış, son yönlendirme) korunur.
            if (policy == null || fresh != launchers) {
                launchers = fresh
                policy = if (fresh.isEmpty()) null else HomeRedirectPolicy(ownPackage = packageName, launcherPackages = fresh)
            }
        }
        return policy
    }

    private fun poll() {
        val now = System.currentTimeMillis()
        val p = currentPolicy(now) ?: return
        val self = selfLaunchRequestMs
        if (self != 0L) {
            p.noteSelfLaunchedLauncher(self)
            selfLaunchRequestMs = 0L
        }
        val usm = getSystemService(UsageStatsManager::class.java) ?: return
        val floor = now - HomeRedirectPolicy.STALE_MS
        val begin = if (lastQueryEndMs == 0L) floor else maxOf(lastQueryEndMs - HomeRedirectPolicy.QUERY_OVERLAP_MS, floor)
        val events = usm.queryEvents(begin, now) ?: return
        lastQueryEndMs = now
        var redirect = false
        while (events.hasNextEvent()) {
            if (!events.getNextEvent(event)) break
            // ACTIVITY_RESUMED (API 29) == eski MOVE_TO_FOREGROUND (1).
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            val pkg = event.packageName ?: continue
            if (p.onForeground(HomeRedirectPolicy.Event(event.timeStamp, pkg, event.className), now)) redirect = true
        }
        // Aynı partide başlatıcıdan sonra başka bir uygulama öne geldiyse bırak.
        if (redirect && p.homeInFront) HomeRedirect.openApp(this)
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        runCatching {
            if (nm?.getNotificationChannel(CHANNEL) == null) {
                nm?.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Ana ekran tuşu", NotificationManager.IMPORTANCE_MIN).apply {
                        setShowBadge(false)
                        setSound(null, null)
                        enableVibration(false)
                    },
                )
            }
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Ana ekran tuşu bivaydi'yi açar")
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .build()
    }
}
