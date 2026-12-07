package com.bivaydi.premium.feature.media.vod

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Uygulamayla gelen küratörlü katalog (`assets/vod/curated.json`): yalnız kamu malı / açık lisanslı yapımlar (Blender açık
 * filmleri CC BY, ABD'de telifi dolmuş klasikler). Doğrudan adres yoksa ya da adres düşerse Internet Archive kaydından çözülür.
 */
class CuratedProvider(
    override val config: VodSourceConfig,
    private val readAsset: () -> String,
    private val archive: InternetArchiveProvider,
) : VodProvider {

    /**
     * Afişi olmayan ama Archive sorgusu olan öğelere (kimliği bilinmeyen eklemeler) lisans süzgeçli aramayla kimlik + afiş
     * bulunur. Bulunamazsa ve doğrudan adres de yoksa öğe kataloğa girmez (ölü kutucuk olmasın).
     */
    override suspend fun catalog(): List<VodItem> = withContext(Dispatchers.IO) {
        val items = VodJson.parseCatalog(readAsset(), config.id)
        coroutineScope {
            items.map { item ->
                async<VodItem?> {
                    val ref = item.archive
                    if (item.posterUrl != null || ref == null || ref.identifier != null || ref.query == null) return@async item
                    val id = found[ref.query] ?: runCatching { archive.findIdentifier(ref.query) }.getOrNull()?.also { found[ref.query] = it }
                    // Kimliği bulunamayan ve doğrudan adresi olmayan öğe oynatılamaz: kataloğa girmez.
                    if (id == null) item.takeIf { it.streams.isNotEmpty() }
                    else item.copy(posterUrl = InternetArchiveProvider.posterUrl(id), archive = ArchiveRef(id, ref.query))
                }
            }.awaitAll().filterNotNull()
        }
    }

    private val found = java.util.concurrent.ConcurrentHashMap<String, String>()

    override suspend fun streamUrls(item: VodItem, episode: VodEpisode?): List<VodStream> {
        val direct = episode?.streams ?: item.streams
        val ref = episode?.archive ?: item.archive ?: return direct
        val fromArchive = runCatching { archive.resolve(ref)?.streams.orEmpty() }.getOrDefault(emptyList())
        return (direct + fromArchive).distinctBy { it.url }
    }

    override suspend fun subtitles(item: VodItem, episode: VodEpisode?): List<VodSubtitle> {
        val direct = episode?.subtitles ?: item.subtitles
        val ref = episode?.archive ?: item.archive ?: return direct
        val fromArchive = runCatching { archive.resolve(ref)?.subtitles.orEmpty() }.getOrDefault(emptyList())
        return (direct + fromArchive).distinctBy { it.url }
    }

    override suspend fun test(): String = "${catalog().size} yapım (uygulamayla gelir)"
}
