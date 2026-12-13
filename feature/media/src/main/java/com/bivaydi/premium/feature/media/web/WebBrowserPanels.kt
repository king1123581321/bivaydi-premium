package com.bivaydi.premium.feature.media.web

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.AppLibraryTokens
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.WebBrowserTokens
import com.bivaydi.premium.core.ui.WebPageTokens
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.rememberButtonTokens
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.delay

/** Katman zemini: dokunuşu yutan karartma (dışına dokununca [onDismiss]). */
@Composable
internal fun BoxScope.BrowserScrim(onDismiss: () -> Unit) {
    val p = LocalApplePalette.current
    Box(
        Modifier.matchParentSize().background(AppLibraryTokens.scrim(p))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    )
}

/** Safari'deki sekme düğmesi: çerçeveli kare içinde sekme sayısı (64dp dokunma). */
@Composable
internal fun TabCountButton(count: Int, onClick: () -> Unit) {
    val t = rememberButtonTokens(ButtonRole.Secondary)
    Box(
        Modifier.size(WebPageTokens.ButtonSize).styledButton(ButtonRole.Secondary, CircleShape, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(WebBrowserTokens.CountBox).border(2.dp, t.content, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("$count", style = textStyle(MinLabelSize, FontWeight.SemiBold, t.content), maxLines = 1) }
    }
}

// ---------------------------------------------------------------- sekme ızgarası

/** iOS Safari sekme ızgarası: kartlar (alan adı monogramı + başlık + kapat), altta "+", sayı ve "Bitti". */
@Composable
internal fun TabsOverlay(
    tabs: WebTabsState,
    onSelect: (Long) -> Unit,
    onClose: (Long) -> Unit,
    onNew: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    Column(
        modifier.appleMaterial(p, WebBrowserTokens.SheetCorner)
            // Sayfanın boş yerine dokunmak katmanı kapatmaz (yalnız dışındaki karartma kapatır).
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(WebBrowserTokens.ScreenEdge),
        verticalArrangement = Arrangement.spacedBy(WebBrowserTokens.GridGap),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(WebBrowserTokens.TabCardMinWidth),
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(WebBrowserTokens.GridGap),
            verticalArrangement = Arrangement.spacedBy(WebBrowserTokens.GridGap),
        ) {
            items(tabs.tabs, key = { it.id }) { tab ->
                TabCard(tab, selected = tab.id == tabs.selectedId, onClick = { onSelect(tab.id) }, onClose = { onClose(tab.id) })
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Icons.Rounded.Add, "Yeni sekme", onNew, enabled = tabs.canAdd)
            Spacer(Modifier.width(16.dp))
            Text(
                if (tabs.canAdd) "${tabs.tabs.size} sekme" else "En çok ${WebTabs.MAX_TABS} sekme açık kalabilir",
                style = textStyle(WebPageTokens.TitleText, FontWeight.Medium, if (tabs.canAdd) p.secondaryLabel else p.orange),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            PillButton("Bitti", onDone, primary = true, modifier = Modifier.height(TouchTarget))
        }
    }
}

@Composable
private fun TabCard(tab: WebTab, selected: Boolean, onClick: () -> Unit, onClose: () -> Unit) {
    val p = LocalApplePalette.current
    val shape = ContinuousRoundedShape(WebBrowserTokens.TabCardCorner)
    val host = WebTabs.host(tab.url)
    val title = tab.title.ifBlank { host.ifBlank { "Yeni sekme" } }
    Column(
        Modifier.fillMaxWidth().height(WebBrowserTokens.TabCardHeight).clip(shape).background(p.surfaceElevated)
            .border(if (selected) WebBrowserTokens.SelectedRing else 1.dp, if (selected) p.blue else p.border, shape)
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().height(TouchTarget).padding(start = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title, style = textStyle(WebPageTokens.TitleText, FontWeight.SemiBold, p.label),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            // Kapat: 64dp dokunma alanı, küçük görünür daire.
            Box(Modifier.size(TouchTarget).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(p.fill), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Sekmeyi kapat", tint = p.secondaryLabel, modifier = Modifier.size(20.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.separator))
        Column(
            Modifier.fillMaxWidth().weight(1f).background(p.surface),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(WebBrowserTokens.Monogram).clip(ContinuousRoundedShape(20.dp)).background(p.fill),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    host.firstOrNull()?.uppercaseChar()?.toString() ?: "·",
                    style = displayNumber(WebBrowserTokens.HeadlineText, FontWeight.SemiBold, p.secondaryLabel), maxLines = 1,
                )
            }
            Text(
                host, style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp, start = 16.dp, end = 16.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- ⋯ menüsü

internal enum class BrowserAction { NEW_TAB, TABS, DOWNLOADS, FIND, SHARE, COPY, CLEAR_HISTORY }

/** ⋯ menüsü (iOS bağlam menüsü): cam liste, 64dp satırlar; "Masaüstü sitesi" anahtarlı. */
@Composable
internal fun BrowserMenu(
    tabCount: Int,
    canAddTab: Boolean,
    desktop: Boolean,
    onDesktop: (Boolean) -> Unit,
    onAction: (BrowserAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    Column(
        modifier.width(WebBrowserTokens.MenuWidth).heightIn(max = WebBrowserTokens.MenuMaxHeight)
            .appleMaterial(p, WebBrowserTokens.SheetCorner).verticalScroll(rememberScrollState()),
    ) {
        MenuRow(Icons.Rounded.Add, "Yeni sekme", enabled = canAddTab) { onAction(BrowserAction.NEW_TAB) }
        MenuRow(Icons.Rounded.Web, "Sekmeler", value = "$tabCount") { onAction(BrowserAction.TABS) }
        MenuRow(Icons.Rounded.Download, "İndirilenler") { onAction(BrowserAction.DOWNLOADS) }
        MenuDivider()
        MenuRow(Icons.Rounded.Computer, "Masaüstü sitesi", trailing = { CupertinoSwitch(desktop, onDesktop) }) { onDesktop(!desktop) }
        MenuRow(Icons.Rounded.Search, "Sayfada bul") { onAction(BrowserAction.FIND) }
        MenuRow(Icons.Rounded.Share, "Paylaş") { onAction(BrowserAction.SHARE) }
        MenuRow(Icons.Rounded.ContentCopy, "Adresi kopyala") { onAction(BrowserAction.COPY) }
        MenuDivider()
        MenuRow(Icons.Rounded.DeleteSweep, "Geçmişi temizle", tint = p.red, divider = false) { onAction(BrowserAction.CLEAR_HISTORY) }
    }
}

@Composable
private fun MenuDivider() {
    val p = LocalApplePalette.current
    Box(Modifier.fillMaxWidth().height(8.dp).background(p.fill))
}

@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String? = null,
    tint: Color? = null,
    enabled: Boolean = true,
    divider: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalApplePalette.current
    val fg = when { !enabled -> p.tertiaryLabel; tint != null -> tint; else -> p.label }
    Column {
        Row(
            Modifier.fillMaxWidth().height(WebBrowserTokens.MenuRowHeight)
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(label, style = textStyle(WebPageTokens.TitleText, FontWeight.Medium, fg), maxLines = 1, modifier = Modifier.weight(1f))
            value?.let { Text(it, style = textStyle(WebPageTokens.TitleText, FontWeight.Medium, p.secondaryLabel), maxLines = 1) }
            if (trailing != null) trailing() else Icon(icon, null, tint = fg, modifier = Modifier.size(24.dp))
        }
        if (divider) Box(Modifier.fillMaxWidth().padding(start = 24.dp).height(1.dp).background(p.separator))
    }
}

// ---------------------------------------------------------------- sayfada bul

/** Üst çubuğun yerine geçen bul çubuğu: arama alanı · "2/7" · önceki/sonraki · Bitti. */
@Composable
internal fun FindBar(state: WebPageState, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) { delay(200); state.find(query) }
    Row(
        modifier.fillMaxWidth().height(WebPageTokens.BarHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WebPageTokens.BarGap),
    ) {
        val shape = RoundedCornerShape(50)
        BasicTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            textStyle = textStyle(WebPageTokens.TitleText, FontWeight.Medium, p.label),
            cursorBrush = SolidColor(p.blue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrect = false),
            keyboardActions = KeyboardActions(onSearch = { state.findNext(true) }),
            modifier = Modifier.weight(1f).height(WebPageTokens.BarHeight).focusRequester(focus),
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxSize().glass(p, shape, GlassLevel.Regular, fill = p.fill).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = p.secondaryLabel, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text("Sayfada bul", style = textStyle(WebPageTokens.TitleText, FontWeight.Normal, p.tertiaryLabel), maxLines = 1)
                        }
                        inner()
                    }
                    if (query.isNotEmpty()) {
                        Text(
                            if (state.findCount == 0) "Eşleşme yok" else "${state.findIndex}/${state.findCount}",
                            style = textStyle(WebPageTokens.LabelText, FontWeight.Medium, p.secondaryLabel), maxLines = 1,
                        )
                    }
                }
            },
        )
        RoundIconButton(Icons.Rounded.KeyboardArrowUp, "Önceki", { state.findNext(false) }, size = WebPageTokens.ButtonSize, enabled = state.findCount > 0)
        RoundIconButton(Icons.Rounded.KeyboardArrowDown, "Sonraki", { state.findNext(true) }, size = WebPageTokens.ButtonSize, enabled = state.findCount > 0)
        PillButton("Bitti", { state.clearFind(); onDone() }, primary = true, modifier = Modifier.height(TouchTarget))
    }
}

