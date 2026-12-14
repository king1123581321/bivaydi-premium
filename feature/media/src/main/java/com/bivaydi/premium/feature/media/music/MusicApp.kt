package com.bivaydi.premium.feature.media.music

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.Motion
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.launch

/** Müzik gezinmesi (sol ray). */
internal enum class MusicPage(val label: String, val icon: ImageVector) {
    HOME("Ana Sayfa", Icons.Rounded.Home),
    SEARCH("Ara", Icons.Rounded.Search),
    LIBRARY("Kitaplık", Icons.Rounded.LibraryMusic),
    SOURCES("Kaynaklar", Icons.Rounded.Tune),
}

/** Kitaplık ayrıntı sayfası (albüm, sanatçı, klasör, liste). */
internal sealed interface MusicDetail {
    data class AlbumD(val key: String) : MusicDetail
    data class ArtistD(val name: String) : MusicDetail
    data class FolderD(val key: String) : MusicDetail
    data class PlaylistD(val key: String) : MusicDetail
}

/**
 * "Müzik": yerel kitaplık (USB dahil) + Spotify + YouTube Music tek yerde. Sol ray (Ana Sayfa · Ara · Kitaplık ·
 * Kaynaklar), içerik, altta mini oynatıcı (dokununca [onOpenNowPlaying] → birleşik Şimdi Çalınıyor).
 * [driving]: sade kip (az liste, büyük kontroller; ayrıntı düzenleme ve Spotify oturum açma P'de).
 * [onOpenYtWeb]: YT Music uygulaması yoksa Medya'daki web sayfasını verilen adresle açar.
 */
@Composable
fun MusicApp(driving: Boolean, onOpenNowPlaying: () -> Unit, onOpenYtWeb: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        MusicHistory.load(ctx)
        SpotifyWeb.load(ctx)
        LocalLibrary.ensureLoaded(ctx)
        MusicPlayer.connect(ctx)
    }
    val libState by LocalLibrary.state.collectAsState()
    var page by rememberSaveable { mutableStateOf(MusicPage.HOME) }
    var detail by remember { mutableStateOf<MusicDetail?>(null) }
    BackHandler(enabled = detail != null) { detail = null }
    val nav = MusicNav(
        driving = driving,
        openDetail = { detail = it },
        openPage = { page = it; detail = null },
        openNowPlaying = onOpenNowPlaying,
        openYtWeb = onOpenYtWeb,
    )

    BoxWithConstraints(modifier.background(p.background)) {
        val compactRail = maxWidth < 1000.dp
        Row(Modifier.fillMaxSize().padding(Space.S3), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            NavRail(page, compactRail, { nav.openPage(it) }, Modifier.fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val target: Any = detail ?: page
                AnimatedContent(
                    target, Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = { fadeIn(tween(Motion.ShortMs)) togetherWith fadeOut(tween(Motion.ShortMs)) },
                    label = "musicPage",
                ) { t ->
                    when (t) {
                        is MusicDetail -> LibraryGate(libState, Modifier.fillMaxSize()) { lib -> DetailPage(t, lib, nav) { detail = null } }
                        MusicPage.HOME -> HomePage(libState, nav)
                        MusicPage.SEARCH -> SearchPage(libState, nav)
                        MusicPage.LIBRARY -> LibraryGate(libState, Modifier.fillMaxSize()) { lib -> LibraryPage(lib, nav) }
                        MusicPage.SOURCES -> SourcesPage(libState, nav)
                        else -> Box(Modifier.fillMaxSize())
                    }
                }
                MiniPlayer(onOpenNowPlaying, Modifier.fillMaxWidth().padding(top = Space.S2))
            }
        }
    }
}

/** Sayfalar arası gezinme (tek nesne; bileşen imzaları kısa kalır). */
internal class MusicNav(
    val driving: Boolean,
    val openDetail: (MusicDetail) -> Unit,
    val openPage: (MusicPage) -> Unit,
    val openNowPlaying: () -> Unit,
    val openYtWeb: (String) -> Unit,
)

