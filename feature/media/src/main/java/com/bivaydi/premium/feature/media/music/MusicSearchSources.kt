package com.bivaydi.premium.feature.media.music

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.feature.media.NowPlaying
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ------------------------------------------------------------------ Ara

private enum class SearchTab(val label: String) { LOCAL("Kitaplık"), SPOTIFY("Spotify"), YT("YT Music") }

/**
 * Ara: tek alan + mikrofon; sonuçlar kaynağa göre sekmeli. Yerel anında (Türkçe aksansız), Spotify Web API bağlıysa
 * 450 ms bekleyip listeler (değilse "Spotify'da ara" derin bağlantısı), YT Music her zaman uygulamada ya da web'de arar.
 */
@Composable
internal fun SearchPage(state: LibraryState, nav: MusicNav) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(SearchTab.LOCAL) }
    var listening by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    val voice = remember { MusicVoice(ctx) }
    DisposableEffect(Unit) { onDispose { voice.cancel() } }
    val lib = (state as? LibraryState.Ready)?.library

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
        PageTitle("Ara")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            CupertinoTextField(
                query, { query = it }, if (listening) "Dinleniyor…" else "Şarkı, sanatçı, albüm",
                Modifier.weight(1f), maxLines = 1,
            )
            if (query.isNotEmpty()) RoundIconButton(Icons.Rounded.Close, "Temizle", { query = "" })
            if (voice.available) {
                RoundIconButton(Icons.Rounded.Mic, if (listening) "Dinlemeyi durdur" else "Sesli ara", {
                    if (listening) { voice.cancel(); listening = false } else {
                        voiceError = null
                        listening = true
                        voice.listen({ query = it }, { voiceError = it }, { listening = false })
                    }
                }, filled = listening)
            }
        }
        voiceError?.let { Text(it, style = TypeScale.footnote(p.orange)) }
        CupertinoSegmented(SearchTab.entries.map { it.label }, tab.ordinal, { tab = SearchTab.entries[it] }, large = true)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                SearchTab.LOCAL -> if (lib == null) LibraryGate(state, Modifier.fillMaxSize()) {} else LocalResults(lib, query, nav)
                SearchTab.SPOTIFY -> SpotifyResults(query, nav)
                SearchTab.YT -> YtResults(query, nav)
            }
        }
    }
}

@Composable
private fun LocalResults(lib: LibrarySnapshot, query: String, nav: MusicNav) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val r = remember(lib, query) { MusicLogic.search(lib, query, if (nav.driving) 12 else 50) }
    val favs = rememberFavoriteSet()
    val current = rememberCurrentUri()
    if (query.isBlank()) {
        EmptyState(Icons.Rounded.Search, p.blue, "Kitaplıkta ara", "${lib.tracks.size} şarkı · ${lib.albums.size} albüm · ${lib.artists.size} sanatçı", Modifier.fillMaxSize())
        return
    }
    if (r.isEmpty) {
        EmptyState(Icons.Rounded.Search, p.gray, "Sonuç yok", "\"$query\" kitaplıkta bulunamadı. Spotify ya da YT Music sekmesinde deneyin.", Modifier.fillMaxSize())
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.S2)) {
        if (r.artists.isNotEmpty() && !nav.driving) {
            item { SectionTitle("Sanatçılar") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    items(r.artists.take(12), key = { it.name }) { a ->
                        CoverTile(a.name, "${a.tracks.size} şarkı", rememberLocalArt(a.tracks.first().uri, 256), a.name,
                            { nav.openDetail(MusicDetail.ArtistD(a.name)) }, Modifier.width(144.dp), round = true)
                    }
                }
            }
        }
        if (r.albums.isNotEmpty() && !nav.driving) {
            item { SectionTitle("Albümler") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    items(r.albums.take(12), key = { it.key }) { a -> AlbumTile(a, { nav.openDetail(MusicDetail.AlbumD(a.key)) }, Modifier.width(MusicTokens.ShelfArt)) }
                }
            }
        }
        if (r.tracks.isNotEmpty()) {
            item { SectionTitle("Şarkılar") }
            itemsIndexed(r.tracks, key = { _, t -> t.uri }) { i, t ->
                TrackRow(
                    t, { MusicPlayer.playTracks(ctx, r.tracks, i) }, current = t.uri == current, driving = nav.driving,
                    favorite = t.uri in favs, onFavorite = { MusicHistory.toggleFavorite(ctx, t.uri) },
                    onQueue = { MusicPlayer.addToQueue(ctx, t) },
                )
            }
        }
    }
}

