package com.bivaydi.premium.dashcam

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.bivaydi.premium.MainActivity
import com.bivaydi.premium.R
import com.bivaydi.premium.carlink.CarLinkManager
import com.bivaydi.premium.carlink.CarLinkPaths
import com.bivaydi.premium.core.vehicle.dashcam.DashEvent
import com.bivaydi.premium.core.vehicle.dashcam.SentryNotifier
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Nöbetçi olay bildirimi:
 *  - araç ekranında sistem bildirimi (ekrandaki büyük uyarıyı DashcamCoordinator.alert çizer),
 *  - CarLink AÇIKSA ve ayar izin veriyorsa telefona: `car/<cihaz>/sentry/<zaman>_<etiket>.json` (yalnız olay meta verisi)
 *    + aynı adla küçük JPEG (≤ 480 px). Kimlik anahtarı/konum/kayıt dosyası gönderilmez; CarLink kapalıyken hiçbir şey
 *    kuyruğa girmez (enqueueFile false döner).
 */
class SentryEventNotifier(
    private val context: Context,
    private val carLink: () -> CarLinkManager?,
    /** Telefon uygulaması: yalnız kısa olay metni sunucu üzerinden (Web Push); görüntü telefondan P2P istenir. */
    private val phoneLink: () -> com.bivaydi.premium.link.PhoneLinkManager? = { null },
) : SentryNotifier {
    private val nm = context.getSystemService(NotificationManager::class.java)

    init {
        runCatching {
            nm?.createNotificationChannel(NotificationChannel(CHANNEL, "Nöbetçi olayları", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    override fun onEvent(event: DashEvent, smallJpeg: ByteArray?, notifyPhone: Boolean) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(event.timeMs))
        val labels = event.labels.joinToString(" · ") { it.label }.ifEmpty { event.kind.label }
        runCatching {
            val open = PendingIntent.getActivity(
                context, 7, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            nm?.notify(
                ID_BASE + (event.timeMs % 1000).toInt(),
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Nöbetçi: $labels")
                    .setContentText("$time · kamera ${event.cameraId ?: "?"} · klip korundu")
                    .setAutoCancel(true)
                    .setContentIntent(open)
                    .build(),
            )
        }
        if (!notifyPhone) return
        runCatching { phoneLink()?.onSentryEvent(event) }
        val link = carLink() ?: return
        if (!link.state.value.enabled) return
        val base = "${CarLinkPaths.root(link.deviceId)}/sentry/${CarLinkPaths.stamp(event.timeMs)}_${CarLinkPaths.sanitize(event.labels.firstOrNull()?.key ?: event.kind.key)}"
        val jpegPath = smallJpeg?.takeIf { it.size <= MAX_JPEG }?.let { "$base.jpg" }
        val meta = JSONObject()
            .put("schema", 1)
            .put("type", "sentry_event")
            .put("kind", event.kind.key)
            .put("time", CarLinkPaths.stamp(event.timeMs))
            .put("labels", JSONArray(event.labels.map { it.key }))
            .put("camera", event.cameraId ?: JSONObject.NULL)
            .put("score", event.score?.toDouble() ?: JSONObject.NULL)
            .put("clipsProtected", event.clipIds.size)
            .put("image", jpegPath ?: JSONObject.NULL)
        if (jpegPath != null) link.enqueueFile(jpegPath, smallJpeg, "sentry image")
        link.enqueueFile("$base.json", meta.toString(2).toByteArray(Charsets.UTF_8), "sentry event")
    }

    companion object {
        private const val CHANNEL = "sentry_events"
        private const val ID_BASE = 3000
        private const val MAX_JPEG = 150 * 1024
    }
}