@Composable
private fun NavRail(page: MusicPage, compact: Boolean, onPage: (MusicPage) -> Unit, modifier: Modifier) {
    val p = LocalApplePalette.current
    Column(
        modifier.width(if (compact) MusicTokens.RailCompact else MusicTokens.RailWidth)
            .glass(p, Radius.Panel, GlassLevel.Thick)
            .padding(Space.S2),
        verticalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        if (!compact) {
            Text("Müzik", style = TypeScale.title(p.label), modifier = Modifier.padding(start = Space.S2, top = Space.S1, bottom = Space.S2))
        }
        MusicPage.entries.forEach { e ->
            val on = e == page
            Row(
                Modifier.fillMaxWidth().height(TouchTarget)
                    .styledButton(if (on) ButtonRole.Selected else ButtonRole.Ghost, RoundedCornerShape(Radius.Control), { onPage(e) })
                    .padding(horizontal = if (compact) 0.dp else Space.S2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (compact) Arrangement.Center else Arrangement.spacedBy(Space.S2),
            ) {
                Icon(e.icon, e.label, tint = if (on) p.blue else p.secondaryLabel, modifier = Modifier.size(IconSize.Control))
                if (!compact) Text(e.label, style = textStyle(TypeScale.Headline, FontWeight.SemiBold, if (on) p.label else p.secondaryLabel), maxLines = 1)
            }
        }
    }
}

// ------------------------------------------------------------------ izin / boş durum

/** Kitaplık gerektiren sayfalar: izin yok → izin kartı; yükleniyor; boş → anlamlı boş durum; dolu → içerik. */
@Composable
internal fun LibraryGate(state: LibraryState, modifier: Modifier, content: @Composable (LibrarySnapshot) -> Unit) {
    val p = LocalApplePalette.current
    when (state) {
        LibraryState.NoPermission -> PermissionCard(modifier)
        LibraryState.Loading -> Box(modifier, contentAlignment = Alignment.Center) {
            Text("Kitaplık okunuyor…", style = TypeScale.body(p.secondaryLabel))
        }
        is LibraryState.Ready -> if (state.library.isEmpty) EmptyLibrary(modifier) else content(state.library)
    }
}

@Composable
internal fun PermissionCard(modifier: Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) LocalLibrary.ensureLoaded(ctx) else denied = true
    }
    EmptyState(
        Icons.Rounded.LibraryMusic, p.blue, "Müzik dosyalarına erişim",
        "Araçtaki ve USB bellekteki şarkıları listelemek için dosya okuma izni gerekir. Yalnız ses dosyaları okunur; hiçbir şey yüklenmez.",
        modifier,
    ) {
        if (!denied) {
            PillButton("İzin ver", { launcher.launch(Manifest.permission.READ_EXTERNAL_STORAGE) }, primary = true, modifier = Modifier.height(TouchTarget))
        } else {
            PillButton("Ayarlarda izin ver", {
                runCatching {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }, primary = true, modifier = Modifier.height(TouchTarget))
            PillButton("Tekrar dene", { LocalLibrary.ensureLoaded(ctx) }, modifier = Modifier.height(TouchTarget))
        }
    }
}

@Composable
internal fun EmptyLibrary(modifier: Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    EmptyState(
        Icons.Rounded.Usb, p.blue, "Bu araçta müzik bulunamadı",
        "Şarkıların olduğu bir USB bellek takın; sistem taradıktan sonra burada görünürler. Spotify ve YouTube Music Kaynaklar'da.",
        modifier,
    ) {
        PillButton("Yeniden tara", { LocalLibrary.rescan(ctx) }, primary = true, modifier = Modifier.height(TouchTarget))
        PillButton("Spotify", { SpotifyApp.open(ctx) }, modifier = Modifier.height(TouchTarget))
    }
}

// ------------------------------------------------------------------ Ana Sayfa

