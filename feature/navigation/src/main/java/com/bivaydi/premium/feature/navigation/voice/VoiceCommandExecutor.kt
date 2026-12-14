package com.bivaydi.premium.feature.navigation.voice

import java.util.Locale

/** Kayıtlı yer (Ev/İş): "enlem,boylam" biçiminde saklanır (saf; birim test edilir). */
data class SavedPlace(val latitude: Double, val longitude: Double) {
    fun format(): String = String.format(Locale.US, "%.6f,%.6f", latitude, longitude)

    companion object {
        private val PATTERN = Regex("""^\s*(-?\d{1,3}(?:\.\d+)?)\s*[,; ]\s*(-?\d{1,3}(?:\.\d+)?)\s*$""")

        /** "41.0151,28.9795" / "41.0151 28.9795" / "41.0151; 28.9795". Geçersiz ya da (0,0) → null. */
        fun parse(s: String?): SavedPlace? {
            val m = PATTERN.matchEntire(s ?: return null) ?: return null
            val lat = m.groupValues[1].toDoubleOrNull() ?: return null
            val lon = m.groupValues[2].toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            if (lat == 0.0 && lon == 0.0) return null
            return SavedPlace(lat, lon)
        }
    }
}

/**
 * Komutların uygulama tarafı. Hiçbiri araca yazmaz: medya → Android medya oturumu, rota → uygulamanın
 * kendi navigasyonu, ekranlar → uygulama içi geçiş, klima → yalnız BYD'nin kendi klima ekranını AÇMAK.
 * Tüm yöntemler ana iş parçacığında çağrılır; false = yapılamadı.
 */
interface VoiceActions {
    fun mediaPause(): Boolean
    fun mediaPlay(): Boolean
    fun mediaNext(): Boolean
    fun mediaPrevious(): Boolean
    fun savedPlace(kind: PlaceKind): SavedPlace?
    fun navigateTo(kind: PlaceKind, place: SavedPlace): Boolean
    fun openAr(): Boolean
    fun openMap(): Boolean
    fun openDial(): Boolean
    /** BYD klima uygulamasını yalnız AÇAR (başlatma intent'i varsa); araca komut yok. */
    fun openClimateApp(): Boolean
    fun speak(text: String)

    /**
     * "X'i ara": rehberde arar; tek eşleşmede onaylı arama kartı (geri sayım + İptal), çoğunda seçim listesi açar.
     * Dönüş: (seslendirilecek yanıt, başarılı mı); null = telefon özelliği yok.
     */
    fun callContact(query: String): Pair<String, Boolean>? = null

    /** Telefon ekranını açar ([recents] = Son aramalar sekmesi, [contacts] = Rehber). */
    fun openPhone(recents: Boolean, contacts: Boolean): Boolean = false
}

/** Ekranda kısa geri bildirim + seslendirilen metin. */
data class VoiceFeedback(val heard: String, val reply: String, val ok: Boolean)

/** Komutu eylemlere çevirir ve kullanıcıya sözlü/görsel geri bildirim verir (saf; sahte eylemlerle test edilir). */
class VoiceCommandExecutor(private val actions: VoiceActions) {

    fun execute(heard: String, cmd: VoiceCommand): VoiceFeedback {
        val (reply, ok) = when (cmd) {
            VoiceCommand.MediaPause -> if (actions.mediaPause()) "Müzik durduruldu" to true else NO_MEDIA to false
            VoiceCommand.MediaPlay -> if (actions.mediaPlay()) "Müzik çalıyor" to true else NO_MEDIA to false
            VoiceCommand.MediaNext -> if (actions.mediaNext()) "Sonraki parça" to true else NO_MEDIA to false
            VoiceCommand.MediaPrevious -> if (actions.mediaPrevious()) "Önceki parça" to true else NO_MEDIA to false
            is VoiceCommand.Navigate -> {
                val p = actions.savedPlace(cmd.place)
                when {
                    p == null -> "${cmd.place.label} adresi kayıtlı değil. Ayarlar'dan ekleyin." to false
                    actions.navigateTo(cmd.place, p) -> "${cmd.place.dative} rota hesaplanıyor" to true
                    else -> "Rota başlatılamadı" to false
                }
            }
            VoiceCommand.OpenAr -> if (actions.openAr()) "AR açılıyor" to true else "AR şu an açılamıyor" to false
            VoiceCommand.OpenMap -> if (actions.openMap()) "Harita açılıyor" to true else "Harita şu an açılamıyor" to false
            VoiceCommand.OpenDial -> if (actions.openDial()) "Kadran açılıyor" to true else "Kadran şu an açılamıyor" to false
            is VoiceCommand.Climate -> {
                // Araca yazma YOK (CLAUDE.md). Yalnız sözlü yönlendirme + varsa BYD klima ekranını açmak.
                actions.openClimateApp()
                CLIMATE_REPLY to true
            }
            is VoiceCommand.Call -> actions.callContact(cmd.query) ?: (NO_PHONE to false)
            VoiceCommand.RecentCalls -> if (actions.openPhone(recents = true, contacts = false)) "Son aramalar" to true else NO_PHONE to false
            is VoiceCommand.OpenPhone -> if (actions.openPhone(recents = false, contacts = cmd.contacts)) {
                (if (cmd.contacts) "Rehber açılıyor" else "Telefon açılıyor") to true
            } else NO_PHONE to false
            is VoiceCommand.Unknown -> "Anlayamadım" to false
        }
        actions.speak(reply)
        return VoiceFeedback(heard, reply, ok)
    }

    companion object {
        const val CLIMATE_REPLY = "Klimayı araç kendi ekranından ayarlayın"
        const val NO_MEDIA = "Çalan medya bulunamadı"
        const val NO_PHONE = "Telefon şu an kullanılamıyor"
    }
}
