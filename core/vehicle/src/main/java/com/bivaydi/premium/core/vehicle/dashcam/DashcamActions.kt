package com.bivaydi.premium.core.vehicle.dashcam

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Dashcam için uygulama içi eylem API'si: dock düğmesi, widget, otomasyon eylemi ("dashcam başlat/durdur",
 * "işaretle") ve sesli komut buradan çağırır. Yalnız bu uygulamanın kaydını etkiler; araca hiçbir şey gitmez.
 *
 * Kullanım: `DashcamActions.mark("dock")`, `DashcamActions.setRecording(true, "otomasyon")`.
 * İstekleri DashcamCoordinator dinler (uygulama açılışında başlar). Dinleyici yokken gelen istek düşer;
 * [listening] ile denetlenebilir.
 */
object DashcamActions {
    sealed interface Request {
        val source: String
        /** O anki klibi (ve gerekirse öncesini/sonrasını) korur, olay listesine "İşaretlendi" ekler. */
        data class Mark(override val source: String, val note: String = "") : Request
        /** Dashcam ana anahtarı (kayıt modu kuralları yine uygulanır). */
        data class SetRecording(override val source: String, val on: Boolean) : Request
    }

    private val _requests = MutableSharedFlow<Request>(replay = 0, extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val requests: SharedFlow<Request> = _requests.asSharedFlow()

    /** En az bir dinleyici (koordinatör) bağlı mı. */
    val listening: Boolean get() = _requests.subscriptionCount.value > 0

    /** Elle işaretle. [source] günlükte görünür ("dock", "widget", "otomasyon", "ses"). */
    fun mark(source: String, note: String = ""): Boolean = listening && _requests.tryEmit(Request.Mark(source, note))

    fun setRecording(on: Boolean, source: String): Boolean = listening && _requests.tryEmit(Request.SetRecording(source, on))
}
