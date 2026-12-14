package com.bivaydi.premium.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Telefon katmanı tasarım ölçüleri (belirteçlerden türetilir). */
internal object PhoneOverlayTokens {
    val CardMaxWidth = 640.dp
    val SheetMaxWidth = 720.dp
    val SheetMaxHeight = 560.dp
    val Avatar = IconSize.App
    val RowAvatar = IconSize.Tile
}

/**
 * Kökte tek örnek: sesli arama onayı (3 sn geri sayım + İptal), çok eşleşmede seçim listesi, "arama başlatıldı" kartı.
 * Kart üst ortada; seçim listesi karartılmış zeminde ortada. Katman yokken hiçbir şey çizmez (dokunmayı engellemez).
 */
@Composable
fun PhoneOverlayHost(palette: ApplePalette? = null) {
    val overlay by PhoneHub.overlay.collectAsStateWithLifecycle()
    val o = overlay ?: return
    val p = palette ?: LocalApplePalette.current
    when (o) {
        is PhoneOverlay.Confirm -> Box(Modifier.fillMaxSize().padding(top = Space.S3), contentAlignment = Alignment.TopCenter) {
            ConfirmCard(p, o)
        }
        is PhoneOverlay.Active -> Box(Modifier.fillMaxSize().padding(top = Space.S3), contentAlignment = Alignment.TopCenter) {
            ActiveCallCard(p, o)
        }
        is PhoneOverlay.Choose -> ChooseSheet(p, o)
    }
}

@Composable
internal fun ContactAvatar(name: String?, size: androidx.compose.ui.unit.Dp, p: ApplePalette) {
    val tints = listOf(p.blue, p.indigo, p.teal, p.purple, p.pink, p.gray)
    val tint = tints[((name ?: "").hashCode() and 0x7fffffff) % tints.size]
    Box(
        Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center,
    ) {
        if (name.isNullOrBlank()) Icon(Icons.Rounded.Call, null, tint = Color.White, modifier = Modifier.size(size * 0.45f))
        else Text(
            PhoneText.initials(name),
            style = textStyle(TypeScale.Title * (size.value / PhoneOverlayTokens.Avatar.value).coerceAtLeast(0.7f), FontWeight.SemiBold, Color.White),
            maxLines = 1,
        )
    }
}

