package com.bivaydi.premium.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Duvar kâğıdı" seçici (Ana ekranı düzenle → Görünüm): koleksiyon seçimi ("Özgün" · "HMI Kit"), 16:9 büyük küçük
 * resimler (yatay kaydırma, adı altında, seçilide mavi halka + onay), basınca yayla küçülme; altında "Otomatik
 * gece/gündüz" anahtarı ve tema satırı. HMI Kit gündüz/gece çiftleri tek küçük resimdir: arayüzün tonuna uyan üye
 * gösterilir, otomatik eş seçimi öbürünü getirir. [footer] = ekrandaki duvar kâğıdına bağlı ek satır (ör. önerilen kadran).
 * Yazılar: 17sp satır başlığı, 14sp ad/açıklama (diyalogla aynı kademeler).
 */
@Composable
fun WallpaperPicker(
    p: ApplePalette,
    modifier: Modifier = Modifier,
    footer: @Composable (shown: WallpaperInfo?) -> Unit = {},
) {
    val store = rememberWallpaperStore()
    val selected by store.selected.collectAsState()
    val auto by store.autoDayNight.collectAsState()
    val catalog = store.catalog
    val widthPx = with(LocalDensity.current) { WallpaperTokens.ThumbWidth.roundToPx() }
    DisposableEffect(Unit) { onDispose { store.releaseThumbnails() } }
    val shown = catalog.effective(selected, auto, p.dark)
    val collections = catalog.collections
    var collection by rememberSaveable {
        mutableStateOf(catalog.info(selected)?.collection ?: collections.firstOrNull() ?: WallpaperInfo.ORIGINAL)
    }
    val entries: List<WallpaperInfo?> = remember(catalog, collection, p.dark) {
        val items = catalog.pickerItems(collection, p.dark)
        if (collection == WallpaperInfo.ORIGINAL) listOf<WallpaperInfo?>(null) + items else items
    }

    CompositionLocalProvider(LocalApplePalette provides p) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Duvar kâğıdı", style = textStyle(17.sp, FontWeight.SemiBold, p.label), modifier = Modifier.weight(1f))
                // Otomatik eş devredeyse ekranda olan açıkça yazılır (seçilen küçük resim ile ekran farklı olabilir).
                if (shown != null && shown.id != selected && shown.collection == WallpaperInfo.ORIGINAL) {
                    Text(
                        (if (p.dark) "Gece eşi: " else "Gündüz eşi: ") + shown.name,
                        style = textStyle(WallpaperTokens.LabelText, FontWeight.Medium, p.secondaryLabel), maxLines = 1,
                    )
                }
            }
            if (collections.size > 1) {
                CupertinoSegmented(
                    options = collections,
                    selected = collections.indexOf(collection).coerceAtLeast(0),
                    onSelect = { i -> collections.getOrNull(i)?.let { collection = it } },
                )
            }
            key(collection) {
                val start = entries.indexOfFirst { w -> if (w == null) selected == WallpaperStore.NONE else catalog.isSelected(w, selected) }
                    .coerceAtLeast(0)
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
                LazyRow(
                    state = listState,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(WallpaperTokens.ThumbGap),
                ) {
                    items(entries, key = { it?.id ?: WallpaperStore.NONE }) { w ->
                        val id = w?.id ?: WallpaperStore.NONE
                        val isSel = if (w == null) selected == WallpaperStore.NONE else catalog.isSelected(w, selected)
                        WallpaperThumb(p, w, isSel, widthPx, store) { store.select(id) }
                    }
                }
            }
            if (collection != WallpaperInfo.ORIGINAL) {
                Text(
                    "Her tema bir gündüz ve gece çiftidir; görünüm değişince eşine yumuşakça geçer.",
                    style = textStyle(WallpaperTokens.LabelText, FontWeight.Medium, p.secondaryLabel), maxLines = 2,
                )
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = TouchTarget).appleMaterial(p, 22.dp)
                    .clickable { store.setAutoDayNight(!auto) }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Otomatik gece/gündüz", style = textStyle(17.sp, FontWeight.Medium, p.label), maxLines = 1)
                    Text(
                        "Gündüz görünümünde açık, gecede koyu eşi gösterilir.",
                        style = textStyle(WallpaperTokens.LabelText, FontWeight.Medium, p.secondaryLabel), maxLines = 2,
                    )
                }
                CupertinoSwitch(auto, store::setAutoDayNight)
            }
            ThemeFollowRow(p, store, shown)
            footer(shown)
        }
    }
}