@Composable
private fun HomePage(state: LibraryState, nav: MusicNav) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val hist by MusicHistory.state.collectAsState()
    val spotify by SpotifyWeb.status.collectAsState()
    val lib = (state as? LibraryState.Ready)?.library
    val quick = remember(lib, hist) {
        if (lib == null) emptyList() else {
            val byUri = lib.tracks.associateBy { it.uri }
            val freq = MusicLogic.frequent(hist.counts, hist.lastPlayed, 6).mapNotNull { byUri[it] }
            val fill = hist.recent.mapNotNull { byUri[it] }.filter { it !in freq }
            (freq + fill).distinctBy { it.uri }.take(6)
        }
    }
    val recentAlbums = remember(lib, hist.recent) { if (lib == null) emptyList() else MusicLogic.recentAlbums(lib, hist.recent, 16) }
    val newAlbums = remember(lib) { if (lib == null) emptyList() else MusicLogic.recentlyAdded(lib, 24) }
    var spotifyLists by remember { mutableStateOf<List<SpotifyItem>>(emptyList()) }
    LaunchedEffect(spotify.connected) { if (spotify.connected) spotifyLists = SpotifyWeb.playlists(ctx) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val toast = rememberToaster()

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S3), contentPadding = PaddingValues(bottom = Space.S3)) {
        item {
            PageTitle("Ana Sayfa") {
                if (lib != null && !lib.isEmpty) {
                    PillButton("Tümünü karıştır", { MusicPlayer.playTracks(ctx, lib.tracks, -1, shuffle = true) }, primary = true, modifier = Modifier.height(TouchTarget))
                }
            }
        }
        item { SourceChips(lib, spotify.connected) }
        when {
            state is LibraryState.NoPermission -> item { PermissionCard(Modifier.fillMaxWidth()) }
            lib != null && lib.isEmpty -> item { EmptyLibrary(Modifier.fillMaxWidth()) }
            else -> Unit
        }
        if (quick.isNotEmpty()) {
            item { SectionTitle(if (hist.counts.values.any { it >= 2 }) "Sık çalınanlar" else "Son çalınanlar") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                    quick.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                            row.forEach { t ->
                                QuickTile(t.title, t.artist, rememberLocalArt(t.uri, 160), t.album, {
                                    MusicPlayer.playTracks(ctx, quick, quick.indexOf(t))
                                    nav.openNowPlaying()
                                }, Modifier.weight(1f))
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (nav.driving) {
            item {
                Text(
                    "Sürüşte sade görünüm: raflar ve uzun listeler P'de.",
                    style = TypeScale.footnote(p.secondaryLabel),
                )
            }
            return@LazyColumn
        }
        if (recentAlbums.isNotEmpty()) {
            item { SectionTitle("Son çalınan albümler") }
            item { AlbumShelf(recentAlbums, nav) }
        }
        if (newAlbums.isNotEmpty()) {
            item {
                SectionTitle("Albümler") {
                    PillButton("Tümü", { nav.openPage(MusicPage.LIBRARY) }, modifier = Modifier.height(TouchTarget))
                }
            }
            item { AlbumShelf(newAlbums, nav) }
        }
        if (spotifyLists.isNotEmpty()) {
            item { SectionTitle("Spotify çalma listeleri") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    items(spotifyLists, key = { it.uri }) { s ->
                        CoverTile(s.title, s.subtitle, rememberRemoteArt(s.imageUrl, 320), s.title, {
                            scope.launch { toast(SpotifyWeb.play(ctx, s.uri)) }
                        }, Modifier.width(MusicTokens.ShelfArt))
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumShelf(albums: List<Album>, nav: MusicNav) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        items(albums, key = { it.key }) { a ->
            AlbumTile(a, { nav.openDetail(MusicDetail.AlbumD(a.key)) }, Modifier.width(MusicTokens.ShelfArt))
        }
    }
}

/** Kaynak durumu çipleri: Yerel · Spotify · YT Music. */
@Composable
private fun SourceChips(lib: LibrarySnapshot?, spotifyConnected: Boolean) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val spotifyApp = remember { SpotifyApp.installed(ctx) }
    val ytApp = remember { YtMusic.installed(ctx) }
    val usb = lib?.tracks?.any { it.volume.isNotEmpty() && it.volume != "external_primary" } == true
    Row(horizontalArrangement = Arrangement.spacedBy(Space.S1)) {
        val localLabel = when {
            lib == null -> "Yerel · izin gerekli"
            usb -> "Yerel · ${lib.tracks.size} şarkı · USB"
            else -> "Yerel · ${lib.tracks.size} şarkı"
        }
        StatusBadge(localLabel, if (lib == null) p.orange else p.blue)
        StatusBadge(
            when {
                spotifyConnected -> "Spotify · bağlı"
                spotifyApp -> "Spotify · uygulama"
                else -> "Spotify · web"
            },
            if (spotifyConnected || spotifyApp) p.green else p.gray,
        )
        StatusBadge(if (ytApp) "YT Music · uygulama" else "YT Music · web", p.pink)
    }
}

// ------------------------------------------------------------------ Kitaplık

private enum class LibTab(val label: String) { SONGS("Şarkılar"), ALBUMS("Albümler"), ARTISTS("Sanatçılar"), FOLDERS("Klasörler"), PLAYLISTS("Listeler") }

@Composable
private fun LibraryPage(lib: LibrarySnapshot, nav: MusicNav) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(LibTab.SONGS) }
    val favs = rememberFavoriteSet()
    val current = rememberCurrentUri()
    val limit = MusicLogic.driveLimit(nav.driving, Int.MAX_VALUE)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
        PageTitle("Kitaplık") {
            PillButton("Karıştır", { MusicPlayer.playTracks(ctx, lib.tracks, -1, shuffle = true) }, primary = true, modifier = Modifier.height(TouchTarget))
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            CupertinoSegmented(LibTab.entries.map { it.label }, tab.ordinal, { tab = LibTab.entries[it] }, large = maxWidth > 720.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                LibTab.SONGS -> LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(lib.tracks.take(limit), key = { _, t -> t.uri }) { i, t ->
                        TrackRow(
                            t, { MusicPlayer.playTracks(ctx, lib.tracks, i) }, current = t.uri == current, driving = nav.driving,
                            favorite = t.uri in favs, onFavorite = { MusicHistory.toggleFavorite(ctx, t.uri) },
                            onQueue = { MusicPlayer.addToQueue(ctx, t) },
                        )
                    }
                    if (nav.driving && lib.tracks.size > limit) item { DriveMore(lib.tracks.size - limit) }
                }
                LibTab.ALBUMS -> LazyVerticalGrid(GridCells.Adaptive(MusicTokens.GridMin), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S1)) {
                    items(lib.albums.take(limit), key = { it.key }) { a -> AlbumTile(a, { nav.openDetail(MusicDetail.AlbumD(a.key)) }) }
                    if (nav.driving && lib.albums.size > limit) item(span = { GridItemSpan(maxLineSpan) }) { DriveMore(lib.albums.size - limit) }
                }
                LibTab.ARTISTS -> LazyColumn(Modifier.fillMaxSize()) {
                    items(lib.artists.take(limit), key = { it.name }) { a ->
                        ListRow(
                            a.name, "${a.albums.size} albüm · ${a.tracks.size} şarkı", { nav.openDetail(MusicDetail.ArtistD(a.name)) },
                            leading = { LocalArt(a.tracks.first().uri, a.name, Modifier.size(MusicTokens.RowArt), round = true) },
                        )
                    }
                }
                LibTab.FOLDERS -> LazyColumn(Modifier.fillMaxSize()) {
                    items(lib.folders.take(limit), key = { it.key }) { f ->
                        val usb = f.volume.isNotEmpty() && f.volume != "external_primary"
                        ListRow(
                            f.name, (if (usb) "USB / SD · " else "Dahili · ") + f.path.ifBlank { "/" } + " · ${f.tracks.size} şarkı",
                            { nav.openDetail(MusicDetail.FolderD(f.key)) },
                            leading = { FolderGlyph(usb) },
                        )
                    }
                }
                LibTab.PLAYLISTS -> PlaylistsList(lib, nav)
            }
        }
    }
}

