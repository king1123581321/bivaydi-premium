package com.bivaydi.premium.feature.launcher.applibrary

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.runtime.rememberCoroutineScope
import com.bivaydi.premium.core.ui.MinLabelSize
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.bivaydi.premium.core.ui.AppLibraryTokens
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.SecondaryTouchTarget
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.notify.AppBadgeCounts

/*
 * Uygulama Arşivi (iOS "App Library" dili):
 *  üstte cam arama kapsülü → dokununca alfabetik liste + canlı süzme;
 *  altında kategori kartları (3 büyük simge + sağ altta 2×2 mini küme → klasör sayfası);
 *  kırmızı bildirim rozetleri (bildirim erişimi varsa), uzun basma menüsü, yay ile açılış/kapanış.
 * Yalnız uygulama açar; sürüşte de kullanılabilir (yazılar ≥14sp, hedefler ≥56–64dp).
 */

private val Tk = AppLibraryTokens
private val CardShape = ContinuousRoundedShape(AppLibraryTokens.CardCorner)
private val IconShape = ContinuousRoundedShape.AppIcon
private val SheetShape = ContinuousRoundedShape(36.dp)

/**
 * Tam ekran Uygulama Arşivi katmanı. Çağıran tam ekran bir Box içinde en üste koyar.
 * [origin] = açan düğmenin ekrandaki yaklaşık yeri (ölçek bu noktadan büyür).
 */
