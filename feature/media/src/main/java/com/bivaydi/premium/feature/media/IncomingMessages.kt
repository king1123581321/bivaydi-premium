package com.bivaydi.premium.feature.media

import android.app.Notification
import android.service.notification.StatusBarNotification
import com.bivaydi.premium.core.vehicle.extras.IncomingMessage
import com.bivaydi.premium.core.vehicle.extras.MessageReadPolicy
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Gelen mesaj bildirimleri → seslendirme (varsayılan KAPALI). [enabled] yalnız "Mesajları sesli oku" açık ve
 * Vale modu kapalıyken true yapılır; kapalıyken bildirimler hiç incelenmez. Yalnız [MessageReadPolicy.APPS]
 * paketleri; içerik saklanmaz (tek elemanlı, en yenisi kalan anlık akış).
 */
object IncomingMessages {
    @Volatile var enabled: Boolean = false

    private val _messages = MutableSharedFlow<IncomingMessage>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<IncomingMessage> = _messages.asSharedFlow()

    internal fun onPosted(sbn: StatusBarNotification) {
        if (!enabled) return
        if (sbn.packageName !in MessageReadPolicy.APPS) return
        val n = sbn.notification ?: return
        val ex = n.extras ?: return
        fun cs(key: String) = runCatching { ex.getCharSequence(key)?.toString() }.getOrNull()
        val summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
        _messages.tryEmit(
            IncomingMessage(
                packageName = sbn.packageName,
                title = cs(Notification.EXTRA_TITLE),
                text = cs(Notification.EXTRA_TEXT),
                isGroupSummary = summary,
                ongoing = sbn.isOngoing,
                postTimeMs = sbn.postTime,
            ),
        )
    }
}
