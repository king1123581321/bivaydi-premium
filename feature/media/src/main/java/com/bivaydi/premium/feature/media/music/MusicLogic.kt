package com.bivaydi.premium.feature.media.music

import java.text.Normalizer
import java.util.Locale

/**
 * Müzik uygulamasının saf mantığı (Android'siz; birim testli): kitaplık gruplama/sıralama, Türkçe duyarlı arama,
 * .lrc ayrıştırma, son/sık çalınanlar, kapaktan zemin rengi, kaldığı yerden devam kaydı.
 */
object MusicLogic {
    const val UNKNOWN_ARTIST = "Bilinmeyen sanatçı"
    const val UNKNOWN_ALBUM = "Bilinmeyen albüm"
    /** Bundan kısa ses dosyaları (bildirim sesleri, kesitler) kitaplığa alınmaz. */
    const val MIN_DURATION_MS = 15_000L
    private val TR = Locale("tr", "TR")

    // ------------------------------------------------------------------ metin

    /** MediaStore'un "<unknown>" değerini ve boşluğu temizler. */
    fun clean(s: String?, fallback: String): String {
        val t = s?.trim().orEmpty()
        return if (t.isEmpty() || t.equals("<unknown>", ignoreCase = true)) fallback else t
    }

    /** Arama/sıralama anahtarı: Türkçe küçük harf, aksansız (ı→i, ş→s, ğ→g, ü→u, ö→o, ç→c), tek boşluk. */
    fun normalize(s: String): String {
        val lower = s.lowercase(TR)
            .replace('ı', 'i').replace('ş', 's').replace('ğ', 'g').replace('ü', 'u').replace('ö', 'o').replace('ç', 'c')
        val noMarks = Normalizer.normalize(lower, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        return noMarks.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    }

    /** Sıralama anahtarı: baştaki "the " / "a " yok sayılır (Apple/Spotify gibi). */
    fun sortKey(s: String): String {
        val n = normalize(s)
        return when {
            n.startsWith("the ") -> n.removePrefix("the ")
            else -> n
        }
    }

    /** Dosya adından başlık (MediaStore başlığı boşsa): uzantısız, alt çizgiler boşluk. */
    fun titleFromFile(displayName: String): String =
        displayName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { displayName }

    fun clock(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
    }

    /** "12 şarkı · 48 dk" */
    fun summary(tracks: List<Track>): String {
        val min = tracks.sumOf { it.durationMs } / 60_000
        val dur = if (min >= 60) "${min / 60} sa ${min % 60} dk" else "$min dk"
        return "${tracks.size} şarkı · $dur"
    }

    // ------------------------------------------------------------------ kitaplık

    /** Parça listesinden albüm / sanatçı / klasör grupları. [playlists] çağıran verir (MediaStore + Beğenilenler). */
    fun buildLibrary(raw: List<Track>, playlists: List<Playlist> = emptyList()): LibrarySnapshot {
        val tracks = raw.filter { it.durationMs <= 0L || it.durationMs >= MIN_DURATION_MS }
            .distinctBy { it.uri }
            .sortedWith(compareBy<Track> { sortKey(it.title) }.thenBy { sortKey(it.artist) })
        val albums = tracks.groupBy { albumKey(it) }.map { (key, list) ->
            val sorted = list.sortedWith(compareBy<Track> { it.trackNo.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }.thenBy { sortKey(it.title) })
            val artists = sorted.map { it.artist }.distinct()
            Album(
                key = key,
                title = sorted.first().album,
                artist = if (artists.size == 1) artists.first() else "Çeşitli sanatçılar",
                year = sorted.maxOf { it.year },
                tracks = sorted,
            )
        }.sortedWith(compareBy<Album> { sortKey(it.title) }.thenBy { sortKey(it.artist) })
        val artists = tracks.groupBy { it.artist }.map { (name, list) ->
            Artist(name, albums.filter { a -> a.tracks.any { it.artist == name } }, list)
        }.sortedBy { sortKey(it.name) }
        val folders = tracks.groupBy { "${it.volume}|${it.relativePath}" }.map { (key, list) ->
            Folder(key, list.first().volume, list.first().relativePath, list.sortedBy { sortKey(it.displayName.ifBlank { it.title }) })
        }.sortedWith(compareBy<Folder> { it.volume }.thenBy { sortKey(it.path) })
        return LibrarySnapshot(tracks, albums, artists, folders, playlists.filter { it.tracks.isNotEmpty() || it.kind == PlaylistKind.FAVORITES })
    }

    /** Albüm anahtarı: MediaStore albüm kimliği (varsa) — aynı adlı farklı albümler karışmaz. */
    fun albumKey(t: Track): String = if (t.albumId > 0L) "id:${t.albumId}" else "n:${normalize(t.album)}|${normalize(t.artist)}"

    /** Son eklenen albümler (tarih ↓). */
    fun recentlyAdded(lib: LibrarySnapshot, limit: Int): List<Album> =
        lib.albums.sortedByDescending { a -> a.tracks.maxOf { it.dateAddedSec } }.take(limit)

    // ------------------------------------------------------------------ arama

    data class SearchResults(val tracks: List<Track>, val albums: List<Album>, val artists: List<Artist>) {
        val isEmpty: Boolean get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()
    }

    /**
     * Tüm sözcükler (Türkçe aksansız) başlık/sanatçı/albüm/dosya adında geçmeli. Sıralama: başlık başta eşleşen →
     * sözcük başında eşleşen → içinde geçen.
     */
    fun search(lib: LibrarySnapshot, query: String, limit: Int = 50): SearchResults {
        val tokens = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return SearchResults(emptyList(), emptyList(), emptyList())
        fun matches(vararg fields: String): Boolean {
            val hay = fields.joinToString(" ") { normalize(it) }
            return tokens.all { hay.contains(it) }
        }
        fun score(primary: String): Int {
            val n = normalize(primary)
            val q = tokens.joinToString(" ")
            return when {
                n.startsWith(q) -> 0
                n.split(' ').any { w -> tokens.any { w.startsWith(it) } } -> 1
                else -> 2
            }
        }
        val tracks = lib.tracks.filter { matches(it.title, it.artist, it.album, it.displayName) }
            .sortedWith(compareBy<Track> { score(it.title) }.thenBy { sortKey(it.title) }).take(limit)
        val albums = lib.albums.filter { matches(it.title, it.artist) }
            .sortedWith(compareBy<Album> { score(it.title) }.thenBy { sortKey(it.title) }).take(limit)
        val artists = lib.artists.filter { matches(it.name) }
            .sortedWith(compareBy<Artist> { score(it.name) }.thenBy { sortKey(it.name) }).take(limit)
        return SearchResults(tracks, albums, artists)
    }

    // ------------------------------------------------------------------ geçmiş

    /** Son çalınanlar: başa ekler, tekrarı çıkarır, [max] ile sınırlar. */
    fun pushRecent(list: List<String>, id: String, max: Int = 50): List<String> =
        (listOf(id) + list.filter { it != id }).take(max)

    /** Sık çalınanlar: sayı ↓, eşitse son çalınma ↓. */
    fun frequent(counts: Map<String, Int>, lastPlayed: Map<String, Long>, limit: Int, minCount: Int = 2): List<String> =
        counts.entries.filter { it.value >= minCount }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { lastPlayed[it.key] ?: 0L })
            .take(limit).map { it.key }