/**
 * "Tema duvar kâğıdını izlesin": vurgu, kart/cam tonu ve kontrast duvar kâğıdından (anlam renkleri değişmez). Açıkken
 * temanın önerdiği tuş stili gösterilir; "Uygula" ile seçilir (kendiliğinden değiştirilmez).
 */
@Composable
private fun ThemeFollowRow(p: ApplePalette, store: WallpaperStore, shown: WallpaperInfo?) {
    val follow by store.followTheme.collectAsState()
    val styles = rememberButtonStyleStore()
    val current by styles.style.collectAsState()
    val suggested = shown?.theme?.buttonStyle?.let { id -> ButtonStyle.entries.firstOrNull { it.id == id } }
    Row(
        Modifier.fillMaxWidth().heightIn(min = TouchTarget).appleMaterial(p, 22.dp)
            .clickable { store.setFollowTheme(!follow) }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(p.blue).border(2.dp, p.indigo, CircleShape))
        Column(Modifier.weight(1f)) {
            Text("Tema duvar kâğıdını izlesin", style = textStyle(17.sp, FontWeight.Medium, p.label), maxLines = 1)
            Text(
                if (follow && suggested != null && suggested != current) "Önerilen tuş stili: ${suggested.title}"
                else "Vurgu, kart ve cam tonu duvar kâğıdından gelir. Yeşil, turuncu ve kırmızının anlamı değişmez.",
                style = textStyle(WallpaperTokens.LabelText, FontWeight.Medium, p.secondaryLabel), maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (follow && suggested != null && suggested != current) {
            PillButton("Uygula", onClick = { styles.select(suggested) }, modifier = Modifier.heightIn(min = SecondaryTouchTarget))
        }
        CupertinoSwitch(follow, store::setFollowTheme)
    }
}

@Composable
private fun WallpaperThumb(
    p: ApplePalette,
    info: WallpaperInfo?,
    selected: Boolean,
    widthPx: Int,
    store: WallpaperStore,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) WallpaperTokens.PressedScale else 1f, appleSpring(), label = "thumbScale")
    val ring by animateColorAsState(if (selected) p.blue else p.separator, appleSpring(), label = "thumbRing")
    val shape = ContinuousRoundedShape(WallpaperTokens.ThumbCorner)
    Column(
        Modifier.width(WallpaperTokens.ThumbWidth)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(p.background)
                .border(if (selected) WallpaperTokens.SelectedRing else 1.dp, ring, shape),
        ) {
            if (info != null) {
                val bmp by produceState<ImageBitmap?>(null, info.id, widthPx) { value = store.thumbnail(info.id, widthPx) }
                Crossfade(targetState = bmp, animationSpec = appleSpring(), label = "thumb") { b ->
                    if (b != null) {
                        Image(
                            b, contentDescription = info.name, modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop, filterQuality = FilterQuality.High,
                        )
                    }
                }
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(10.dp).size(WallpaperTokens.CheckSize)
                        .clip(CircleShape).background(p.blue).border(2.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, contentDescription = "Seçili", tint = Color.White, modifier = Modifier.size(18.dp)) }
            }
        }
        Text(
            // Çiftli koleksiyonda ad eksiz ("Satürn Halkaları"): küçük resim çiftin tamamını temsil eder.
            (if (info != null && info.collection != WallpaperInfo.ORIGINAL) info.baseName else info?.name) ?: "Düz",
            style = textStyle(
                WallpaperTokens.LabelText,
                if (selected) FontWeight.SemiBold else FontWeight.Medium,
                if (selected) p.label else p.secondaryLabel,
            ),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = WallpaperTokens.ThumbLabelGap),
        )
    }
}
