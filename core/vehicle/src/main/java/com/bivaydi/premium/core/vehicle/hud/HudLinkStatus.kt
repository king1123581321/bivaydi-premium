package com.bivaydi.premium.core.vehicle.hud

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Aracın HUD'una gönder (deneysel)" yayınının görünür durumu. Yalnız bilgi: yeni paket türü ya da alıcı EKLEMEZ;
 * gönderimi yine [HudBroadcaster] yapar (yalnız ok/mesafe/sokak, yalnız `com.byd.clusterdebug`).
 */
sealed interface HudLinkState {
    /** Ayar kapalı (varsayılan). */
    data object Off : HudLinkState
    /** Açık ama ne kendi rotamız ne de taze CarPlay yönlendirmesi var → gönderilecek bir şey yok. */
    data object NoRoute : HudLinkState
    /** Açık, talimat paketleri gönderiliyor. */
    data object Sending : HudLinkState
    /** `com.byd.clusterdebug` bu araçta kurulu değil (ya da görünmüyor). */
    data object ReceiverMissing : HudLinkState
    /** Talimat HUD paketine çevrilemedi (ör. mesafe aralık dışı). */
    data object Unencodable : HudLinkState
    data class Failed(val message: String) : HudLinkState
}

/** Alıcının PackageManager'daki durumu (yalnız sorgu). */
enum class HudReceiverStatus {
    OK,
    PACKAGE_MISSING,
    /** Paket var, `BroadcastReceiverCAN` sınıfı yok (yazılım farklı). */
    RECEIVER_MISSING,
    /** Alıcı dışa açık değil: başka uygulamaların yayınını almaz. */
    NOT_EXPORTED,
    /** Alıcı bizde olmayan bir izin istiyor: yayın sessizce düşer. */
    PERMISSION_REQUIRED,
    DISABLED,
}

data class HudReceiverCheck(val status: HudReceiverStatus, val permission: String? = null)

object HudLinkStatus {
    private val _state = MutableStateFlow<HudLinkState>(HudLinkState.Off)
    /** HUD döngüsünün (uygulama kökü) her saniye yazdığı son durum. */
    val state: StateFlow<HudLinkState> = _state.asStateFlow()

    fun publish(s: HudLinkState) { _state.value = s }

    /** Saf eşleme (birim testli). [result]: bu turdaki gönderim sonucu; gönderim yapılmadıysa null. */
    fun from(
        enabled: Boolean,
        receiverInstalled: Boolean,
        hasInstruction: Boolean,
        result: HudBroadcaster.SendResult?,
    ): HudLinkState = when {
        !enabled -> HudLinkState.Off
        !receiverInstalled || result is HudBroadcaster.SendResult.ReceiverMissing -> HudLinkState.ReceiverMissing
        !hasInstruction -> HudLinkState.NoRoute
        result is HudBroadcaster.SendResult.Failed -> HudLinkState.Failed(result.message)
        result is HudBroadcaster.SendResult.NotConfigured -> HudLinkState.Unencodable
        else -> HudLinkState.Sending
    }

    fun text(s: HudLinkState): String = when (s) {
        HudLinkState.Off -> "Kapalı"
        HudLinkState.NoRoute -> "Açık · rota yok, gönderilecek bir şey yok"
        HudLinkState.Sending -> "Açık · gönderiliyor (ok/mesafe/sokak)"
        HudLinkState.ReceiverMissing -> "Alıcı bulunamadı: ${HudBroadcaster.TARGET_PACKAGE}"
        HudLinkState.Unencodable -> "Açık · talimat HUD biçimine çevrilemedi"
        is HudLinkState.Failed -> "Açık · gönderilemedi: ${s.message}"
    }

    fun receiverText(c: HudReceiverCheck): String = when (c.status) {
        HudReceiverStatus.OK -> "Alıcı kurulu: ${HudBroadcaster.TARGET_PACKAGE}"
        HudReceiverStatus.PACKAGE_MISSING -> "Alıcı bulunamadı: ${HudBroadcaster.TARGET_PACKAGE}"
        HudReceiverStatus.RECEIVER_MISSING -> "${HudBroadcaster.TARGET_PACKAGE} kurulu ama alıcı sınıfı yok (yazılım farklı)"
        HudReceiverStatus.NOT_EXPORTED -> "Alıcı dışa kapalı: araç yayını kabul etmeyebilir"
        HudReceiverStatus.PERMISSION_REQUIRED -> "Alıcı izin istiyor (${c.permission ?: "?"}): yayın düşebilir"
        HudReceiverStatus.DISABLED -> "Alıcı devre dışı"
    }
}
