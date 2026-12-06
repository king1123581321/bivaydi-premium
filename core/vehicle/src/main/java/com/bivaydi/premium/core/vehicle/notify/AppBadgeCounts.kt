package com.bivaydi.premium.core.vehicle.notify

import android.app.Notification
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Rozet hesabı için bir bildirimin yalnız sayısal özeti (içerik okunmaz). */
data class BadgeSource(
    val packageName: String,
    /** Süren (ongoing) ya da temizlenemez bildirim: medya, ön plan hizmeti → rozet sayılmaz. */
    val ongoing: Boolean,
    /** Grup özeti: paketin başka bildirimi varsa ayrıca sayılmaz. */
    val groupSummary: Boolean,
    /** `Notification.number` (uygulamanın kendi bildirdiği okunmamış sayı; 0 = yok). */
    val number: Int,
)

/**
 * Uygulama başına etkin bildirim sayısı (iOS kırmızı rozetleri için). Bildirim dinleyicisi
 * (`NowPlayingListenerService`) yalnız paket adı / bayrak / sayı aktarır; başlık ve metin okunmaz, saklanmaz.
 * Dinleyici bağlı değilse (bildirim erişimi yok) harita boştur → rozet gösterilmez.
 */
object AppBadgeCounts {
    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val counts: StateFlow<Map<String, Int>> = _counts.asStateFlow()

    /** Dinleyiciden: etkin bildirimlerin tamamıyla yeniden sayar. */
    fun publish(active: Array<StatusBarNotification>?) {
        val list = active ?: run { _counts.value = emptyMap(); return }
        _counts.value = count(list.mapNotNull { sbn ->
            val n = sbn.notification ?: return@mapNotNull null
            BadgeSource(
                packageName = sbn.packageName ?: return@mapNotNull null,
                ongoing = sbn.isOngoing || !sbn.isClearable,
                groupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
                number = n.number,
            )
        })
    }

    /** Dinleyici koptu / erişim geri alındı. */
    fun clear() { _counts.value = emptyMap() }

    /**
     * Saf sayım: süren bildirimler hariç; paket başına rozet = max(bildirim adedi, uygulamanın bildirdiği en büyük sayı).
     * Grup özeti yalnız paketin tek bildirimiyse sayılır. 0 olan paketler haritada yer almaz.
     */
    fun count(sources: List<BadgeSource>): Map<String, Int> {
        val out = HashMap<String, Int>()
        sources.filter { !it.ongoing && it.packageName.isNotBlank() }.groupBy { it.packageName }.forEach { (pkg, list) ->
            val items = list.filter { !it.groupSummary }.ifEmpty { list.take(1) }
            val maxNumber = list.maxOf { it.number.coerceAtLeast(0) }
            val badge = maxOf(items.size, maxNumber)
            if (badge > 0) out[pkg] = badge
        }
        return out
    }
}