@Composable
private fun SpotifyResults(query: String, nav: MusicNav) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val status by SpotifyWeb.status.collectAsState()
    val scope = rememberCoroutineScope()
    val toast = rememberToaster()
    var results by remember { mutableStateOf<List<SpotifyItem>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query, status.connected) {
        results = emptyList(); error = null
        if (!status.connected || query.isBlank()) return@LaunchedEffect
        delay(450)
        SpotifyWeb.search(ctx, query).onSuccess { results = it }.onFailure { error = "Spotify araması yapılamadı (${it.message})" }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalAlignment = Alignment.CenterVertically) {
            PillButton(
                if (query.isBlank()) "Spotify'ı aç" else "Spotify'da ara: \"${query.take(28)}\"",
                { if (query.isBlank()) SpotifyApp.open(ctx) else SpotifyApp.search(ctx, query) },
                primary = true, modifier = Modifier.height(TouchTarget),
            )
            if (!status.connected) {
                PillButton("Sonuçları burada göster", { nav.openPage(MusicPage.SOURCES) }, modifier = Modifier.height(TouchTarget))
            }
        }
        if (!status.connected) {
            Text(
                "Sonuçlar Spotify uygulamasında açılır. Kendi Spotify Client ID'nizi Kaynaklar'a girerseniz kitaplığınız ve arama sonuçları burada listelenir.",
                style = TypeScale.footnote(p.secondaryLabel),
            )
            return@Column
        }
        error?.let { Text(it, style = TypeScale.footnote(p.orange)) }
        LazyColumn(Modifier.weight(1f)) {
            items(results.take(if (nav.driving) 12 else results.size), key = { it.uri }) { s ->
                ListRow(
                    s.title, listOf(kindLabel(s.kind), s.subtitle).filter { it.isNotBlank() }.joinToString(" · "),
                    { scope.launch { toast(SpotifyWeb.play(ctx, s.uri)) } },
                    leading = { ArtBox(rememberRemoteArt(s.imageUrl, 160), s.title, Modifier.size(MusicTokens.RowArt), round = s.kind == "artist") },
                )
            }
        }
    }
}

private fun kindLabel(kind: String): String = when (kind) {
    "track" -> "Şarkı"
    "album" -> "Albüm"
    "playlist" -> "Çalma listesi"
    "artist" -> "Sanatçı"
    else -> ""
}

@Composable
private fun YtResults(query: String, nav: MusicNav) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val app = remember { YtMusic.installed(ctx) }
    EmptyState(
        Icons.Rounded.Search, p.pink, if (query.isBlank()) "YouTube Music" else "\"${query.take(40)}\"",
        if (app) "YouTube Music'in resmî arama arayüzü yok; arama uygulamada ya da uygulama içi web sayfasında açılır."
        else "YouTube Music uygulaması kurulu değil; arama Medya'daki YT Music web sayfasında açılır (sürüşte yalnız ses).",
        Modifier.fillMaxSize(),
    ) {
        if (app) PillButton("Uygulamada ara", { if (query.isBlank()) YtMusic.open(ctx) else YtMusic.searchInApp(ctx, query) }, primary = true, modifier = Modifier.height(TouchTarget))
        PillButton("Web'de ara", { nav.openYtWeb(if (query.isBlank()) YtMusic.HOME_URL else YtMusic.searchUrl(query)) }, primary = !app, modifier = Modifier.height(TouchTarget))
    }
}

// ------------------------------------------------------------------ Kaynaklar