// ---------------------------------------------------------------- indirilenler

/** İndirilenler: aç / sil / klasörü göster. APK dosyaları yalnız listelenir (uyarı rozeti; "Aç" yok, kurulum yok). */
@Composable
internal fun DownloadsOverlay(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<DownloadItem>?>(null) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(tick) {
        items = WebDownloads.list(ctx)
        // Süren indirme varsa ilerleme saniyede bir tazelenir.
        if (items.orEmpty().any { it.status == DownloadItem.Status.RUNNING || it.status == DownloadItem.Status.PENDING }) {
            delay(1_000); tick++
        }
    }
    Column(
        modifier.appleMaterial(p, WebBrowserTokens.SheetCorner)
            // Sayfanın boş yerine dokunmak katmanı kapatmaz (yalnız dışındaki karartma kapatır).
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(WebBrowserTokens.ScreenEdge),
        verticalArrangement = Arrangement.spacedBy(WebBrowserTokens.GridGap),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text("İndirilenler", style = textStyle(WebBrowserTokens.HeadlineText, FontWeight.SemiBold, p.label), maxLines = 1)
                Text(
                    "İndirilenler › ${WebDownloads.FOLDER}", style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            PillButton("Klasörü göster", { WebDownloads.showFolder(ctx) }, modifier = Modifier.height(TouchTarget))
            PillButton("Bitti", onDone, primary = true, modifier = Modifier.height(TouchTarget))
        }
        val list = items
        when {
            list == null -> Box(Modifier.fillMaxWidth().weight(1f))
            list.isEmpty() -> Column(
                Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                StatusGlyph(Icons.Rounded.Download, p.blue)
                Text("Henüz indirme yok", style = textStyle(WebBrowserTokens.HeadlineText, FontWeight.SemiBold, p.label))
                Text(
                    "Sayfalardan indirdiğiniz dosyalar İndirilenler › ${WebDownloads.FOLDER} klasörüne kaydedilir.",
                    style = textStyle(WebPageTokens.TitleText, FontWeight.Normal, p.secondaryLabel),
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item {
                    GroupedSection(modifier = Modifier.widthIn(max = WebBrowserTokens.ListMaxWidth).fillMaxWidth()) {
                        list.forEachIndexed { i, d ->
                            DownloadRow(
                                d, divider = i < list.lastIndex,
                                onOpen = { WebDownloads.open(ctx, d) },
                                onDelete = { WebDownloads.remove(ctx, d.id); tick++ },
                            )
                        }
                    }
                }
                if (list.any { it.apk }) item {
                    Text(
                        "APK dosyaları otomatik kurulmaz. Kurmak isterseniz Dosyalar uygulamasından, yalnız güvendiğiniz kaynaklar için açın.",
                        style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel),
                        modifier = Modifier.widthIn(max = WebBrowserTokens.ListMaxWidth).fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadRow(d: DownloadItem, divider: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val p = LocalApplePalette.current
    val status = when (d.status) {
        DownloadItem.Status.PENDING -> "Sırada"
        DownloadItem.Status.RUNNING -> "İndiriliyor %${(d.progress * 100).toInt()}"
        DownloadItem.Status.PAUSED -> "Bekliyor (bağlantı)"
        DownloadItem.Status.DONE -> "Tamamlandı"
        DownloadItem.Status.FAILED -> "İndirilemedi"
    }
    val sub = listOfNotNull(status, DownloadNames.sizeText(d.totalBytes)).joinToString(" · ")
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(
                if (d.apk) Icons.Rounded.Android else Icons.Rounded.Description,
                when { d.apk -> p.orange; d.status == DownloadItem.Status.FAILED -> p.red; else -> p.blue }, 40.dp,
            )
            Column(Modifier.weight(1f)) {
                Text(d.title, style = textStyle(WebPageTokens.TitleText, FontWeight.Medium, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    sub, style = textStyle(MinLabelSize, FontWeight.Normal, if (d.status == DownloadItem.Status.FAILED) p.red else p.secondaryLabel),
                    maxLines = 1,
                )
                if (d.status == DownloadItem.Status.RUNNING) {
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.fill)) {
                        Box(Modifier.fillMaxWidth(d.progress).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(p.blue))
                    }
                }
            }
            if (d.apk) StatusBadge("APK · kurulmaz", p.orange)
            else if (d.status == DownloadItem.Status.DONE) PillButton("Aç", onOpen, modifier = Modifier.height(TouchTarget))
            RoundIconButton(Icons.Rounded.Delete, "Sil", onDelete, tint = p.red)
        }
        if (divider) Box(Modifier.fillMaxWidth().padding(start = 72.dp).height(1.dp).background(p.separator))
    }
}

// ---------------------------------------------------------------- bildirimler

/** İndirme başladı / APK uyarısı kapsülü (üst ortada; kendiliğinden kapanır). */
@Composable
internal fun BoxScope.DownloadNoticeHost(onShowDownloads: () -> Unit) {
    val p = LocalApplePalette.current
    val notice by WebDownloads.notice.collectAsState()
    val n = notice
    LaunchedEffect(n) {
        if (n == null) return@LaunchedEffect
        delay(if (n.apk) WebBrowserTokens.ApkNoticeMs else WebBrowserTokens.NoticeMs)
        WebDownloads.clearNotice()
    }
    AnimatedVisibility(
        visible = n != null,
        enter = fadeIn(com.bivaydi.premium.core.ui.appleSpring()) + scaleIn(com.bivaydi.premium.core.ui.appleSpring(), initialScale = 0.96f),
        exit = fadeOut(com.bivaydi.premium.core.ui.appleSpring()) + scaleOut(com.bivaydi.premium.core.ui.appleSpring(), targetScale = 0.96f),
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
    ) {
        val v = n ?: return@AnimatedVisibility
        val tint = when { v.failed -> p.red; v.apk -> p.orange; v.info -> p.green; else -> p.blue }
        Row(
            Modifier.widthIn(max = WebBrowserTokens.NoticeMaxWidth).appleMaterial(p, 28.dp)
                .then(if (v.info) Modifier else Modifier.clickable(onClick = onShowDownloads))
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                when { v.info -> Icons.Rounded.Check; v.apk || v.failed -> Icons.Rounded.WarningAmber; else -> Icons.Rounded.Download },
                null, tint = tint, modifier = Modifier.size(26.dp),
            )
            Column(Modifier.weight(1f, fill = false)) {
                if (!v.info) {
                    Text(
                        when { v.failed -> "İndirilemedi"; v.apk -> "APK indiriliyor · otomatik kurulmaz"; else -> "İndiriliyor" },
                        style = eyebrow(MinLabelSize, tint), maxLines = 1,
                    )
                }
                Text(
                    if (v.apk) "${v.fileName} — yalnız güvendiğiniz kaynaklardan kurun" else v.fileName,
                    style = textStyle(WebPageTokens.TitleText, FontWeight.Medium, p.label), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Google "güvenli olmayan tarayıcı" engeli: açıklama + "Chrome'da aç". Parola bu uygulamaya girmez; Chrome'da açılan oturum
 * Chrome'a aittir (WebView çerezleriyle paylaşılmaz).
 */
@Composable
internal fun GoogleBlockedCard(pageUrl: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val chrome = remember { GoogleSignIn.chromeInstalled(ctx) }
    Column(
        modifier.widthIn(max = WebBrowserTokens.NoticeMaxWidth).appleMaterial(p, WebBrowserTokens.SheetCorner)
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(Icons.Rounded.Lock, p.orange, 44.dp)
            Text(
                "Google bu tarayıcıda oturum açmaya izin vermedi",
                style = textStyle(WebBrowserTokens.HeadlineText, FontWeight.SemiBold, p.label), maxLines = 2,
            )
        }
        Text(
            "Google, uygulamalara gömülü tarayıcılarda oturum açmayı güvenlik nedeniyle engelleyebilir. " +
                (if (chrome) "Chrome'da oturum açabilirsiniz" else "Cihazdaki tarayıcıda oturum açabilirsiniz") +
                "; parolanız bu uygulamaya girmez.",
            style = textStyle(WebPageTokens.TitleText, FontWeight.Normal, p.secondaryLabel),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(
                if (chrome) "Chrome'da aç" else "Tarayıcıda aç",
                { GoogleSignIn.openInChrome(ctx, GoogleSignIn.chromeTarget(pageUrl)) },
                primary = true, modifier = Modifier.height(TouchTarget),
            )
            PillButton("Kapat", onDismiss, modifier = Modifier.height(TouchTarget))
        }
    }
}

