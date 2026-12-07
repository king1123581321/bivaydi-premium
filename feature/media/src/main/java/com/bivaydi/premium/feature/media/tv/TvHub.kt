package com.bivaydi.premium.feature.media.tv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.media.iptv.IptvFullScreen
import com.bivaydi.premium.feature.media.iptv.IptvPlayerController
import com.bivaydi.premium.feature.media.iptv.IptvSplitScreen
import com.bivaydi.premium.feature.media.iptv.IptvViewMode
import com.bivaydi.premium.feature.media.iptv.iptvGlass
import com.bivaydi.premium.feature.media.player.MediaPlayerController
import com.bivaydi.premium.feature.media.player.MiniPlayerOverlay
import com.bivaydi.premium.feature.media.player.PlaybackKind
import com.bivaydi.premium.feature.media.vod.VodCatalogScreen
import com.bivaydi.premium.feature.media.vod.VodController
import com.bivaydi.premium.feature.media.vod.VodDetailScreen
import com.bivaydi.premium.feature.media.vod.VodImageCache
import com.bivaydi.premium.feature.media.vod.VodPlayerScreen
import com.bivaydi.premium.feature.media.vod.VodSourcesScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TvTab(val label: String) { LIVE("Canlı TV"), VOD("Film & Dizi") }

/** Film & Dizi içindeki sayfa. */
sealed interface VodRoute {
    data object Catalog : VodRoute
    data class Detail(val itemId: String) : VodRoute
    data object Sources : VodRoute
}

/**
 * "TV" merkezi (dock'taki tek giriş): üstte "Canlı TV · Film & Dizi" seçici (son seçim hatırlanır). Canlı TV ve Film & Dizi
 * aynı oynatıcıyı ([media]) ve aynı mini oynatıcıyı paylaşır.
 */
class TvHub(
    context: Context,
    val iptv: IptvPlayerController,
    val vod: VodController,
    val media: MediaPlayerController,
) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_tv", Context.MODE_PRIVATE)

    init { VodImageCache.init(context) }

    private val _tab = MutableStateFlow(TvTab.entries.getOrElse(prefs.getInt(KEY_TAB, 0)) { TvTab.LIVE })
    val tab: StateFlow<TvTab> = _tab.asStateFlow()

    private val _route = MutableStateFlow<VodRoute>(VodRoute.Catalog)
    val route: StateFlow<VodRoute> = _route.asStateFlow()

    fun setTab(t: TvTab) {
        _tab.value = t
        prefs.edit().putInt(KEY_TAB, t.ordinal).apply()
    }

    fun openDetail(itemId: String) { _route.value = VodRoute.Detail(itemId) }
    fun openSources() { _route.value = VodRoute.Sources }
    fun backToCatalog() { _route.value = VodRoute.Catalog }

    /**
     * Sekme isteği (intent `--es tab …`, CarLink): "vod"/"film" → Film & Dizi, "live"/"tv"/"iptv" → Canlı TV; dönüş: açılacak
     * dock sekmesi ("iptv"). Diğer istekler aynen döner.
     */
    fun routeTab(request: String): String = when (request.lowercase()) {
        "vod", "film", "filmler", "diziler" -> { setTab(TvTab.VOD); TAB_ID }
        "live", "tv", "canli" -> { setTab(TvTab.LIVE); TAB_ID }
        else -> request
    }

    /** Tüm oynatmayı kapatır (ekran görüntüsü testleri, `iptv_stop`). */
    fun stopAll() {
        iptv.stop()
        vod.stop()
    }

    companion object {
        /** Dock'taki sekme kimliği (geriye uyumlu: eski "iptv"). */
        const val TAB_ID = "iptv"
        private const val KEY_TAB = "tab"
    }
}

/**
 * TV sekmesinin içerik alanı (dock'un yanında). Canlı TV: Orta görünüm (Tam ekran [TvOverlays]'de). Film & Dizi: katalog /
 * ayrıntı / kaynaklar.
 */
