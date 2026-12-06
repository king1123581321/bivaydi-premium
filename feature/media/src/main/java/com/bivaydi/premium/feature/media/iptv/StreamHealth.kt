package com.bivaydi.premium.feature.media.iptv

/**
 * Kanal sağlığı (saf Kotlin; Android bağımlılığı yok, birim test edilir).
 *
 * Her akış adresi için son bilinen durum tutulur: arka plan denetçisi ([ChannelProber]) ve oynatıcı (ilk kare geldi →
 * OK, adres açılamadı → DEAD) yazar. Kanal durumu adreslerinden çıkar: bir adres OK → kanal OK; tüm adresler DEAD →
 * kanal DEAD; diğer her durum UNKNOWN. Varsayılan listede DEAD kanallar gizlenir ("Çalışmayanları göster" kapalıyken).
 */
enum class ProbeStatus { OK, DEAD, UNKNOWN }

/** Durumu kim yazdı: arka plan denetimi mi, gerçek oynatma mı (oynatma daha güvenilirdir). */
enum class HealthSource { PROBE, PLAYBACK }

data class HealthRecord(val status: ProbeStatus, val checkedAtMs: Long, val source: HealthSource = HealthSource.PROBE)

/** Adres → son durum + son tam denetim zamanı. Değişmez. */
data class StreamHealthBook(
    val records: Map<String, HealthRecord> = emptyMap(),
    /** Son tamamlanmış tam denetimin zamanı (0 = hiç yapılmadı). */
    val lastFullProbeMs: Long = 0L,
) {
    fun statusOf(url: String): ProbeStatus = records[url]?.status ?: ProbeStatus.UNKNOWN

    /**
     * Yeni sonucu yazar. Kurallar:
     * - Denetim sonucu, [PLAYBACK_TRUST_MS] içinde oynatmayla doğrulanmış OK'u bozamaz (oynatıcı daha güvenilir).
     * - UNKNOWN (ör. HTTP 429) önceki kesin sonucu silmez; kayıt yoksa zamanıyla yazılır (bir sonraki tam denetime dek
     *   yeniden denenmez).
     */
    fun record(url: String, status: ProbeStatus, nowMs: Long, source: HealthSource = HealthSource.PROBE): StreamHealthBook {
        val prev = records[url]
        if (source == HealthSource.PROBE && prev != null && prev.source == HealthSource.PLAYBACK &&
            prev.status == ProbeStatus.OK && status != ProbeStatus.OK && nowMs - prev.checkedAtMs in 0 until PLAYBACK_TRUST_MS
        ) return this
        if (status == ProbeStatus.UNKNOWN && prev != null && prev.status != ProbeStatus.UNKNOWN) return this
        val next = HealthRecord(status, nowMs, source)
        if (prev == next) return this
        return copy(records = records + (url to next))
    }

    fun withFullProbe(nowMs: Long): StreamHealthBook = copy(lastFullProbeMs = nowMs)

    /** Listede artık olmayan adreslerin kaydını atar (kalıcı dosya küçük kalsın). */
    fun retainOnly(urls: Set<String>): StreamHealthBook =
        if (records.keys.all { it in urls }) this else copy(records = records.filterKeys { it in urls })

    /** Kanal durumu: bir adres OK → OK; adreslerin tümü DEAD → DEAD; aksi UNKNOWN. */
    fun channelStatus(channel: IptvChannel): ProbeStatus {
        if (channel.streams.isEmpty()) return ProbeStatus.UNKNOWN
        var allDead = true
        for (s in channel.streams) {
            when (statusOf(s.url)) {
                ProbeStatus.OK -> return ProbeStatus.OK
                ProbeStatus.DEAD -> Unit
                ProbeStatus.UNKNOWN -> allDead = false
            }
        }
        return if (allDead) ProbeStatus.DEAD else ProbeStatus.UNKNOWN
    }

    /** Adres sırası: OK → UNKNOWN → DEAD (kararlı sıralama: eşitlerde birleştirme sırası — coğrafi/24-7 etiketleri — kalır). */
    fun orderStreams(channel: IptvChannel): IptvChannel {
        if (channel.streams.size < 2) return channel
        val ordered = channel.streams.sortedBy { rank(statusOf(it.url)) }
        return if (ordered == channel.streams) channel else channel.copy(streams = ordered)
    }

    companion object {
        /** Tam denetim en çok bu sıklıkta. */
        const val FULL_EVERY_MS = 12L * 60 * 60 * 1000
        /** Ölü adres en erken bu kadar sonra yeniden denetlenir. */
        const val DEAD_RECHECK_MS = 24L * 60 * 60 * 1000
        /** Tam denetimde, bundan daha yeni (ör. oynatmayla yazılmış) kayıtlar yeniden denetlenmez. */
        const val MIN_RECHECK_MS = 60L * 60 * 1000
        /** Oynatmayla doğrulanmış OK bu süre boyunca denetim sonucuyla bozulmaz. */
        const val PLAYBACK_TRUST_MS = 6L * 60 * 60 * 1000

        fun rank(s: ProbeStatus): Int = when (s) {
            ProbeStatus.OK -> 0
            ProbeStatus.UNKNOWN -> 1
            ProbeStatus.DEAD -> 2
        }
    }
}