@Composable
fun AppLibraryOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    palette: ApplePalette = LocalApplePalette.current,
    origin: TransformOrigin = TransformOrigin(0.5f, 1f),
    /**
     * Web kutucukları (YouTube / YouTube Music / Google Chrome kurulu değilse): uygulama içi hedef ([WebApps] kimliği).
     * null → kutucuk "açılamadı" der.
     */
    onOpenInternal: ((String) -> Unit)? = null,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(appleSpring()) + scaleIn(appleSpring(), initialScale = Tk.OpenFromScale, transformOrigin = origin),
        exit = fadeOut(appleSpring()) + scaleOut(appleSpring(), targetScale = Tk.OpenFromScale, transformOrigin = origin),
    ) {
        CompositionLocalProvider(LocalApplePalette provides palette) {
            AppLibraryScreen(palette, onDismiss, onOpenInternal)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun AppLibraryScreen(p: ApplePalette, onDismiss: () -> Unit, onOpenInternal: ((String) -> Unit)?) {
    val ctx = LocalContext.current
    val store = remember { LaunchStatsStore.get(ctx) }
    val apps by AppLibraryRepository.apps.collectAsState()
    val stats by store.stats.collectAsState()
    val hidden by store.hidden.collectAsState()
    val design by store.design.collectAsState()
    val rawBadges by AppBadgeCounts.counts.collectAsState()
    // Bildirim erişimi yoksa rozet yok (eski sayılar da gösterilmez).
    val badgeAccess = remember { runCatching { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) }.getOrDefault(false) }
    val badges = if (badgeAccess) rawBadges else emptyMap()
    LaunchedEffect(Unit) { AppLibraryRepository.refresh(ctx) }

    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var folderCat by remember { mutableStateOf<LibraryCategory?>(null) }
    var folderOpen by remember { mutableStateOf(false) }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var designOpen by remember { mutableStateOf(false) }
    // Gizli uygulamalar (yalnız bu başlatıcıda) ve AirPlay bilgi sayfası.
    val hiddenStore = remember { HiddenAppsStore.get(ctx) }
    val hiddenApps by hiddenStore.hidden.collectAsState()
    var hiddenOpen by remember { mutableStateOf(false) }
    var airplayInfo by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    // Web kutucukları her zaman: kuruluysa gerçek uygulama, değilse uygulama içi web görünümü.
    // Gerçek uygulaması gizlenen web kutucuğu yeniden belirmez; sonda AirPlay kutucuğu (alıcı uygulamayı açar).
    val tiles = remember(apps, hiddenApps) {
        apps?.let { HiddenApps.visibleTiles(WebApps.tiles(it), hiddenApps) + AirPlayReceivers.tile() }.orEmpty()
    }
    val groups = remember(apps, stats, hidden, tiles) {
        apps?.let {
            MusicTile.decorate(
                PhoneTiles.decorate(WebApps.decorate(AppLibraryBuilder.build(it, stats, hidden, System.currentTimeMillis()), tiles, hidden), hidden),
                hidden,
            )
        }
    }
    // Aranabilir / A–Z tasarımlar: kurulu uygulamalar + kurulu olmayan web kutucukları + Telefon / Rehber.
    val libraryApps = remember(apps, tiles) { apps?.let { it + tiles.filter { t -> t.isWeb } + PhoneTiles.tiles() + MusicTile.tiles() } }
    val suggested = remember(groups) {
        groups?.firstOrNull { it.category == LibraryCategory.SUGGESTIONS }?.apps?.mapTo(HashSet()) { it.packageName } ?: emptySet()
    }

    val launch: (AppEntry) -> Unit = { app ->
        keyboard?.hide()
        val web = app.webTarget
        if (web == AirPlayReceivers.TARGET) {
            // Kurulu bir AirPlay alıcısı varsa onu aç (gizlenmiş olsa bile kullanıcı açıkça istedi); yoksa bilgi sayfası.
            val receiver = AirPlayReceivers.find(AppLibraryRepository.allApps.value.orEmpty())
            if (receiver != null && AppLibraryRepository.launch(ctx, receiver)) {
                store.recordLaunch(app.packageName)
                onDismiss()
            } else airplayInfo = true
        } else if (web != null) {
            if (onOpenInternal != null) {
                store.recordLaunch(app.packageName)
                onOpenInternal(web)
                onDismiss()
            } else Toast.makeText(ctx, "${app.label} açılamadı", Toast.LENGTH_SHORT).show()
        } else if (!AppLibraryRepository.launch(ctx, app)) {
            Toast.makeText(ctx, "${app.label} açılamadı", Toast.LENGTH_SHORT).show()
        } else {
            onDismiss()
        }
    }
    val showMenu: (AppEntry) -> Unit = { app -> menuApp = app; menuOpen = true }
    val exitSearch: () -> Unit = {
        searching = false
        query = ""
        focus.clearFocus()
        keyboard?.hide()
    }

    BackHandler {
        when {
            designOpen -> designOpen = false
            airplayInfo -> airplayInfo = false
            hiddenOpen -> hiddenOpen = false
            menuOpen -> menuOpen = false
            folderOpen -> folderOpen = false
            searching -> exitSearch()
            else -> onDismiss()
        }
    }
    LaunchedEffect(searching) {
        if (searching) {
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }
    }

    val glows = remember(p) { Tk.backdropGlows(p) }
    // Zemin: seçili duvar kâğıdının buzlu (bulanık + perdeli) hâli; "Düz" seçiliyse paletten yumuşak ışık lekeleri.
    val wallpaper = com.bivaydi.premium.core.ui.rememberWallpaper(p)
    Box(
        Modifier.fillMaxSize()
            .background(p.background)
            .then(
                if (wallpaper != null) Modifier else Modifier.drawBehind {
                    val centers = listOf(
                        Offset(size.width * 0.12f, size.height * 0.08f),
                        Offset(size.width * 0.88f, size.height * 0.40f),
                        Offset(size.width * 0.40f, size.height * 1.00f),
                    )
                    glows.forEachIndexed { i, c ->
                        drawRect(Brush.radialGradient(listOf(c, Color.Transparent), center = centers[i], radius = size.maxDimension * 0.55f))
                    }
                },
            )
            // Boş alana dokunuş alttaki ekrana geçmesin; aramadayken klavyeyi kapatır.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (searching && query.isEmpty()) exitSearch() else focus.clearFocus()
            },
    ) {
        if (wallpaper != null) {
            com.bivaydi.premium.core.ui.WallpaperBackdrop(
                p, Modifier.matchParentSize(), com.bivaydi.premium.core.ui.WallpaperSurface.Library,
            )
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = Tk.ScreenEdge, end = Tk.ScreenEdge, top = Tk.ScreenEdge, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Solda "⋯" (tasarım seçici), sağda kapat: iki eşit düğme → kapsül tam ortada. Kapsül sınırlı genişlikte
                // (eskiden ekran boyu uzayıp boş bir cam şerit gibi duruyordu); arama açıkken genişler.
                // Sol: "⋯" + (gizli uygulama varsa) kilit → gizli klasör. Sağ kutu aynı genişlikte: kapsül ortada kalır.
                Row(Modifier.width(TouchTarget * 2 + 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundIconButton(Icons.Rounded.MoreHoriz, "Arşiv tasarımı", onClick = { designOpen = true }, size = TouchTarget)
                    if (hiddenApps.isNotEmpty()) RoundIconButton(Icons.Rounded.Lock, "Gizli uygulamalar", onClick = { hiddenOpen = true }, size = TouchTarget)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    val pillMax by androidx.compose.animation.core.animateDpAsState(
                        if (searching) Tk.SearchMaxWidth else Tk.HeaderSearchMaxWidth, appleSpring(), label = "pillWidth",
                    )
                    SearchPill(
                        p = p, query = query, searching = searching,
                        onQuery = { query = it },
                        onActivate = { searching = true },
                        onSubmit = { SearchText.filter(libraryApps.orEmpty(), query).firstOrNull()?.let(launch) },
                        focusRequester = focusRequester,
                        modifier = Modifier.widthIn(max = pillMax).fillMaxWidth(),
                    )
                }
                Box(Modifier.width(TouchTarget * 2 + 8.dp), contentAlignment = Alignment.CenterEnd) {
                    if (searching) {
                        RoundIconButton(Icons.Rounded.Close, "Aramayı kapat", onClick = exitSearch, size = TouchTarget)
                    } else {
                        RoundIconButton(Icons.Rounded.Close, "Uygulama Arşivini kapat", onClick = onDismiss, size = TouchTarget)
                    }
                }
            }
            Crossfade(
                targetState = if (searching) null else design, animationSpec = appleSpring(), label = "appLibraryMode",
                modifier = Modifier.weight(1f),
            ) { mode ->
                val list = libraryApps
                when {
                    list == null -> Placeholder(p, null, "Uygulamalar yükleniyor…", null)
                    list.isEmpty() -> Placeholder(
                        p, Icons.Rounded.Apps, "Başlatılabilir uygulama bulunamadı",
                        "Kurulu uygulamalar burada kategorilere ayrılarak görünür.",
                    )
                    mode == null -> SearchList(p, list, query, badges, onLaunch = launch, onLongPress = showMenu)
                    mode == LibraryDesign.ARCHIVE -> CategoryGrid(
                        p, groups.orEmpty(), badges, onLaunch = launch, onLongPress = showMenu,
                        onOpenFolder = { folderCat = it; folderOpen = true },
                    )
                    mode == LibraryDesign.GRID -> AlphaGridDesign(p, list, badges, launch, showMenu)
                    mode == LibraryDesign.LIST -> ListDesign(p, list, badges, launch, showMenu)
                    mode == LibraryDesign.LAUNCHPAD -> ShelfPagesDesign(p, list, badges, launch, showMenu)
                    else -> ShelvesDesign(p, groups.orEmpty(), badges, launch, showMenu)
                }
            }
        }

        // Klasör sayfası (mini kümeye dokununca): kategorinin tüm uygulamaları.
        AnimatedVisibility(
            visible = folderOpen,
            enter = fadeIn(appleSpring()) + scaleIn(appleSpring(), initialScale = Tk.OpenFromScale),
            exit = fadeOut(appleSpring()) + scaleOut(appleSpring(), targetScale = Tk.OpenFromScale),
        ) {
            val cat = folderCat
            val folderApps = groups?.firstOrNull { it.category == cat }?.apps.orEmpty()
            if (cat != null) FolderSheet(p, cat.title, folderApps, badges, onClose = { folderOpen = false }, onLaunch = launch, onLongPress = showMenu)
        }

        // Uzun basma menüsü.
        AnimatedVisibility(
            visible = menuOpen,
            enter = fadeIn(appleSpring()) + scaleIn(appleSpring(), initialScale = Tk.OpenFromScale),
            exit = fadeOut(appleSpring()) + scaleOut(appleSpring(), targetScale = Tk.OpenFromScale),
        ) {
            val app = menuApp
            if (app != null) {
                AppMenu(
                    p, app,
                    suggested = app.packageName in suggested,
                    hiddenFromSuggestions = app.packageName in hidden,
                    onInfo = { menuOpen = false; AppLibraryRepository.openAppInfo(ctx, app.packageName) },
                    onToggleSuggestion = { hide ->
                        store.setHiddenFromSuggestions(app.packageName, hide)
                        menuOpen = false
                    },
                    onHide = if (app.isWeb) null else ({
                        hiddenStore.setHidden(app.packageName, true)
                        menuOpen = false
                        Toast.makeText(ctx, "${app.label} gizlendi · Ayarlar → Gizlilik ya da kilit simgesi", Toast.LENGTH_SHORT).show()
                    }),
                    onClose = { menuOpen = false },
                )
            }
        }

        // Gizli klasör (PIN'li olabilir) ve AirPlay bilgi sayfası.
        AnimatedVisibility(
            visible = hiddenOpen,
            enter = fadeIn(appleSpring()) + scaleIn(appleSpring(), initialScale = Tk.OpenFromScale),
            exit = fadeOut(appleSpring()) + scaleOut(appleSpring(), targetScale = Tk.OpenFromScale),
        ) {
            HiddenFolderSheet(p, onClose = { hiddenOpen = false }, onLaunch = { a -> hiddenOpen = false; launch(a) })
        }
        AnimatedVisibility(
            visible = airplayInfo,
            enter = fadeIn(appleSpring()) + scaleIn(appleSpring(), initialScale = Tk.OpenFromScale),
            exit = fadeOut(appleSpring()) + scaleOut(appleSpring(), targetScale = Tk.OpenFromScale),
        ) {
            AirPlayInfoSheet(p, onClose = { airplayInfo = false })
        }

        // Tasarım seçici ("⋯"): 5 tasarım, seçili olanda onay işareti; seçim yayla çapraz geçer.
        AnimatedVisibility(
            visible = designOpen,
            enter = fadeIn(appleSpring()) + scaleIn(appleSpring(), initialScale = Tk.OpenFromScale),
            exit = fadeOut(appleSpring()) + scaleOut(appleSpring(), targetScale = Tk.OpenFromScale),
        ) {
            DesignPicker(p, design, onSelect = { store.setDesign(it); designOpen = false }, onClose = { designOpen = false })
        }
    }
}

