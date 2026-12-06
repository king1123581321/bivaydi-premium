package com.bivaydi.premium.feature.media.vod

import kotlinx.coroutines.Dispatchers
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

    override suspend fun catalog(): List<VodItem> = withContext(Dispatchers.IO) { VodJson.parseCatalog(readAsset(), config.id) }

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
