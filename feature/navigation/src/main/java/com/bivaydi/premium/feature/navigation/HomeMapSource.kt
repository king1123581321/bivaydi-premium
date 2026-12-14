package com.bivaydi.premium.feature.navigation

/**
 * Ana ekran harita alanının kaynağı (Stüdyo harita kartı, Widget harita widget'ı, Klasik/Izgara/Bölünmüş harita alanı,
 * Kokpit harita yuvası). Kalıcı değer [id] (AppSettings.homeMapSource). Gösterge (aracın ekranı) bu ayardan etkilenmez.
 */
enum class HomeMapSource(val id: String, val title: String) {
    /** DiPlay CarPlay haritasını akıtıyorsa DiPlay, yoksa bivaydi haritası (varsayılan). */
    AUTO("auto", "Otomatik"),
    BIVAYDI("bivaydi", "bivaydi haritası"),
    /** Her zaman DiPlay; akmıyorsa "DiPlay'i aç" kartı. */
    DIPLAY("diplay", "DiPlay (CarPlay)");

    companion object {
        val DEFAULT = AUTO
        fun parse(id: String?): HomeMapSource = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** DiPlay kartının neden gösterildiği (kart metni buna göre). */
enum class DiPlayCardReason {
    /** DiPlay kurulu değil / gömülü harita servisi yok / Android 11 altı. */
    NOT_AVAILABLE,
    /** DiPlay bağlı ama CarPlay haritası akmıyor (iPhone bağlı değil ya da paylaşım kapalı). */
    NOT_STREAMING,
    /** Tek yüzey kuralı: canlı DiPlay haritası ana ekranda başka bir alanda gösteriliyor. */
    IN_USE_ELSEWHERE,
}

/** Harita alanında ne çizilir. */
enum class HomeMapShown { OWN_MAP, DIPLAY, CARD }

/**
 * @param attachEmbed DiPlay çözücüsü bağlı tutulsun mu (akış başlayınca canlıya geçmek için; görünmez bekler).
 * @param reason yalnız [HomeMapShown.CARD] için.
 */
data class HomeMapDecision(val shown: HomeMapShown, val attachEmbed: Boolean, val reason: DiPlayCardReason? = null)

/**
 * Saf karar (birim test edilir). Tek yüzey kuralı: ana ekranda aynı anda yalnız BİR alan DiPlay yüzeyini tutar
 * ([holdsSurface]); diğer alan kart gösterir (Otomatik'te DiPlay başka yerde akmıyorsa kendi haritamız).
 */
object HomeMapPolicy {
    fun decide(
        source: HomeMapSource,
        diPlayAvailable: Boolean,
        holdsSurface: Boolean,
        streaming: Boolean,
        streamingElsewhere: Boolean,
    ): HomeMapDecision = when {
        source == HomeMapSource.BIVAYDI -> HomeMapDecision(HomeMapShown.OWN_MAP, attachEmbed = false)
        !diPlayAvailable -> if (source == HomeMapSource.AUTO) {
            HomeMapDecision(HomeMapShown.OWN_MAP, attachEmbed = false)
        } else HomeMapDecision(HomeMapShown.CARD, attachEmbed = false, reason = DiPlayCardReason.NOT_AVAILABLE)
        !holdsSurface -> when {
            streamingElsewhere -> HomeMapDecision(HomeMapShown.CARD, attachEmbed = false, reason = DiPlayCardReason.IN_USE_ELSEWHERE)
            source == HomeMapSource.AUTO -> HomeMapDecision(HomeMapShown.OWN_MAP, attachEmbed = false)
            else -> HomeMapDecision(HomeMapShown.CARD, attachEmbed = false, reason = DiPlayCardReason.NOT_STREAMING)
        }
        streaming -> HomeMapDecision(HomeMapShown.DIPLAY, attachEmbed = true)
        source == HomeMapSource.AUTO -> HomeMapDecision(HomeMapShown.OWN_MAP, attachEmbed = true)
        else -> HomeMapDecision(HomeMapShown.CARD, attachEmbed = true, reason = DiPlayCardReason.NOT_STREAMING)
    }

    /** Kaynak gerçekten DiPlay yüzeyi ister mi (istemiyorsa tek yüzey payı alınmaz, başka alanı engellemez). */
    fun wantsSurface(source: HomeMapSource, diPlayAvailable: Boolean): Boolean =
        source != HomeMapSource.BIVAYDI && diPlayAvailable
}

/**
 * Tek DiPlay yüzeyi payı (ana ekran): en yüksek öncelikli istek sahibidir, eşitlikte ilk gelen. "DiPlay" seçili alan
 * ([priorityOf] 2) "Otomatik" alandan (1) önce gelir. Kuyruk dışarıdan verilir (uygulamada anlık durum listesi).
 */
class SurfaceLease(private val queue: MutableList<Pair<Any, Int>> = mutableListOf()) {
    fun request(token: Any, priority: Int) { if (queue.none { it.first === token }) queue.add(token to priority) }

    fun release(token: Any) { queue.removeAll { it.first === token } }

    fun owner(): Any? = queue.maxByOrNull { it.second }?.first

    /** Sahibi mi; sırada kimse yoksa (ilk çizim, kayıt bir kare sonra) evet. */
    fun holds(token: Any): Boolean {
        val o = owner() ?: return true
        return o === token
    }

    companion object {
        fun priorityOf(source: HomeMapSource): Int = when (source) {
            HomeMapSource.DIPLAY -> 2
            HomeMapSource.AUTO -> 1
            HomeMapSource.BIVAYDI -> 0
        }
    }
}