/** Denetim planı: hangi adresler, bu bir tam denetim mi. */
data class ProbePlan(val full: Boolean, val urls: List<String>)

/** Kısma kuralı: tam denetim en çok 12 sa'te bir; ölüler 24 sa'ten önce yeniden denetlenmez; yeni adresler her zaman. */
object ProbePlanner {

    fun isFullDue(book: StreamHealthBook, nowMs: Long): Boolean =
        book.lastFullProbeMs <= 0L || book.lastFullProbeMs > nowMs || nowMs - book.lastFullProbeMs >= StreamHealthBook.FULL_EVERY_MS

    /**
     * [urls]: liste sırasıyla (önemli kanallar önce) tüm adresler. Dönen sıra korunur, tekrarlar atılır.
     * - Hiç denetlenmemiş adres → her zaman (liste yenilemesiyle gelen yeni adresler).
     * - DEAD → yalnız [StreamHealthBook.DEAD_RECHECK_MS] geçtiyse (tam denetim olsa da olmasa da).
     * - OK / UNKNOWN → yalnız tam denetim zamanıysa ve kayıt [StreamHealthBook.MIN_RECHECK_MS]'den eskiyse.
     * Saat geri alınmışsa (kayıt gelecekte) adres yeniden denetlenir.
     */
    fun plan(urls: List<String>, book: StreamHealthBook, nowMs: Long): ProbePlan {
        val full = isFullDue(book, nowMs)
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (u in urls) {
            if (!seen.add(u)) continue
            val r = book.records[u]
            val age = if (r == null) Long.MAX_VALUE else nowMs - r.checkedAtMs
            val take = when {
                r == null -> true
                age < 0 -> true
                r.status == ProbeStatus.DEAD -> age >= StreamHealthBook.DEAD_RECHECK_MS
                else -> full && age >= StreamHealthBook.MIN_RECHECK_MS
            }
            if (take) out += u
        }
        return ProbePlan(full, out)
    }
}

/**
 * Ağ sorunu koruması: önceden ölü olmayan adreslerin ≥ %90'ı (en az 20 örnek) bir denetimde ölü çıktıysa sorun büyük
 * olasılıkla bizim bağlantımızdadır (kapalı portal, yarım bağlantı) → sonuçlar yazılmaz.
 */
object ProbeRunGuard {
    const val MIN_SAMPLES = 20
    const val DEAD_RATIO = 0.9

    /** @param results (önceki durum, yeni durum) çiftleri */
    fun looksLikeNetworkFailure(results: List<Pair<ProbeStatus, ProbeStatus>>): Boolean {
        val relevant = results.filter { it.first != ProbeStatus.DEAD }
        if (relevant.size < MIN_SAMPLES) return false
        val dead = relevant.count { it.second == ProbeStatus.DEAD }
        return dead >= relevant.size * DEAD_RATIO
    }
}

