package com.bivaydi.premium.feature.media.iptv

/**
 * Ölü kanal kaydı: açılamayan kanal [TTL_MS] (24 sa) boyunca otomatik seçimde atlanır. Değişmez; saf Kotlin.
 * Kullanıcı ölü bir kanala elle dokunursa yine denenir (işaret yalnız otomatik geçişi etkiler).
 */
data class DeadChannels(val until: Map<String, Long> = emptyMap()) {
    fun isDead(id: String, nowMs: Long): Boolean = (until[id] ?: 0L) > nowMs
    fun mark(id: String, nowMs: Long): DeadChannels = DeadChannels(until + (id to nowMs + TTL_MS))
    fun clear(id: String): DeadChannels = if (id in until) DeadChannels(until - id) else this
    /** Süresi dolanları atar (kalıcı kayıt küçük kalsın). */
    fun pruned(nowMs: Long): DeadChannels = DeadChannels(until.filterValues { it > nowMs })

    companion object {
        const val TTL_MS = 24L * 60 * 60 * 1000
    }
}

/** Kanal seçimi (sıfır kurulum + önceki/sonraki). Saf; birim test edilir. */
object ChannelPicker {

    /**
     * İlk açılış kanalı: son izlenen (hâlâ listede ve ölü değilse) → tercihli ulusal sıra (TRT 1, ATV, …) →
     * ilk Ulusal → ilk ölü olmayan → (hepsi ölüyse) listenin ilki. Liste boşsa null.
     */
    fun initial(channels: List<IptvChannel>, lastId: String?, dead: DeadChannels, nowMs: Long): IptvChannel? {
        if (channels.isEmpty()) return null
        val alive = channels.filter { !dead.isDead(it.id, nowMs) }
        lastId?.let { id -> alive.firstOrNull { it.id == id }?.let { return it } }
        for (pref in IptvCatalog.PREFERRED_ORDER) alive.firstOrNull { it.id == pref }?.let { return it }
        alive.firstOrNull { it.category == IptvCategory.ULUSAL }?.let { return it }
        return alive.firstOrNull() ?: channels.first()
    }

    /**
     * [currentId]'den [step] (+1 sonraki, −1 önceki) yönünde, çevrimsel, ölü olmayan ve [skip] içinde olmayan ilk kanal.
     * [currentId] listede yoksa baştan (ya da sondan) başlar. Uygun kanal yoksa null.
     */
    fun neighbor(
        channels: List<IptvChannel>, currentId: String?, step: Int, dead: DeadChannels, nowMs: Long,
        skip: Set<String> = emptySet(), includeDead: Boolean = false,
    ): IptvChannel? {
        if (channels.isEmpty()) return null
        val dir = if (step < 0) -1 else 1
        val n = channels.size
        val start = channels.indexOfFirst { it.id == currentId }
        var i = if (start < 0) (if (dir > 0) -1 else n) else start
        repeat(n) {
            i = ((i + dir) % n + n) % n
            val c = channels[i]
            if (c.id != currentId && c.id !in skip && (includeDead || !dead.isDead(c.id, nowMs))) return c
        }
        return null
    }
}

/** Oynatıcı hatasının sınıfı (Media3 hata kodlarından [IptvPlayerController] eşler). */
enum class StreamErrorKind {
    /** Canlı pencerenin gerisinde kalındı → varsayılan konuma atla + yeniden hazırla. */
    BEHIND_LIVE_WINDOW,
    /** Geçici ağ hatası (zaman aşımı, bağlantı) → artan beklemeyle yeniden dene. */
    NETWORK,
    /** Kalıcı adres hatası (HTTP 4xx/5xx, biçim, çözücü) → doğrudan sonraki adres. */
    FATAL,
    /** 10 sn içinde ilk kare / ses gelmedi → adres ölü sayılır. */
    PROBE_TIMEOUT,
}

/** Hata sonrası yapılacak iş. */
sealed interface FailoverAction {
    data object Reload : FailoverAction
    data class Retry(val delayMs: Long) : FailoverAction
    data class NextUrl(val index: Int) : FailoverAction
    /** Kanalın tüm adresleri tükendi → kanal 24 sa ölü, sıradaki çalışan kanal. */
    data object NextChannel : FailoverAction
    /** Cihaz çevrimdışı → kanalı ölü işaretleme, ağ gelince aynı adresi yeniden dene. */
    data object WaitForNetwork : FailoverAction
}

/**
 * Yeniden bağlanma kuralı: canlı pencere → yeniden yükle; ağ hatası → 2/4/8 sn beklemeyle en çok 3 deneme,
 * sonra aynı kanalın sıradaki adresi, adresler bitince sıradaki kanal. Çevrimdışıyken hiçbir şey ölü sayılmaz.
 */
class FailoverPolicy(val backoffMs: List<Long> = listOf(2_000L, 4_000L, 8_000L)) {
    /**
     * @param retriesSoFar bu adreste yapılmış yeniden deneme sayısı
     * @param urlIndex şu anki adresin sırası, [urlCount] kanalın adres sayısı
     */
    fun decide(kind: StreamErrorKind, retriesSoFar: Int, urlIndex: Int, urlCount: Int, online: Boolean): FailoverAction {
        if (kind == StreamErrorKind.BEHIND_LIVE_WINDOW) return FailoverAction.Reload
        if (!online) return FailoverAction.WaitForNetwork
        if (kind == StreamErrorKind.NETWORK && retriesSoFar < backoffMs.size) return FailoverAction.Retry(backoffMs[retriesSoFar])
        return if (urlIndex + 1 < urlCount) FailoverAction.NextUrl(urlIndex + 1) else FailoverAction.NextChannel
    }
}

/** Akış türü: dosya uzantısı bilinen düz akışlar (ts/mp4/mp3…) progresif, geri kalanı (uzantısız dahil) HLS sayılır. */
object IptvStreamKind {
    private val PROGRESSIVE_EXT = setOf("mp4", "m4v", "ts", "mp3", "aac", "m4a", "flv", "webm", "mkv", "ogg", "opus")

    fun isProgressive(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        return path.substringAfterLast('.', "").lowercase() in PROGRESSIVE_EXT
    }
}