/** Kaynaklar: yerel erişim/tarama, Spotify (uygulama, tam kontrol, isteğe bağlı Web API), YT Music. */
@Composable
internal fun SourcesPage(state: LibraryState, nav: MusicNav) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val lib = (state as? LibraryState.Ready)?.library
    val spotifyApp = remember { SpotifyApp.installed(ctx) }
    val ytApp = remember { YtMusic.installed(ctx) }
    val access = NowPlaying.hasAccess(ctx)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S3), contentPadding = PaddingValues(bottom = Space.S3)) {
        item { PageTitle("Kaynaklar") }
        item {
            GroupedSection("Yerel dosyalar (araç + USB)", footer = "Yalnız ses dosyaları okunur. Video dosyaları listelenmez.") {
                GroupedRow(
                    "Dosya erişimi", if (state is LibraryState.NoPermission) "Şarkıları listelemek için gerekli" else null,
                    value = if (state is LibraryState.NoPermission) "Yok" else "Verildi",
                    divider = true,
                )
                GroupedRow(
                    "Kitaplık", lib?.let { "${it.tracks.size} şarkı · ${it.albums.size} albüm · ${it.folders.size} klasör" } ?: "—",
                    divider = true,
                    trailing = { PillButton("Yeniden tara", { LocalLibrary.rescan(ctx) }) },
                )
                GroupedRow(
                    "Senkron sözler (.lrc)",
                    if (LocalLibrary.hasAllFilesAccess()) "Şarkıyla aynı adlı .lrc dosyaları okunur" else "Okumak için \"Tüm dosyalara erişim\" (isteğe bağlı)",
                    value = if (LocalLibrary.hasAllFilesAccess()) "Açık" else "Kapalı",
                    divider = false,
                )
            }
        }
        if (state is LibraryState.NoPermission) item { PermissionCard(Modifier.fillMaxWidth()) }
        item {
            GroupedSection("Spotify", footer = "Bildirim erişimi isteğe bağlıdır: yoksa kontroller medya tuşlarıyla son çalan uygulamaya gider.") {
                GroupedRow(
                    "Spotify uygulaması", if (spotifyApp) "Kurulu · çal/duraklat/ileri/geri buradan" else "Kurulu değil · bağlantılar web'de açılır",
                    divider = true,
                    trailing = { PillButton(if (spotifyApp) "Aç" else "Web", { SpotifyApp.open(ctx) }) },
                )
                val grant: (@Composable () -> Unit)? = if (access) null else {
                    { PillButton("Erişim ver", { NowPlaying.openAccessSettings(ctx) }, primary = true) }
                }
                GroupedRow(
                    "Tam kontrol (bildirim erişimi)", "Kapak, ilerleme ve konuma atlama",
                    value = if (access) "Açık" else null, divider = false,
                    trailing = grant,
                )
            }
        }
        item { SpotifyWebCard(nav.driving) }
        item {
            GroupedSection("YouTube Music", footer = "Resmî API yok: uygulama kuruluysa o yönetilir, değilse uygulama içi web sayfası (sürüşte videolar gizli).") {
                val openYt: (@Composable () -> Unit)? = if (!ytApp) null else {
                    { PillButton("Aç", { YtMusic.open(ctx) }) }
                }
                GroupedRow(
                    "YouTube Music uygulaması", if (ytApp) "Kurulu" else "Kurulu değil",
                    divider = true,
                    trailing = openYt,
                )
                GroupedRow(
                    "Web sayfası", "music.youtube.com · Medya sekmesinde", divider = false,
                    trailing = { PillButton("Aç", { nav.openYtWeb(YtMusic.HOME_URL) }) },
                )
            }
        }
    }
}

/**
 * Spotify Web API kartı. Client ID yoksa adım adım kurulum (koda anahtar gömülmez); varsa "Bağlan" (PKCE, uygulama içi
 * oturum penceresi — yalnız P'de); bağlıysa kullanıcı + "Bağlantıyı kes".
 */