/** Görünür liste ve birleşik ölü kaydı. */
object ChannelHealth {

    /** Sıralama derecesi: OK 0, UNKNOWN 1, DEAD 2. */
    fun rank(channel: IptvChannel, book: StreamHealthBook): Int = StreamHealthBook.rank(book.channelStatus(channel))

    /**
     * Oynatıcının ölü kaydı ([playbackDead], 24 sa) + denetimde tüm adresleri ölü çıkan kanallar (yeniden denetlenip
     * sonuç değişene dek ölü). Kanal seçici ve arayüz ("şu an açılmıyor") bunu okur.
     */
    fun combinedDead(channels: List<IptvChannel>, book: StreamHealthBook, playbackDead: DeadChannels): DeadChannels {
        val until = HashMap(playbackDead.until)
        for (c in channels) if (book.channelStatus(c) == ProbeStatus.DEAD) until[c.id] = Long.MAX_VALUE
        return DeadChannels(until)
    }

    /** "Çalışmayanları göster" kapalıyken ölü kanallar listeden çıkar. */
    fun visible(channels: List<IptvChannel>, dead: DeadChannels, nowMs: Long, showDead: Boolean): List<IptvChannel> =
        if (showDead) channels else channels.filter { !dead.isDead(it.id, nowMs) }

    /** Sağlığa göre adres sırası + kanal sırası (ulusal tercih sırası ve kategori korunur; kategoride OK önce). */
    fun apply(base: List<IptvChannel>, book: StreamHealthBook): List<IptvChannel> =
        IptvCatalog.sort(base.map { book.orderStreams(it) }) { rank(it, book) }
}

/**
 * Sağlık kaydının dosya biçimi (sekmeyle ayrılmış satırlar; adreslerde sekme/satır sonu olmaz):
 * ```
 * bivaydi-health 1
 * full ⇥ <ms>
 * <OK|DEAD|UNKNOWN> ⇥ <ms> ⇥ <P|O> ⇥ <adres>
 * ```
 */
object StreamHealthCodec {
    private const val HEADER = "bivaydi-health 1"

    fun encode(book: StreamHealthBook): String = buildString {
        append(HEADER).append('\n')
        append("full\t").append(book.lastFullProbeMs).append('\n')
        for ((url, r) in book.records) {
            if (url.any { it == '\t' || it == '\n' || it == '\r' }) continue
            append(r.status.name).append('\t').append(r.checkedAtMs).append('\t')
                .append(if (r.source == HealthSource.PLAYBACK) 'O' else 'P').append('\t').append(url).append('\n')
        }
    }

    /** Bozuk/eski biçim → boş kayıt (denetim baştan yapılır). */
    fun decode(text: String?): StreamHealthBook {
        if (text.isNullOrBlank()) return StreamHealthBook()
        val lines = text.split('\n')
        if (lines.firstOrNull()?.trim() != HEADER) return StreamHealthBook()
        var full = 0L
        val map = LinkedHashMap<String, HealthRecord>()
        for (line in lines.drop(1)) {
            if (line.isBlank()) continue
            val parts = line.split('\t', limit = 4)
            if (parts.size == 2 && parts[0] == "full") { full = parts[1].trim().toLongOrNull() ?: 0L; continue }
            if (parts.size != 4) continue
            val status = runCatching { ProbeStatus.valueOf(parts[0]) }.getOrNull() ?: continue
            val at = parts[1].toLongOrNull() ?: continue
            val src = if (parts[2] == "O") HealthSource.PLAYBACK else HealthSource.PROBE
            val url = parts[3].trimEnd('\r')
            if (url.isNotEmpty()) map[url] = HealthRecord(status, at, src)
        }
        return StreamHealthBook(map, full)
    }
}