@Composable
fun TvHubScreen(hub: TvHub, vehicle: VehicleState, onMini: () -> Unit, modifier: Modifier = Modifier) {
    val tab by hub.tab.collectAsStateWithLifecycle()
    val iptvMode by hub.iptv.mode.collectAsStateWithLifecycle()
    val route by hub.route.collectAsStateWithLifecycle()
    LaunchedEffect(tab) { if (tab == TvTab.VOD) hub.vod.repository.start() }

    Column(modifier) {
        CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
            Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                CupertinoSegmented(
                    TvTab.entries.map { it.label }, tab.ordinal, { hub.setTab(TvTab.entries[it]) },
                    large = true, modifier = Modifier.iptvGlass(16.dp),
                )
            }
        }
        val content = Modifier.fillMaxWidth().weight(1f)
        when (tab) {
            TvTab.LIVE -> if (iptvMode == IptvViewMode.SPLIT) {
                IptvSplitScreen(hub.iptv, vehicle, onMini = onMini, modifier = content)
            } else Box(content)
            // Film & Dizi her zaman koyu (sinema): gündüz paletinde arama alanı koyu zeminde görünmez oluyordu.
            TvTab.VOD -> CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
              Box(content.background(com.bivaydi.premium.feature.media.vod.VodTheme.Background)) {
                when (val r = route) {
                    VodRoute.Catalog -> VodCatalogScreen(
                        hub.vod, onOpenDetail = { hub.openDetail(it.id) }, onOpenSources = hub::openSources, modifier = Modifier.fillMaxSize(),
                    )
                    is VodRoute.Detail -> VodDetailScreen(hub.vod, r.itemId, onBack = hub::backToCatalog, modifier = Modifier.fillMaxSize())
                    VodRoute.Sources -> VodSourcesScreen(hub.vod.repository, onBack = hub::backToCatalog, modifier = Modifier.fillMaxSize())
                }
              }
            }
        }
    }
}

/**
 * Tam ekran katmanlar (dock'un da üstünde): Canlı TV Tam ekran, VOD oynatıcı; TV sekmesi dışında (ya da Film & Dizi kataloğunda)
 * yüzen mini oynatıcı — ne çalıyorsa (kanal ya da film/bölüm) doğru başlıkla.
 *
 * @param tvSelected TV sekmesi seçili mi
 * @param onMini Canlı TV "Mini": önceki sekmeye dön
 * @param onOpenTv mini oynatıcı "Büyüt": TV sekmesini aç
 * @param lockedBadge tam ekran katmanların üstünde "kilitler kapalı" rozeti
 */
@Composable
fun TvOverlays(
    hub: TvHub,
    vehicle: VehicleState,
    tvSelected: Boolean,
    onMini: () -> Unit,
    onOpenTv: () -> Unit,
    miniInsets: PaddingValues,
    lockedBadge: @Composable () -> Unit = {},
) {
    val tab by hub.tab.collectAsStateWithLifecycle()
    val iptvMode by hub.iptv.mode.collectAsStateWithLifecycle()
    val vodOpen by hub.vod.playerOpen.collectAsStateWithLifecycle()
    val vodSession by hub.vod.session.collectAsStateWithLifecycle()
    val expand: (PlaybackKind) -> Unit = { kind ->
        if (kind == PlaybackKind.LIVE) hub.setTab(TvTab.LIVE) else { hub.setTab(TvTab.VOD); hub.vod.openPlayer() }
        onOpenTv()
    }
    when {
        tvSelected && tab == TvTab.LIVE && iptvMode == IptvViewMode.FULL -> {
            IptvFullScreen(hub.iptv, vehicle, onMini = onMini, modifier = Modifier.fillMaxSize())
            lockedBadge()
        }
        tvSelected && tab == TvTab.VOD && vodOpen && vodSession != null -> {
            VodPlayerScreen(hub.vod, vehicle, onMini = hub.vod::closePlayer, modifier = Modifier.fillMaxSize())
            lockedBadge()
        }
        !tvSelected || tab == TvTab.VOD -> MiniPlayerOverlay(hub.media, vehicle, onExpand = expand, insets = miniInsets)
    }
}