@Composable
private fun DriveMore(n: Int) {
    val p = LocalApplePalette.current
    Text("+$n öğe daha · tüm liste P'de", style = TypeScale.footnote(p.secondaryLabel), modifier = Modifier.padding(Space.S2))
}

@Composable
private fun FolderGlyph(usb: Boolean) {
    val p = LocalApplePalette.current
    Box(Modifier.size(MusicTokens.RowArt).glass(p, Radius.Small, GlassLevel.Clear), contentAlignment = Alignment.Center) {
        Icon(if (usb) Icons.Rounded.Usb else Icons.Rounded.Folder, null, tint = p.blue, modifier = Modifier.size(IconSize.Row))
    }
}

@Composable
private fun PlaylistsList(lib: LibrarySnapshot, nav: MusicNav) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val spotify by SpotifyWeb.status.collectAsState()
    var remote by remember { mutableStateOf<List<SpotifyItem>>(emptyList()) }
    LaunchedEffect(spotify.connected) { remote = if (spotify.connected) SpotifyWeb.playlists(ctx) else emptyList() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val toast = rememberToaster()
    LazyColumn(Modifier.fillMaxSize()) {
        items(lib.playlists, key = { it.key }) { pl ->
            ListRow(
                pl.name, if (pl.tracks.isEmpty()) "Boş · parçalarda ♥ ile ekleyin" else MusicLogic.summary(pl.tracks),
                { nav.openDetail(MusicDetail.PlaylistD(pl.key)) },
                leading = {
                    Box(Modifier.size(MusicTokens.RowArt).glass(p, Radius.Small, GlassLevel.Clear), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = if (pl.kind == PlaylistKind.FAVORITES) p.pink else p.blue, modifier = Modifier.size(IconSize.Row))
                    }
                },
            )
        }
        if (remote.isNotEmpty()) {
            item { SectionTitle("Spotify", Modifier.padding(top = Space.S2)) }
            items(remote.take(MusicLogic.driveLimit(nav.driving, remote.size)), key = { it.uri }) { s ->
                ListRow(
                    s.title, s.subtitle, { scope.launch { toast(SpotifyWeb.play(ctx, s.uri)) } },
                    leading = { ArtBox(rememberRemoteArt(s.imageUrl, 160), s.title, Modifier.size(MusicTokens.RowArt)) },
                    badge = "Spotify",
                )
            }
        }
    }
}

