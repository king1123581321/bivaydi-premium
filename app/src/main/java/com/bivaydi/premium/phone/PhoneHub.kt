package com.bivaydi.premium.phone

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Telefon ekranının sekmeleri. */
enum class PhoneTab(val title: String) {
    FAVORITES("Favoriler"),
    RECENTS("Son aramalar"),
    CONTACTS("Rehber"),
    KEYPAD("Tuş takımı"),
}

/** Rehberin nereden okunduğu (ekrandaki dürüst açıklama için). */
enum class PhonebookSource { SYSTEM, BYD_PROVIDER, NONE }

data class PhoneData(
    val contacts: List<PhoneContact> = emptyList(),
    val calls: List<CallEntry> = emptyList(),
    val source: PhonebookSource = PhonebookSource.NONE,
    val contactsPermission: Boolean = false,
    val callLogPermission: Boolean = false,
    val loaded: Boolean = false,
)

/** Telefon katmanları: onaylı sesli arama, seçim listesi, süren arama kartı. */
sealed interface PhoneOverlay {
    /** Sesli "X'i ara" tek eşleşme: [seconds] sn geri sayım, sonra arar; İptal ile vazgeçilir. */
    data class Confirm(val option: CallOption, val seconds: Int = CONFIRM_SECONDS) : PhoneOverlay
    data class Choose(val query: String, val options: List<CallOption>) : PhoneOverlay
    /** Arama başlatıldı: [dialer] = yalnız numara çevirici açıldı (CALL_PHONE izni yok / doğrudan arama olmadı). */
    data class Active(val option: CallOption, val startedMs: Long, val dialer: Boolean) : PhoneOverlay

    companion object { const val CONFIRM_SECONDS = 3 }
}

/**
 * Telefon durumunun tek sahibi (süreç ömrü). Rehber/arama kaydı önbelleği, sekme isteği (sesli "son aramalar") ve
 * katmanlar. Araca komut yok; arama Android Telecom'a (ACTION_CALL/ACTION_DIAL) bırakılır.
 */
object PhoneHub {
    private val _data = MutableStateFlow(PhoneData())
    val data: StateFlow<PhoneData> = _data.asStateFlow()

    private val _overlay = MutableStateFlow<PhoneOverlay?>(null)
    val overlay: StateFlow<PhoneOverlay?> = _overlay.asStateFlow()

    /** Telefon ekranı açılınca tüketilir (sesli "son aramalar" / "rehberi aç", Arşiv kutucukları). */
    val tabRequest = MutableStateFlow<PhoneTab?>(null)

    private fun load(ctx: Context): PhoneData {
        val app = ctx.applicationContext
        val system = PhoneRepository.loadSystemContacts(app)
        val (contacts, source) = when {
            system.isNotEmpty() -> system to PhonebookSource.SYSTEM
            else -> PhoneRepository.loadBydProviderContacts(app).let { byd ->
                if (byd.isNotEmpty()) byd to PhonebookSource.BYD_PROVIDER else emptyList<PhoneContact>() to PhonebookSource.NONE
            }
        }
        return PhoneData(
            contacts = contacts,
            calls = PhoneRepository.loadCalls(app),
            source = source,
            contactsPermission = PhoneRepository.canReadContacts(app),
            callLogPermission = PhoneRepository.canReadCallLog(app),
            loaded = true,
        )
    }

    suspend fun refresh(ctx: Context) {
        val d = withContext(Dispatchers.IO) { load(ctx) }
        _data.value = d
    }

    /**
     * Sesli "X'i ara" (ana iş parçacığı; VoiceActions). Önbellek yoksa rehber bir kez eşzamanlı okunur.
     * Dönüş: (seslendirilecek yanıt, başarılı mı).
     */
    fun voiceCall(ctx: Context, query: String): Pair<String, Boolean> {
        val d = _data.value.takeIf { it.loaded && it.contacts.isNotEmpty() } ?: load(ctx).also { _data.value = it }
        val r = VoiceCallResolver.resolve(d.contacts, query)
        if (r is VoiceCallResolution.NotFound && d.contacts.isEmpty()) {
            return if (!d.contactsPermission) "Rehber izni yok. Telefon ekranından izin verin." to false
            else "Rehber bu ekrana aktarılmamış. Aracın telefon uygulamasını kullanın." to false
        }
        return when (r) {
            is VoiceCallResolution.Single -> {
                _overlay.value = PhoneOverlay.Confirm(r.option)
                "${r.option.name ?: PhoneText.formatNumber(r.option.number.number)} aranıyor" to true
            }
            is VoiceCallResolution.Choose -> {
                _overlay.value = PhoneOverlay.Choose(r.query, r.options)
                "${r.options.size} sonuç bulundu, birini seçin" to true
            }
            is VoiceCallResolution.NotFound -> "Rehberde ${r.query} bulunamadı" to false
        }
    }

    /** Arar ve "arama başlatıldı" kartını açar. Başarısızsa false (kart açılmaz). */
    fun place(ctx: Context, option: CallOption, nowMs: Long = System.currentTimeMillis()): Boolean {
        val result = PhoneRepository.call(ctx, option.number.number)
        _overlay.value = when (result) {
            PhoneRepository.DialResult.FAILED -> null
            PhoneRepository.DialResult.CALLING -> PhoneOverlay.Active(option, nowMs, dialer = false)
            PhoneRepository.DialResult.DIALER -> PhoneOverlay.Active(option, nowMs, dialer = true)
        }
        return result != PhoneRepository.DialResult.FAILED
    }

    fun dismiss() { _overlay.value = null }
}