@Composable
internal fun SpotifyWebCard(driving: Boolean) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val status by SpotifyWeb.status.collectAsState()
    var editing by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var authUrl by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    GlassCard(Modifier.fillMaxWidth()) {
        Eyebrow("Spotify Web API · isteğe bağlı")
        when {
            status.connected -> {
                Text("Bağlı" + (status.user?.let { ": $it" } ?: ""), style = TypeScale.title(p.label))
                Text("Kitaplığınız, çalma listeleriniz ve arama sonuçları Müzik'te listelenir; \"Spotify'da çal\" etkin cihazda başlatır (Premium).", style = TypeScale.footnote(p.secondaryLabel))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    PillButton("Bağlantıyı kes", { SpotifyWeb.disconnect(ctx) }, tint = p.red, modifier = Modifier.height(TouchTarget))
                }
            }
            status.clientId.isBlank() || editing -> {
                Text("Kurulum (bir kez, P'de)", style = TypeScale.title(p.label))
                val steps = listOf(
                    "developer.spotify.com/dashboard → \"Create app\".",
                    "Redirect URI olarak tam şunu ekleyin: ${SpotifyLinks.REDIRECT_URI}",
                    "\"Web API\" kutusunu işaretleyip kaydedin; uygulamanın Client ID'sini kopyalayın.",
                    "Client ID'yi aşağıya yapıştırın ve \"Kaydet\" → \"Spotify'a bağlan\".",
                )
                steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = TypeScale.body(p.label)) }
                Text("Client ID ve oturum jetonları yalnız bu araçta saklanır; uygulamaya gömülü bir anahtar yoktur.", style = TypeScale.footnote(p.secondaryLabel))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    CupertinoTextField(input, { input = it.trim() }, "Client ID (32 karakter)", Modifier.weight(1f), maxLines = 1, enabled = !driving)
                    PillButton("Kaydet", {
                        if (SpotifyLinks.isValidClientId(input)) {
                            SpotifyWeb.setClientId(ctx, input); editing = false; message = null
                        } else {
                            message = "Client ID 32 karakterlik onaltılık bir değer olmalı"
                        }
                    }, primary = true, enabled = input.isNotBlank() && !driving, modifier = Modifier.height(TouchTarget))
                }
            }
            else -> {
                Text("Client ID kayıtlı", style = TypeScale.title(p.label))
                Text("Spotify hesabınızla bir kez oturum açın. Oturum penceresi uygulamanın içinde açılır.", style = TypeScale.footnote(p.secondaryLabel))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    PillButton(
                        if (driving) "Oturum açma P'de" else "Spotify'a bağlan",
                        {
                            val u = SpotifyWeb.beginAuth(ctx)
                            authUrl = u
                            if (u == null) { message = "Client ID geçersiz" }
                        },
                        primary = true, enabled = !driving, modifier = Modifier.height(TouchTarget),
                    )
                    PillButton("Client ID'yi değiştir", { input = status.clientId; editing = true }, modifier = Modifier.height(TouchTarget))
                }
            }
        }
        message?.let { Text(it, style = TypeScale.footnote(p.orange)) }
    }

    authUrl?.let { url ->
        SpotifyAuthDialog(url, onRedirect = { redirect ->
            authUrl = null
            scope.launch {
                message = "Bağlanıyor…"
                message = SpotifyWeb.completeAuth(ctx, redirect)
            }
        }, onDismiss = { authUrl = null })
    }
}

/**
 * Spotify oturum penceresi (uygulama içi WebView): yetkilendirme sayfası açılır; `bivaydi://spotify?...`
 * yönlendirmesi yakalanıp kapanır (dış tarayıcı / manifest bağlantısı gerekmez).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SpotifyAuthDialog(url: String, onRedirect: (String) -> Unit, onDismiss: () -> Unit) {
    val p = LocalApplePalette.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(Space.S5).fillMaxSize().glass(p, Radius.Sheet, GlassLevel.Thick).padding(Space.S2),
            verticalArrangement = Arrangement.spacedBy(Space.S2),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Spotify'a bağlan", style = TypeScale.title(p.label), modifier = Modifier.weight(1f).padding(start = Space.S2))
                RoundIconButton(Icons.Rounded.Close, "Kapat", onDismiss)
            }
            AndroidView(
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString() ?: return false
                                if (u.startsWith(SpotifyLinks.REDIRECT_URI)) {
                                    // Pencere geri çağrının içinden kapatılmasın (WebView yok edilir): bir sonraki döngüde.
                                    view?.post { onRedirect(u) }
                                    return true
                                }
                                // Yalnız Spotify / oturum açma alan adları (sosyal girişlerin kendi sayfaları dahil).
                                return false
                            }
                        }
                        loadUrl(url)
                    }
                },
                onRelease = { it.stopLoading(); it.destroy() },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

/**
 * Ayarlar'daki "Müzik" bölümü: Spotify Web API kurulumu (Client ID, bağlan / bağlantıyı kes) + Müzik'i aç.
 * Aynı kart Müzik → Kaynaklar'da da var.
 */
@Composable
fun MusicSettingsSection(state: com.bivaydi.premium.core.vehicle.model.VehicleState, onOpenMusic: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { SpotifyWeb.load(ctx) }
    val driving = !com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy.isVideoAllowed(
        source = state.snapshot.source,
        gear = state.snapshot.gear,
        oemSpeedKmh = state.snapshot.oemSpeedKmh,
        gpsSpeedKmh = state.gps?.speedKmh,
        gpsFixAgeMs = state.gpsFixAgeMs,
    )
    GroupedSection("Müzik", footer = "Yerel kitaplık (USB dahil), Spotify ve YouTube Music Medya → Müzik'te. Spotify Web API isteğe bağlıdır.") {
        GroupedRow("Müzik'i aç", "Kitaplık, arama, kaynaklar", divider = false, onClick = onOpenMusic)
    }
    SpotifyWebCard(driving)
}