// ---------------------------------------------------------------- arama kapsülü

@Composable
private fun SearchPill(
    p: ApplePalette,
    query: String,
    searching: Boolean,
    onQuery: (String) -> Unit,
    onActivate: () -> Unit,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(50)
    val hint = p.secondaryLabel
    Row(
        modifier.height(Tk.SearchHeight).glass(p, shape, GlassLevel.Clear, fill = Tk.glass(p))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (searching) runCatching { focusRequester.requestFocus() } else onActivate()
            }
            .padding(start = 24.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (searching) Arrangement.Start else Arrangement.Center,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = hint, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        if (searching) {
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = textStyle(Tk.LargeText, FontWeight.Normal, p.label),
                cursorBrush = SolidColor(p.blue),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text("Uygulama Arşivi", style = textStyle(Tk.LargeText, FontWeight.Normal, hint), maxLines = 1)
                        inner()
                    }
                },
            )
            if (query.isNotEmpty()) {
                Box(
                    Modifier.size(SecondaryTouchTarget).clip(CircleShape).clickable { onQuery("") },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Cancel, "Aramayı temizle", tint = p.tertiaryLabel, modifier = Modifier.size(26.dp)) }
            } else {
                Spacer(Modifier.width(16.dp))
            }
        } else {
            Text("Uygulama Arşivi", style = textStyle(Tk.LargeText, FontWeight.Normal, hint), maxLines = 1)
            Spacer(Modifier.width(16.dp))
        }
    }
}