    /** Son çalınan parçalardan albümler (tekrarsız, sıra korunur). */
    fun recentAlbums(lib: LibrarySnapshot, recentUris: List<String>, limit: Int): List<Album> {
        val byUri = lib.tracks.associateBy { it.uri }
        val byKey = lib.albums.associateBy { it.key }
        val out = LinkedHashMap<String, Album>()
        for (u in recentUris) {
            val t = byUri[u] ?: continue
            val k = albumKey(t)
            if (k !in out) byKey[k]?.let { out[k] = it }
            if (out.size >= limit) break
        }
        return out.values.toList()
    }

    // ------------------------------------------------------------------ sözler (.lrc)

    private val TIME_TAG = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val OFFSET_TAG = Regex("\\[offset:\\s*([+-]?\\d+)\\s*]", RegexOption.IGNORE_CASE)

    /**
     * LRC ayrıştırıcı: `[mm:ss.xx]metin`, bir satırda birden çok zaman etiketi, `[offset:±ms]`. Üst veri etiketleri
     * (`[ar:…]`, `[ti:…]`) ve zamansız satırlar atlanır. Sonuç zamana göre sıralı; boş metin "♪" olur (ara).
     */
    fun parseLrc(text: String): List<LyricLine> {
        val offset = OFFSET_TAG.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val out = ArrayList<LyricLine>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            val tags = TIME_TAG.findAll(line).toList()
            if (tags.isEmpty()) continue
            // Etiketler satır başında art arda; metin son etiketten sonra.
            val body = line.substring(tags.last().range.last + 1).trim()
            for (m in tags) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val fracRaw = m.groupValues[3]
                val frac = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100
                    2 -> fracRaw.toLong() * 10
                    else -> fracRaw.take(3).toLong()
                }
                // LRC'de pozitif offset sözleri ÖNE alır.
                val t = (min * 60_000 + sec * 1_000 + frac - offset).coerceAtLeast(0L)
                out += LyricLine(t, body.ifEmpty { "♪" })
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** [posMs] anındaki etkin satır (yoksa -1): zamanı ≤ konum olan son satır (ikili arama). */
    fun activeLine(lines: List<LyricLine>, posMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= posMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    /** Parça dosyasının yanındaki aday .lrc yolları (aynı ad; büyük/küçük uzantı). */
    fun lrcCandidates(path: String?): List<String> {
        if (path.isNullOrBlank()) return emptyList()
        val dot = path.lastIndexOf('.')
        val slash = path.lastIndexOf('/')
        val base = if (dot > slash) path.substring(0, dot) else path
        return listOf("$base.lrc", "$base.LRC")
    }

    // ------------------------------------------------------------------ renk

    /**
     * Kapağın baskın rengi (ARGB piksel dizisinden; küçük örnek, ör. 24×24). Ton kovaları (12×) doygunluk ağırlıklı
     * sayılır; çok koyu/çok açık/gri pikseller az ağırlık alır. Hiç renkli piksel yoksa ortalama gri.
     */
    fun dominantColor(pixels: IntArray): Int {
        if (pixels.isEmpty()) return 0xFF2A2D35.toInt()
        val weight = DoubleArray(12)
        val rs = DoubleArray(12); val gs = DoubleArray(12); val bs = DoubleArray(12)
        var ar = 0.0; var ag = 0.0; var ab = 0.0
        for (c in pixels) {
            val r = (c shr 16 and 0xFF) / 255.0
            val g = (c shr 8 and 0xFF) / 255.0
            val b = (c and 0xFF) / 255.0
            ar += r; ag += g; ab += b
            val max = maxOf(r, g, b); val min = minOf(r, g, b)
            val v = max
            val s = if (max == 0.0) 0.0 else (max - min) / max
            if (s < 0.18 || v < 0.12 || v > 0.98) continue
            val h = hue(r, g, b, max, min)
            val bucket = ((h / 30.0).toInt()).coerceIn(0, 11)
            val w = s * (0.4 + v)
            weight[bucket] += w; rs[bucket] += r * w; gs[bucket] += g * w; bs[bucket] += b * w
        }
        val best = weight.indices.maxByOrNull { weight[it] } ?: 0
        if (weight[best] <= 0.0) {
            val n = pixels.size
            return argb(ar / n, ag / n, ab / n)
        }
        return argb(rs[best] / weight[best], gs[best] / weight[best], bs[best] / weight[best])
    }

    /**
     * Şimdi Çalınıyor zemini: (üst, alt) ARGB. Gece: değer ≤ 0.34 / alt ≤ 0.14 (beyaz metin ≥ 7:1).
     * Gündüz: çok açık, az doygun (siyah metin).
     */
    fun backgroundTones(argb: Int, dark: Boolean): Pair<Int, Int> {
        val r = (argb shr 16 and 0xFF) / 255.0
        val g = (argb shr 8 and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        val h = hue(r, g, b, max, min)
        val s = if (max == 0.0) 0.0 else (max - min) / max
        return if (dark) {
            hsv(h, (s * 0.85).coerceAtMost(0.75), minOf(max, 0.34)) to hsv(h, (s * 0.7).coerceAtMost(0.6), minOf(max * 0.45, 0.14))
        } else {
            hsv(h, (s * 0.35).coerceAtMost(0.22), 0.96) to hsv(h, (s * 0.2).coerceAtMost(0.12), 0.99)
        }
    }

    private fun hue(r: Double, g: Double, b: Double, max: Double, min: Double): Double {
        val d = max - min
        if (d == 0.0) return 0.0
        val h = when (max) {
            r -> ((g - b) / d) % 6.0
            g -> (b - r) / d + 2.0
            else -> (r - g) / d + 4.0
        } * 60.0
        return if (h < 0) h + 360.0 else h
    }

    private fun hsv(h: Double, s: Double, v: Double): Int {
        val c = v * s
        val x = c * (1 - Math.abs((h / 60.0) % 2 - 1))
        val m = v - c
        val (r, g, b) = when ((h / 60.0).toInt().coerceIn(0, 5)) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        return argb(r + m, g + m, b + m)
    }

    private fun argb(r: Double, g: Double, b: Double): Int {
        fun ch(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    // ------------------------------------------------------------------ kaldığı yerden devam

    /** Kayıtlı kuyruk: her öğe uri + görüntü bilgisi (kitaplık taranmadan da kuyruk gösterilebilsin). */
    data class SavedItem(val uri: String, val title: String, val artist: String, val album: String)
    data class Resume(val items: List<SavedItem>, val index: Int, val positionMs: Long, val shuffle: Boolean, val repeat: RepeatKind)

    private const val SEP_FIELD = '\u001F'
    private const val SEP_ITEM = '\u001E'
    const val RESUME_MAX_ITEMS = 1000

    /** Satır tabanlı kodlama (ayırıcı denetim karakterleri metinde temizlenir). */
    fun encodeResume(r: Resume): String {
        fun c(s: String) = s.replace(SEP_FIELD, ' ').replace(SEP_ITEM, ' ')
        val head = listOf("v1", r.index.toString(), r.positionMs.toString(), if (r.shuffle) "1" else "0", r.repeat.name).joinToString(SEP_FIELD.toString())
        val items = r.items.take(RESUME_MAX_ITEMS).joinToString(SEP_ITEM.toString()) { listOf(c(it.uri), c(it.title), c(it.artist), c(it.album)).joinToString(SEP_FIELD.toString()) }
        return head + SEP_ITEM + items
    }

    fun decodeResume(s: String?): Resume? {
        if (s.isNullOrEmpty()) return null
        val parts = s.split(SEP_ITEM)
        val head = parts.first().split(SEP_FIELD)
        if (head.size < 5 || head[0] != "v1") return null
        val items = parts.drop(1).mapNotNull { p ->
            val f = p.split(SEP_FIELD)
            if (f.size < 4 || f[0].isBlank()) null else SavedItem(f[0], f[1], f[2], f[3])
        }
        if (items.isEmpty()) return null
        val index = head[1].toIntOrNull()?.coerceIn(0, items.size - 1) ?: 0
        return Resume(
            items, index, head[2].toLongOrNull()?.coerceAtLeast(0L) ?: 0L, head[3] == "1",
            RepeatKind.entries.firstOrNull { it.name == head[4] } ?: RepeatKind.OFF,
        )
    }

    /** Tekrar düğmesi döngüsü: Kapalı → Tümü → Tek → Kapalı (Apple/Spotify sırası). */
    fun nextRepeat(r: RepeatKind): RepeatKind = when (r) {
        RepeatKind.OFF -> RepeatKind.ALL
        RepeatKind.ALL -> RepeatKind.ONE
        RepeatKind.ONE -> RepeatKind.OFF
    }

    /** Sürüşte listeler kısalır (sade kip). */
    fun driveLimit(driving: Boolean, full: Int, drive: Int = 12): Int = if (driving) minOf(full, drive) else full
}
