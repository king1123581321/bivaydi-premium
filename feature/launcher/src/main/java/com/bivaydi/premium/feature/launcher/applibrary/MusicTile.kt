package com.bivaydi.premium.feature.launcher.applibrary

/**
 * Uygulama içi "Müzik" kutucuğu (her zaman): Medya → Müzik (yerel kitaplık + Spotify + YouTube Music). Uygulama içi
 * hedef ([AppEntry.webTarget] yolu, bkz. BivaydiRoot.openInternal). "Müzik & Ses" grubunun başında durur (grup yoksa
 * İnternet'ten sonra açılır); gizlenebilir (uzun bas → Gizle).
 */
object MusicTile {
    const val TARGET = "app:music"
    const val LABEL = "Müzik"

    fun tile(): AppEntry = AppEntry(packageName = TARGET, activityName = "", label = LABEL, webTarget = TARGET)

    fun tiles(): List<AppEntry> = listOf(tile())

    fun decorate(groups: List<CategoryGroup>, hidden: Set<String>): List<CategoryGroup> {
        if (TARGET in hidden) return groups
        val t = tile()
        val out = groups.toMutableList()
        val i = out.indexOfFirst { it.category == LibraryCategory.AUDIO }
        if (i >= 0) {
            out[i] = CategoryGroup(LibraryCategory.AUDIO, listOf(t) + out[i].apps.filter { it.packageName != TARGET })
        } else {
            val after = out.indexOfLast {
                it.category == LibraryCategory.SUGGESTIONS || it.category == LibraryCategory.RECENT || it.category == LibraryCategory.INTERNET
            }
            out.add(after + 1, CategoryGroup(LibraryCategory.AUDIO, listOf(t)))
        }
        return out
    }
}