// ------------------------------------------------------------------ ayrıntı

@Composable
private fun DetailPage(d: MusicDetail, lib: LibrarySnapshot, nav: MusicNav, onBack: () -> Unit) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val favs = rememberFavoriteSet()
    val current = rememberCurrentUri()
    val (title, subtitle, tracks, round) = when (d) {
        is MusicDetail.AlbumD -> lib.album(d.key).let { a -> Quad(a?.title.orEmpty(), listOfNotNull(a?.artist, a?.year?.takeIf { it > 0 }?.toString()).joinToString(" · "), a?.tracks.orEmpty(), false) }
        is MusicDetail.ArtistD -> lib.artist(d.name).let { a -> Quad(a?.name.orEmpty(), "${a?.albums?.size ?: 0} albüm", a?.tracks.orEmpty(), true) }
        is MusicDetail.FolderD -> lib.folder(d.key).let { f -> Quad(f?.name.orEmpty(), f?.path.orEmpty(), f?.tracks.orEmpty(), false) }
        is MusicDetail.PlaylistD -> lib.playlist(d.key).let { pl -> Quad(pl?.name.orEmpty(), "", pl?.tracks.orEmpty(), false) }
    }
    val numbered = d is MusicDetail.AlbumD
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.Half)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3), modifier = Modifier.padding(bottom = Space.S2)) {
                RoundIconButton(Icons.Rounded.ChevronLeft, "Geri", onBack)
                LocalArt(tracks.firstOrNull()?.uri, title, Modifier.size(if (nav.driving) 120.dp else 184.dp), Radius.Card, px = 384, round = round)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.Half)) {
                    Text(title, style = TypeScale.largeTitle(p.label), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val sub = listOf(subtitle, if (tracks.isNotEmpty()) MusicLogic.summary(tracks) else "").filter { it.isNotBlank() }.joinToString(" · ")
                    Text(sub, style = TypeScale.callout(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.S2), modifier = Modifier.padding(top = Space.S1)) {
                        PillButton("Çal", { MusicPlayer.playTracks(ctx, tracks, 0); nav.openNowPlaying() }, primary = true, enabled = tracks.isNotEmpty(), modifier = Modifier.height(TouchTarget))
                        RoundIconButton(Icons.Rounded.Shuffle, "Karıştır", { MusicPlayer.playTracks(ctx, tracks, -1, shuffle = true); nav.openNowPlaying() }, enabled = tracks.isNotEmpty())
                    }
                }
            }
        }
        if (tracks.isEmpty()) {
            item { Text("Bu listede parça yok.", style = TypeScale.body(p.secondaryLabel), modifier = Modifier.padding(Space.S2)) }
        }
        val limit = MusicLogic.driveLimit(nav.driving, tracks.size, 20)
        itemsIndexed(tracks.take(limit), key = { _, t -> t.uri }) { i, t ->
            TrackRow(
                t, { MusicPlayer.playTracks(ctx, tracks, i) }, current = t.uri == current, driving = nav.driving,
                favorite = t.uri in favs, onFavorite = { MusicHistory.toggleFavorite(ctx, t.uri) },
                onQueue = { MusicPlayer.addToQueue(ctx, t) },
                showArt = !numbered, index = if (numbered) (t.trackNo % 1000).takeIf { it > 0 } ?: (i + 1) else null,
            )
        }
        if (tracks.size > limit) item { DriveMore(tracks.size - limit) }
    }
}

private data class Quad(val title: String, val subtitle: String, val tracks: List<Track>, val round: Boolean)