@Composable
private fun ConfirmCard(p: ApplePalette, o: PhoneOverlay.Confirm) {
    val ctx = LocalContext.current
    var left by remember(o) { mutableIntStateOf(o.seconds) }
    LaunchedEffect(o) {
        while (left > 0) { delay(1_000); left-- }
        if (PhoneHub.overlay.value === o) PhoneHub.place(ctx, o.option)
    }
    val title = o.option.name ?: PhoneText.formatNumber(o.option.number.number)
    Row(
        Modifier.widthIn(max = PhoneOverlayTokens.CardMaxWidth).padding(horizontal = Space.S2)
            .glass(p, Radius.Sheet, GlassLevel.Thick).padding(Space.S3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        ContactAvatar(o.option.name, PhoneOverlayTokens.Avatar, p)
        Column(Modifier.weight(1f)) {
            Text("ARANIYOR", style = eyebrow(TypeScale.Eyebrow, p.secondaryLabel), maxLines = 1)
            Text(title, style = TypeScale.title(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(o.option.number.label, PhoneText.formatNumber(o.option.number.number)).filter { it.isNotBlank() }.joinToString(" · "),
                style = TypeScale.callout(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text("$left", style = displayNumber(TypeScale.LargeTitle, FontWeight.SemiBold, p.blue), maxLines = 1)
        Box(
            Modifier.height(TouchTarget).styledButton(ButtonRole.Secondary, androidx.compose.foundation.shape.RoundedCornerShape(50), { PhoneHub.dismiss() }, tint = p.red)
                .padding(horizontal = Space.S3),
            contentAlignment = Alignment.Center,
        ) { Text("İptal", style = textStyle(TypeScale.Headline, FontWeight.SemiBold, p.red), maxLines = 1) }
        Box(
            Modifier.size(TouchTarget).styledButton(ButtonRole.Primary, CircleShape, { PhoneHub.place(ctx, o.option) }, tint = p.green),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Call, "Şimdi ara", tint = Color.White, modifier = Modifier.size(IconSize.Control)) }
    }
}

/**
 * "Arama başlatıldı" kartı. READ_PHONE_STATE varsa Telecom'un "aramada mı" bilgisiyle süre (başlatmadan bu yana,
 * çalma süresi dahil → yaklaşık) gösterilir ve arama bitince kart kapanır; yoksa 6 sn sonra kendiliğinden kapanır.
 * Görüşmeyi bitirme düğmesi YOK (ANSWER_PHONE_CALLS gerekir); telefondan ya da direksiyondan bitirilir.
 */
@Composable
private fun ActiveCallCard(p: ApplePalette, o: PhoneOverlay.Active) {
    val ctx = LocalContext.current
    var inCall by remember(o) { mutableStateOf<Boolean?>(null) }
    var now by remember(o) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(o) {
        var seen = false
        while (true) {
            val s = withContext(Dispatchers.IO) { PhoneRepository.inCall(ctx) }
            inCall = s
            now = System.currentTimeMillis()
            val age = now - o.startedMs
            if (s == true) seen = true
            val done = when (s) {
                null -> age > 6_000
                false -> seen || age > 15_000
                true -> false
            }
            if (done) { if (PhoneHub.overlay.value === o) PhoneHub.dismiss(); break }
            delay(1_000)
        }
    }
    val title = o.option.name ?: PhoneText.formatNumber(o.option.number.number)
    val status = when {
        o.dialer -> "Numara çeviricide hazır · aramak için yeşil tuşa basın"
        inCall == true -> "Görüşmede · ${CallLogFormat.clock((now - o.startedMs) / 1000)} (yaklaşık)"
        else -> "Arama başlatıldı"
    }
    Row(
        Modifier.widthIn(max = PhoneOverlayTokens.CardMaxWidth).padding(horizontal = Space.S2)
            .glass(p, Radius.Sheet, GlassLevel.Thick, tint = p.green).padding(Space.S3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        ContactAvatar(o.option.name, PhoneOverlayTokens.RowAvatar, p)
        Column(Modifier.weight(1f)) {
            Text(title, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, style = TypeScale.callout(p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.height(TouchTarget).styledButton(ButtonRole.Secondary, androidx.compose.foundation.shape.RoundedCornerShape(50), { PhoneHub.dismiss() })
                .padding(horizontal = Space.S3),
            contentAlignment = Alignment.Center,
        ) { Text("Kapat", style = textStyle(TypeScale.Headline, FontWeight.SemiBold, p.blue), maxLines = 1) }
    }
}

@Composable
private fun ChooseSheet(p: ApplePalette, o: PhoneOverlay.Choose) {
    val ctx = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { PhoneHub.dismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = PhoneOverlayTokens.SheetMaxWidth).heightIn(max = PhoneOverlayTokens.SheetMaxHeight)
                .padding(Space.S3).glass(p, Radius.Sheet, GlassLevel.Thick)
                // Panel içine dokunma karartmaya geçmesin.
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .padding(Space.S3),
            verticalArrangement = Arrangement.spacedBy(Space.S2),
        ) {
            Text("“${o.query}” için ${o.options.size} sonuç", style = TypeScale.title(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Aramak için birini seçin", style = TypeScale.footnote(p.secondaryLabel))
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
                items(o.options) { opt ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = TouchTarget)
                            .styledButton(ButtonRole.Tile, androidx.compose.foundation.shape.RoundedCornerShape(Radius.Control), { PhoneHub.place(ctx, opt) })
                            .padding(horizontal = Space.S2, vertical = Space.S1),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.S2),
                    ) {
                        ContactAvatar(opt.name, PhoneOverlayTokens.RowAvatar, p)
                        Column(Modifier.weight(1f)) {
                            Text(opt.name ?: PhoneText.formatNumber(opt.number.number), style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(opt.number.label, PhoneText.formatNumber(opt.number.number)).filter { it.isNotBlank() }.joinToString(" · "),
                                style = TypeScale.footnote(p.secondaryLabel), maxLines = 1,
                            )
                        }
                        Icon(Icons.Rounded.Call, "Ara", tint = p.green, modifier = Modifier.size(IconSize.Control))
                    }
                }
            }
            Box(
                Modifier.fillMaxWidth().height(TouchTarget)
                    .styledButton(ButtonRole.Secondary, androidx.compose.foundation.shape.RoundedCornerShape(50), { PhoneHub.dismiss() }),
                contentAlignment = Alignment.Center,
            ) { Text("Vazgeç", style = textStyle(TypeScale.Headline, FontWeight.SemiBold, p.blue)) }
        }
    }
}
