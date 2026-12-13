package com.bivaydi.premium.feature.media.web

/**
 * Tarayıcı sekmeleri — saf mantık (Android'siz; birim testli). Kalıcı olan yalnız adres + başlık; WebView'ler bellekte
 * en çok [MAX_LIVE] tanedir (kalanlar seçilince tembel yüklenir).
 */
data class WebTab(val id: Long, val url: String, val title: String)

data class WebTabsState(val tabs: List<WebTab>, val selectedId: Long) {
    val selected: WebTab get() = tabs.firstOrNull { it.id == selectedId } ?: tabs.first()
    val canAdd: Boolean get() = tabs.size < WebTabs.MAX_TABS
}

object WebTabs {
    const val MAX_TABS = 8
    const val MAX_LIVE = 3
    private const val MAX_TITLE = 200
    private const val HEADER = "v1"

    fun initial(home: String): WebTabsState = WebTabsState(listOf(WebTab(1L, home, "")), 1L)

    private fun nextId(s: WebTabsState): Long = (s.tabs.maxOfOrNull { it.id } ?: 0L) + 1L

    /** Yeni sekme (seçili olur); [MAX_TABS] doluysa null. */
    fun add(s: WebTabsState, url: String): WebTabsState? {
        if (!s.canAdd) return null
        val id = nextId(s)
        return WebTabsState(s.tabs + WebTab(id, url, ""), id)
    }

    /** Sekmeyi kapatır; seçili kapanırsa sağındaki (yoksa solundaki) seçilir. Son sekme kapanınca boş [home] sekmesi açılır. */
    fun close(s: WebTabsState, id: Long, home: String): WebTabsState {
        val i = s.tabs.indexOfFirst { it.id == id }
        if (i < 0) return s
        val rest = s.tabs.filterNot { it.id == id }
        if (rest.isEmpty()) {
            val nid = nextId(s)
            return WebTabsState(listOf(WebTab(nid, home, "")), nid)
        }
        val sel = if (s.selectedId != id) s.selectedId else rest[minOf(i, rest.lastIndex)].id
        return WebTabsState(rest, sel)
    }

    fun select(s: WebTabsState, id: Long): WebTabsState = if (s.tabs.any { it.id == id }) s.copy(selectedId = id) else s

    /** Sayfa adresi/başlığı değişti (yalnız http/https adresleri saklanır). */
    fun update(s: WebTabsState, id: Long, url: String?, title: String?): WebTabsState {
        val tabs = s.tabs.map { t ->
            if (t.id != id) t
            else t.copy(
                url = url?.takeIf { isWebUrl(it) } ?: t.url,
                title = title?.let(::cleanTitle) ?: t.title,
            )
        }
        return if (tabs == s.tabs) s else s.copy(tabs = tabs)
    }

    /**
     * Canlı tutulacak WebView'ler: [recentFirst] en son kullanılan başta; [protect] (seçili sekme) her zaman kalır.
     * Dönüş: kapatılacak (bellekten atılacak) sekme kimlikleri.
     */
    fun evict(recentFirst: List<Long>, protect: Long, max: Int = MAX_LIVE): List<Long> {
        val ordered = listOf(protect) + recentFirst.filter { it != protect }.distinct()
        return ordered.drop(max.coerceAtLeast(1)).filter { it in recentFirst }
    }

    fun isWebUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        return (u.startsWith("https://") || u.startsWith("http://")) && u.length > 8
    }

    private fun cleanTitle(t: String): String =
        t.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(MAX_TITLE)

    /** Satır tabanlı kalıcı biçim: "v1\t<seçili>" ve her sekme için "id\tadres\tbaşlık". */
    fun encode(s: WebTabsState): String = buildString {
        append(HEADER).append('\t').append(s.selectedId)
        s.tabs.take(MAX_TABS).forEach { t ->
            append('\n').append(t.id).append('\t').append(t.url.replace(Regex("[\\t\\r\\n]"), "")).append('\t').append(cleanTitle(t.title))
        }
    }

    /** Bozuk/boş girdi → tek [home] sekmesi. Geçersiz adresler atlanır; en çok [MAX_TABS] sekme. */
    fun decode(raw: String?, home: String): WebTabsState {
        if (raw.isNullOrBlank()) return initial(home)
        val lines = raw.split('\n')
        val head = lines.first().split('\t')
        if (head.getOrNull(0) != HEADER) return initial(home)
        val sel = head.getOrNull(1)?.toLongOrNull()
        val seen = HashSet<Long>()
        val tabs = lines.drop(1).mapNotNull { line ->
            val parts = line.split('\t')
            val id = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val url = parts.getOrNull(1)?.trim().orEmpty()
            if (!isWebUrl(url) || !seen.add(id)) return@mapNotNull null
            WebTab(id, url, cleanTitle(parts.drop(2).joinToString(" ")))
        }.take(MAX_TABS)
        if (tabs.isEmpty()) return initial(home)
        return WebTabsState(tabs, sel?.takeIf { id -> tabs.any { it.id == id } } ?: tabs.first().id)
    }

    /** Sekme kartında kısa alan adı ("www." atılır). */
    fun host(url: String): String =
        url.substringAfter("://", url).substringBefore('/').substringBefore('?').removePrefix("www.")
}