// ---------------------------------------------------------------- kategori ızgarası

@Composable
private fun CategoryGrid(
    p: ApplePalette,
    groups: List<CategoryGroup>,
    badges: Map<String, Int>,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
    onOpenFolder: (LibraryCategory) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val avail = maxWidth - Tk.ScreenEdge * 2
        val columns = if (!landscape) Tk.PortraitColumns
        else ((avail + Tk.GridGap) / (Tk.CardMinWidth + Tk.GridGap)).toInt().coerceIn(Tk.LandscapeColumnsMin, Tk.LandscapeColumnsMax)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Tk.ScreenEdge, end = Tk.ScreenEdge, top = 8.dp, bottom = Tk.ScreenEdge),
            horizontalArrangement = Arrangement.spacedBy(Tk.GridGap),
            verticalArrangement = Arrangement.spacedBy(Tk.GridGap),
        ) {
            items(groups, key = { it.category.name }) { g ->
                CategoryCard(p, g, badges, onLaunch, onLongPress, onOpenFolder = { onOpenFolder(g.category) })
            }
        }
    }
}

@Composable
private fun CategoryCard(
    p: ApplePalette,
    group: CategoryGroup,
    badges: Map<String, Int>,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
    onOpenFolder: () -> Unit,
) {
    val (large, mini) = remember(group) { CardLayout.split(group.apps) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.fillMaxWidth().aspectRatio(1f).glass(p, CardShape, GlassLevel.Clear, fill = Tk.glass(p))
                .padding(Tk.CardPadding),
            verticalArrangement = Arrangement.spacedBy(Tk.CardIconGap),
        ) {
            for (row in 0..1) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(Tk.CardIconGap)) {
                    for (col in 0..1) {
                        val i = row * 2 + col
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (i == 3 && mini.isNotEmpty()) {
                                MiniCluster(p, mini, badges, onOpenFolder)
                            } else {
                                large.getOrNull(i)?.let { app ->
                                    AppIcon(p, app, badges[app.packageName] ?: 0, onClick = { onLaunch(app) }, onLongClick = { onLongPress(app) })
                                }
                            }
                        }
                    }
                }
            }
        }
        Text(
            group.category.title,
            style = textStyle(Tk.LabelText, FontWeight.Medium, p.label),
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = Tk.CardLabelGap),
        )
    }
}

