package com.bivaydi.premium.core.vehicle.hud

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Kamera tabanlı sürüş asistanının (AR ekranı) son TAHMİNİ: yalnız gösterim içindir, araca komut yoktur.
 * @property gapSeconds Öndeki araca ≈ zaman aralığı (sn); öndeki araç yoksa null.
 * @property laneOffsetFraction Şerit ortasına göre yanal konum (− sol, + sağ; şerit genişliği cinsinden); güvenilir değilse null.
 * @property elapsedRealtimeMs Tahminin `SystemClock.elapsedRealtime()` zamanı.
 * @property leadDistanceM Öndeki araca yumuşatılmış ≈ mesafe (m; tek kamera tahmini); yoksa null.
 * @property ttcSeconds ≈ çarpışma zamanı (sn); yaklaşma yoksa null. Tahminidir.
 * @property collisionAlert Çarpışma UYARISI (deneysel, ayarlardan açılır) şu an etkin mi: Kokpit/HUD kırmızı
 *   vurgu için. Yalnız uyarıdır; araca hiçbir komut gönderilmez.
 */
data class AssistReading(
    val gapSeconds: Float?,
    val laneOffsetFraction: Float?,
    val elapsedRealtimeMs: Long,
    val leadDistanceM: Float? = null,
    val ttcSeconds: Float? = null,
    val collisionAlert: Boolean = false,
)

/**
 * AR ekranındaki görüntü işleme açıkken yayımlanan tahminleri Ekran HUD'una taşır.
 * AR ekranı kapalıysa (kamera çalışmıyorsa) değer null'dır ve HUD "—" gösterir.
 */
object AssistLive {
    /** Bu süreden eski tahmin gösterilmez. */
    const val STALE_MS = 1_500L

    private val _reading = MutableStateFlow<AssistReading?>(null)
    val reading: StateFlow<AssistReading?> = _reading.asStateFlow()

    fun publish(reading: AssistReading?) { _reading.value = reading }

    /** Taze tahmin ya da null (saf; birim test edilir). */
    fun fresh(reading: AssistReading?, nowElapsedMs: Long): AssistReading? =
        reading?.takeIf { nowElapsedMs - it.elapsedRealtimeMs in 0..STALE_MS }
}