/** Sağ alt çeyrek: 2×2 küçük simge; tamamı tek dokunma hedefi → klasör sayfası. Rozet = toplam. */
@Composable
private fun MiniCluster(p: ApplePalette, apps: List<AppEntry>, badges: Map<String, Int>, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) Tk.PressedScale else 1f, appleSpring(), label = "miniPress")
    val total = apps.sumOf { badges[it.packageName] ?: 0 }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(16.dp))
                .clickable(interactionSource = interaction, indication = null, onClickLabel = "Klasörü aç", onClick = onOpen)
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (row in 0..1) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (col in 0..1) {
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            apps.getOrNull(row * 2 + col)?.let { IconImage(p, it, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
        BadgeText.format(total)?.let { Badge(p, it, Modifier.align(Alignment.TopEnd).offset(x = Tk.BadgeOffset, y = -Tk.BadgeOffset)) }
    }
}

// ---------------------------------------------------------------- simge, rozet

/** Büyük simge: squircle görüntü, basılıyken hafif küçülür; dokun = aç, uzun bas = menü. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppIcon(p: ApplePalette, app: AppEntry, badge: Int, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) Tk.PressedScale else 1f, appleSpring(), label = "iconPress")
    val haptic = LocalHapticFeedback.current
    Box(modifier.fillMaxSize()) {
        IconImage(
            p, app,
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(IconShape)
                .combinedClickable(
                    interactionSource = interaction, indication = null,
                    onClickLabel = "${app.label} uygulamasını aç",
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
                    onClick = onClick,
                ),
        )
        BadgeText.format(badge)?.let { Badge(p, it, Modifier.align(Alignment.TopEnd).offset(x = Tk.BadgeOffset, y = -Tk.BadgeOffset)) }
    }
}

/** Simge görüntüsü (yüklenene kadar sakin dolgu kutusu; metin/titreme yok). */
@Composable
private fun IconImage(p: ApplePalette, app: AppEntry, modifier: Modifier) {
    if (app.isWeb) { WebGlyph(p, app, modifier); return }
    val img = rememberAppIcon(app)
    if (img != null) {
        Image(img, contentDescription = app.label, modifier = modifier, filterQuality = FilterQuality.Medium)
    } else {
        Box(modifier.clip(IconShape).background(p.surfaceElevated))
    }
}

@Composable
private fun rememberAppIcon(app: AppEntry): ImageBitmap? {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { Tk.IconRenderSize.roundToPx() }
    val state = produceState(initialValue = AppIconCache.peek(app.packageName), app.packageName, px) {
        if (value == null) value = AppIconCache.load(ctx, app, px)
    }
    return state.value
}

/** iOS kırmızı bildirim rozeti (beyaz rakam, kapsül; 99+ sınırı). */
@Composable
private fun Badge(p: ApplePalette, text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = Tk.BadgeHeight).widthIn(min = Tk.BadgeHeight).clip(RoundedCornerShape(50)).background(p.red)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = textStyle(Tk.BadgeText, FontWeight.SemiBold, Color.White), maxLines = 1) }
}

// ---------------------------------------------------------------- arama listesi

@Composable
private fun SearchList(
    p: ApplePalette,
    apps: List<AppEntry>,
    query: String,
    badges: Map<String, Int>,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
) {
    val filtering = SearchText.normalize(query).isNotEmpty()
    val sections = remember(apps) { Alphabet.sections(apps) }
    val results = remember(apps, query) { if (filtering) SearchText.filter(apps, query) else emptyList() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (filtering && results.isEmpty()) {
            Placeholder(p, Icons.Rounded.SearchOff, "“${query.trim()}” için sonuç yok", "Uygulama adını farklı yazmayı deneyin; Türkçe harfler gerekmez.")
        } else LazyColumn(
            Modifier.widthIn(max = Tk.ListMaxWidth).fillMaxSize(),
            contentPadding = PaddingValues(start = Tk.ScreenEdge, end = Tk.ScreenEdge, bottom = Tk.ScreenEdge),
        ) {
            if (filtering) {
                items(results, key = { "a:" + it.packageName }) { app ->
                    SearchRow(p, app, badges[app.packageName] ?: 0, onLaunch, onLongPress)
                }
            } else {
                sections.forEach { (letter, list) ->
                    item(key = "h:$letter") {
                        Text(
                            letter, style = eyebrow(Tk.LabelText, p.secondaryLabel), maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 6.dp),
                        )
                    }
                    items(list, key = { "a:" + it.packageName }) { app ->
                        SearchRow(p, app, badges[app.packageName] ?: 0, onLaunch, onLongPress)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchRow(p: ApplePalette, app: AppEntry, badge: Int, onLaunch: (AppEntry) -> Unit, onLongPress: (AppEntry) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column {
        Row(
            Modifier.fillMaxWidth().height(Tk.ListRowHeight).clip(RoundedCornerShape(16.dp))
                .combinedClickable(
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress(app) },
                    onClick = { onLaunch(app) },
                )
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconImage(p, app, Modifier.size(Tk.ListIcon))
            Text(
                app.label, style = textStyle(Tk.LargeText, FontWeight.Normal, p.label),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            BadgeText.format(badge)?.let { Badge(p, it) }
        }
        Box(Modifier.fillMaxWidth().padding(start = 8.dp + Tk.ListIcon + 16.dp).height(1.dp).background(p.separator))
    }
}

// ---------------------------------------------------------------- klasör sayfası

@Composable
private fun FolderSheet(
    p: ApplePalette,
    title: String,
    apps: List<AppEntry>,
    badges: Map<String, Int>,
    onClose: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Tk.scrim(p))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = Tk.FolderMaxWidth).fillMaxWidth(0.86f).fillMaxHeight(0.84f)
                .glass(p, SheetShape, GlassLevel.Thick)
                // Sayfanın içine dokunuş kapatmasın.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, style = textStyle(Tk.LargeText, FontWeight.SemiBold, p.label),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                RoundIconButton(Icons.Rounded.Close, "Klasörü kapat", onClose, size = TouchTarget)
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(Tk.FolderCell),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                items(apps, key = { it.packageName }) { app ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(Tk.FolderIcon)) {
                            AppIcon(p, app, badges[app.packageName] ?: 0, onClick = { onLaunch(app) }, onLongClick = { onLongPress(app) })
                        }
                        Text(
                            app.label, style = textStyle(Tk.LabelText, FontWeight.Medium, p.label),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- uzun basma menüsü

@Composable
private fun AppMenu(
    p: ApplePalette,
    app: AppEntry,
    suggested: Boolean,
    hiddenFromSuggestions: Boolean,
    onInfo: () -> Unit,
    onToggleSuggestion: (hide: Boolean) -> Unit,
    onClose: () -> Unit,
    /** "Gizle" (yalnız bu başlatıcıda); web kutucuklarında null. */
    onHide: (() -> Unit)? = null,
) {
    Box(
        Modifier.fillMaxSize().background(Tk.scrim(p))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(Tk.MenuWidth).glass(p, CardShape, GlassLevel.Thick)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Row(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                IconImage(p, app, Modifier.size(Tk.ListIcon))
                Text(
                    app.label, style = textStyle(Tk.LargeText, FontWeight.SemiBold, p.label),
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
            if (!app.isWeb) {
                MenuDivider(p)
                MenuRow(p, "Uygulama bilgisi", Icons.Rounded.Info, p.label, onInfo)
            }
            when {
                suggested -> {
                    MenuDivider(p)
                    MenuRow(p, "Öneriden kaldır", Icons.Rounded.RemoveCircleOutline, p.red) { onToggleSuggestion(true) }
                }
                hiddenFromSuggestions -> {
                    MenuDivider(p)
                    MenuRow(p, "Önerilere geri al", Icons.Rounded.AddCircleOutline, p.blue) { onToggleSuggestion(false) }
                }
            }
            if (onHide != null) {
                MenuDivider(p)
                MenuRow(p, "Gizle", Icons.Rounded.Lock, p.label, onHide)
            }
        }
    }
}

@Composable
private fun MenuRow(p: ApplePalette, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(TouchTarget).clickable(onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = textStyle(Tk.LabelText, FontWeight.Medium, tint), maxLines = 1, modifier = Modifier.weight(1f))
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun MenuDivider(p: ApplePalette) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.separator))
}

// ---------------------------------------------------------------- boş / yükleniyor

@Composable
private fun Placeholder(p: ApplePalette, icon: androidx.compose.ui.graphics.vector.ImageVector?, title: String, detail: String?) {
    Column(
        Modifier.fillMaxSize().padding(Tk.ScreenEdge),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        if (icon != null) StatusGlyph(icon, p.blue, 88.dp)
        Text(title, style = textStyle(Tk.LargeText, FontWeight.SemiBold, if (icon == null) p.secondaryLabel else p.label), maxLines = 2, textAlign = TextAlign.Center)
        if (detail != null) Text(detail, style = textStyle(Tk.LabelText, FontWeight.Normal, p.secondaryLabel), textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------- web kutucuğu simgesi

/**
 * Kurulu olmayan web kutucuğu: resmî logo yerine sade, paletten renkli squircle + yuvarlak uçlu simge
 * (YouTube: oynat, YouTube Music: nota, Google Chrome: küre). Anlam renkleri (kırmızı/turuncu/yeşil) kullanılmaz.
 */
@Composable
private fun WebGlyph(p: ApplePalette, app: AppEntry, modifier: Modifier) {
    val (icon, tint) = when (app.webTarget) {
        WebApps.YOUTUBE -> Icons.Rounded.PlayArrow to p.indigo
        WebApps.YOUTUBE_MUSIC -> Icons.Rounded.MusicNote to p.pink
        MusicTile.TARGET -> Icons.Rounded.LibraryMusic to p.purple
        PhoneTiles.PHONE -> Icons.Rounded.Call to p.green
        PhoneTiles.CONTACTS -> Icons.Rounded.Contacts to p.gray
        AirPlayReceivers.TARGET -> Icons.Rounded.Cast to p.teal
        else -> Icons.Rounded.Public to p.blue
    }
    BoxWithConstraints(
        modifier.clip(IconShape).background(Brush.verticalGradient(listOf(tint, tint.copy(red = tint.red * 0.78f, green = tint.green * 0.78f, blue = tint.blue * 0.78f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = app.label, tint = Color.White, modifier = Modifier.size(minOf(maxWidth, maxHeight) * 0.56f))
    }
}

// ---------------------------------------------------------------- ortak: simge hücresi

/** Simge + altında tek satır ad (Izgara, Dock Rafı, Kategori Sütunları). Tüm hücre değil simge dokunulur (≥64dp). */
@Composable
private fun IconCell(
    p: ApplePalette,
    app: AppEntry,
    badge: Int,
    icon: androidx.compose.ui.unit.Dp,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Tk.CardLabelGap)) {
        Box(Modifier.size(icon)) {
            AppIcon(p, app, badge, onClick = { onLaunch(app) }, onLongClick = { onLongPress(app) })
        }
        Text(
            app.label, style = textStyle(Tk.LabelText, FontWeight.Medium, p.label),
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.width(icon + 32.dp),
        )
    }
}

// ---------------------------------------------------------------- 2: Izgara (A–Z)

@Composable
private fun AlphaGridDesign(
    p: ApplePalette,
    apps: List<AppEntry>,
    badges: Map<String, Int>,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
) {
    val sections = remember(apps) { Alphabet.sections(apps) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(Tk.GridCell),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Tk.ScreenEdge, end = Tk.ScreenEdge, top = 8.dp, bottom = Tk.ScreenEdge),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        sections.forEach { (letter, list) ->
            item(key = "h:$letter", span = { GridItemSpan(maxLineSpan) }) { SectionHeader(p, letter) }
            items(list, key = { "g:" + it.packageName }) { app ->
                IconCell(p, app, badges[app.packageName] ?: 0, Tk.GridIcon, onLaunch, onLongPress)
            }
        }
    }
}

/** Bölüm başlığı: küçük büyük-harf etiket + 1px ayırıcı. */
@Composable
private fun SectionHeader(p: ApplePalette, title: String) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), style = eyebrow(Tk.LabelText, p.secondaryLabel), maxLines = 1, modifier = Modifier.padding(start = 4.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.separator))
    }
}

// ---------------------------------------------------------------- 3: Liste

@Composable
private fun ListDesign(
    p: ApplePalette,
    apps: List<AppEntry>,
    badges: Map<String, Int>,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
) {
    val sections = remember(apps) { Alphabet.sections(apps) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = Tk.FolderMaxWidth).fillMaxSize(),
            contentPadding = PaddingValues(start = Tk.ScreenEdge, end = Tk.ScreenEdge, bottom = Tk.ScreenEdge),
        ) {
            sections.forEach { (letter, list) ->
                item(key = "h:$letter") { SectionHeader(p, letter) }
                items(list, key = { "l:" + it.packageName }) { app ->
                    ListRow(p, app, badges[app.packageName] ?: 0, onLaunch, onLongPress)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListRow(p: ApplePalette, app: AppEntry, badge: Int, onLaunch: (AppEntry) -> Unit, onLongPress: (AppEntry) -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val category = remember(app) { if (app.isWeb) LibraryCategory.INTERNET.title else AppCategorizer.categorize(app).title }
    val size by produceState(AppLibraryRepository.peekSize(app.packageName), app.packageName) {
        if (!app.isWeb && value == null) value = AppLibraryRepository.installSize(ctx, app.packageName)
    }
    Column {
    Row(
        Modifier.fillMaxWidth().height(Tk.ListRowHeight).clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress(app) },
                onClick = { onLaunch(app) },
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconImage(p, app, Modifier.size(Tk.ListIcon))
        Text(
            app.label, style = textStyle(Tk.LargeText, FontWeight.Normal, p.label),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        BadgeText.format(badge)?.let { Badge(p, it) }
        Text(
            category, style = textStyle(Tk.LabelText, FontWeight.Medium, p.secondaryLabel),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(Tk.ListMetaWidth),
        )
        Text(
            if (app.isWeb) "Web" else SizeText.format(size) ?: "",
            style = textStyle(Tk.LabelText, FontWeight.Medium, p.tertiaryLabel), textAlign = TextAlign.End,
            maxLines = 1, modifier = Modifier.width(96.dp),
        )
    }
    Box(Modifier.fillMaxWidth().padding(start = 8.dp + Tk.ListIcon + 16.dp).height(1.dp).background(p.separator))
    }
}

// ---------------------------------------------------------------- 4: Dock Rafı (Launchpad)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfPagesDesign(
    p: ApplePalette,
    apps: List<AppEntry>,
    badges: Map<String, Int>,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val cols = if (landscape) Tk.ShelfColumns else Tk.ShelfColumnsPortrait
        val rows = if (landscape) Tk.ShelfRows else Tk.ShelfRowsPortrait
        val sorted = remember(apps) { Alphabet.sorted(apps) }
        val pages = remember(sorted, cols, rows) { ShelfPaging.pages(sorted, cols * rows) }
        val pager = rememberPagerState(pageCount = { pages.size })
        val scope = rememberCoroutineScope()
        val dotsH = Tk.PageDotTouch + 8.dp
        // Hücre: kalan yükseklik / satır; simge hücreye sığar (etiket + boşluk düşülür), en çok ShelfIcon.
        val cellH = (maxHeight - dotsH - Tk.ScreenEdge) / rows
        val icon = minOf(Tk.ShelfIcon, cellH - 44.dp).coerceAtLeast(TouchTarget)
        Column(Modifier.fillMaxSize()) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f)) { page ->
                val list = pages[page]
                Column(Modifier.fillMaxSize().padding(horizontal = Tk.ScreenEdge)) {
                    for (r in 0 until rows) {
                        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            for (c in 0 until cols) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    list.getOrNull(r * cols + c)?.let { app ->
                                        IconCell(p, app, badges[app.packageName] ?: 0, icon, onLaunch, onLongPress)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // Sayfa noktaları (dokunulabilir; seçili = etiket rengi, diğerleri soluk).
            Row(
                Modifier.fillMaxWidth().height(dotsH).padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (pages.size > 1) pages.indices.forEach { i ->
                    val on = i == pager.currentPage
                    val a by animateFloatAsState(if (on) 1f else 0.3f, appleSpring(), label = "dot")
                    Box(
                        Modifier.size(Tk.PageDotTouch).clip(CircleShape)
                            .clickable(onClickLabel = "Sayfa ${i + 1}") { scope.launch { pager.animateScrollToPage(i) } },
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size(Tk.PageDot).graphicsLayer { alpha = a }.clip(CircleShape).background(p.label)) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 5: Kategori Sütunları (tvOS rafları)

@Composable
private fun ShelvesDesign(
    p: ApplePalette,
    groups: List<CategoryGroup>,
    badges: Map<String, Int>,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = Tk.ScreenEdge),
        verticalArrangement = Arrangement.spacedBy(Tk.RowGap),
    ) {
        items(groups, key = { "s:" + it.category.name }) { g ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.padding(horizontal = Tk.ScreenEdge), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.category.title, style = textStyle(Tk.LargeText, FontWeight.SemiBold, p.label), maxLines = 1, modifier = Modifier.weight(1f))
                    Text("${g.apps.size}", style = textStyle(Tk.LabelText, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Tk.ScreenEdge),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(g.apps, key = { g.category.name + ":" + it.packageName }) { app ->
                        IconCell(p, app, badges[app.packageName] ?: 0, Tk.RowIcon, onLaunch, onLongPress)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- tasarım seçici

@Composable
private fun DesignPicker(p: ApplePalette, current: LibraryDesign, onSelect: (LibraryDesign) -> Unit, onClose: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Tk.scrim(p))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(Tk.PickerWidth).glass(p, CardShape, GlassLevel.Thick)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Text(
                "ARŞİV TASARIMI", style = eyebrow(MinLabelSize, p.secondaryLabel), maxLines = 1,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp),
            )
            LibraryDesign.entries.forEachIndexed { i, d ->
                if (i > 0) MenuDivider(p)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Tk.PickerRowHeight).clickable { onSelect(d) }.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(d.title, style = textStyle(Tk.LabelText, FontWeight.SemiBold, p.label), maxLines = 1)
                        Text(d.subtitle, style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (d == current) Icon(Icons.Rounded.Check, contentDescription = "Seçili", tint = p.blue, modifier = Modifier.size(26.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
