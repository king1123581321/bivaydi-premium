package com.bivaydi.premium.feature.launcher

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.PhoneSlotTokens
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusDot
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.carCard
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.rememberButtonTokens
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/*
 * Ana ekran medya alanı ("Şimdi çalınıyor" / Medya kartının yeri): Müzik ya da telefon yansıtma kısayolları.
 * Seçim üç yerden yapılır: alana uzun basma menüsü ("Bu alana koy"), telefon kartının başlığındaki
 * "Müzik · Telefon" segmenti ve Ana ekranı düzenle → "Medya alanı". Seçim [HomeSlotStore]'da kalıcıdır.
 */

/** Alanın içeriği. [id] kalıcı anahtar (sıra değil). [target] = tek kısayol modları. */
enum class HomeSlotContent(val id: String, val title: String, val target: ProjectionTarget?) {
    MUSIC("music", "Müzik", null),
    PHONE("phone", "Telefon", null),
    CARPLAY("carplay", "Apple CarPlay", ProjectionTarget.CARPLAY),
    ANDROID_AUTO("android_auto", "Android Auto", ProjectionTarget.ANDROID_AUTO),
    DIPLAY("diplay", "DiPlay", ProjectionTarget.DIPLAY);

    val isPhone: Boolean get() = this != MUSIC

    companion object {
        val Default = MUSIC

        fun fromId(id: String?): HomeSlotContent = entries.firstOrNull { it.id == id } ?: Default

        /** "Müzik · Telefon" segmentindeki konum. */
        fun segmentIndex(c: HomeSlotContent): Int = if (c.isPhone) 1 else 0

        /** Segmentten seçim: Müzik → MUSIC; Telefon → zaten bir telefon modundaysa o kalır, değilse üçlü kart. */
        fun fromSegment(index: Int, current: HomeSlotContent): HomeSlotContent = when {
            index == 0 -> MUSIC
            current.isPhone -> current
            else -> PHONE
        }
    }
}

/** Medya alanı tercihi (kendi SharedPreferences dosyası; AppSettings'e dokunmaz). */
class HomeSlotStore private constructor(app: Context) {
    private val prefs = app.getSharedPreferences("bivaydi_home_slot", Context.MODE_PRIVATE)
    private val _content = MutableStateFlow(HomeSlotContent.fromId(prefs.getString(KEY, null)))
    val content: StateFlow<HomeSlotContent> = _content.asStateFlow()

    fun set(c: HomeSlotContent) {
        _content.value = c
        prefs.edit().putString(KEY, c.id).apply()
    }

    companion object {
        private const val KEY = "home_slot_content"
        @Volatile private var instance: HomeSlotStore? = null
        fun get(context: Context): HomeSlotStore =
            instance ?: synchronized(this) { instance ?: HomeSlotStore(context.applicationContext).also { instance = it } }
    }
}

@Composable
fun rememberHomeSlotStore(): HomeSlotStore {
    val ctx = LocalContext.current
    return remember { HomeSlotStore.get(ctx) }
}

/**
 * Medya alanı kabı: seçime göre [music] (mevcut medya kartı) ya da telefon kartı; geçiş yayla çapraz.
 * Alana uzun basınca (çocuk dokunmaları bozulmadan, ilk geçişte izlenir) "Bu alana koy" menüsü açılır.
 */
@Composable
internal fun HomeSlotHost(
    streaming: Boolean,
    modifier: Modifier,
    music: @Composable (Modifier) -> Unit,
) {
    val store = rememberHomeSlotStore()
    val content by store.content.collectAsState()
    var menu by remember { mutableStateOf(false) }
    Box(modifier.observeLongPress { menu = true }.semantics { contentDescription = "Medya alanı; seçmek için basılı tutun" }) {
        Crossfade(targetState = content.isPhone, animationSpec = appleSpring(), label = "homeSlot") { phone ->
            if (phone) PhoneSlotCard(content, streaming, store::set, Modifier.fillMaxSize())
            else music(Modifier.fillMaxSize())
        }
        if (menu) SlotMenu(content, onPick = { store.set(it); menu = false }, onDismiss = { menu = false })
    }
}

/**
 * Uzun basmayı ilk geçişte (Initial) izler: çocukların tıklamaları normal çalışır; uzun basma algılanınca kalan
 * olaylar tüketilir (çocuk tıklaması tetiklenmez). Parmak dokunma eşiğinden fazla kayarsa (kaydırma) iptal.
 */
private fun Modifier.observeLongPress(onLongPress: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val slop = viewConfiguration.touchSlop
        val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var ended = false
            while (!ended) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull { it.id == down.id }
                ended = c == null || !c.pressed || (c.position - down.position).getDistance() > slop
            }
            true
        }
        if (released == null) {
            onLongPress()
            // Parmak kalkana kadar tüm olayları tüket: alttaki kart "tıklandı" saymaz.
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                e.changes.forEach { it.consume() }
                if (e.changes.none { it.pressed }) break
            }
        }
    }
}

/** "Bu alana koy" bağlam menüsü (iOS dili: cam, satırlar ≥56dp, seçili satırda mavi onay). */
@Composable
private fun SlotMenu(current: HomeSlotContent, onPick: (HomeSlotContent) -> Unit, onDismiss: () -> Unit) {
    val p = LocalApplePalette.current
    Popup(alignment = Alignment.Center, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(Modifier.width(PhoneSlotTokens.MenuWidth).appleMaterial(p, PhoneSlotTokens.MenuCorner).padding(vertical = 8.dp)) {
            Text(
                "BU ALANA KOY", style = eyebrow(PhoneSlotTokens.MetaText, p.secondaryLabel),
                modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 8.dp),
            )
            HomeSlotContent.entries.forEachIndexed { i, c ->
                val on = c == current
                Row(
                    Modifier.fillMaxWidth().height(PhoneSlotTokens.MenuRowHeight)
                        .styledButton(ButtonRole.Ghost, ContinuousRoundedShape(16.dp), { onPick(c) })
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        if (c == HomeSlotContent.PHONE) "Telefon (üçü birden)" else c.title,
                        style = textStyle(PhoneSlotTokens.RowText, FontWeight.Medium, if (on) p.blue else p.label),
                        maxLines = 1, modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                        if (on) Icon(Icons.Rounded.Check, "Seçili", tint = p.blue, modifier = Modifier.size(22.dp))
                    }
                }
                if (i < HomeSlotContent.entries.lastIndex) {
                    Box(Modifier.fillMaxWidth().padding(start = 20.dp).height(1.dp).background(p.separator))
                }
            }
        }
    }
}

/** Yüklü uygulamalar (arka planda, aralıklı) + iPhone USB → durum. null = henüz denetleniyor. */
@Composable
private fun rememberProjection(streaming: Boolean): Pair<ProjectionStatus?, List<LaunchableApp>> {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<LaunchableApp>?>(null) }
    var usb by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            apps = withContext(Dispatchers.IO) { PhoneProjection.launchableApps(ctx) }
            delay(PhoneSlotTokens.InstalledPollMs)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            usb = withContext(Dispatchers.IO) { PhoneProjection.iPhoneOnUsb(ctx) }
            delay(PhoneSlotTokens.UsbPollMs)
        }
    }
    val list = apps
    val status = remember(list, usb, streaming) { list?.let { ProjectionStatus.from(it, usb, streaming) } }
    return status to (list ?: emptyList())
}

/**
 * Telefon kartı. Yüksekliğe göre üç düzen:
 *  - ≥ [PhoneSlotTokens.CompactBelow]: başlık (TELEFON + "Müzik · Telefon") + dikey satırlar (simge, ad, durum, ›);
 *    tek kısayol modunda büyük glif + ad + durum + "Aç" (64dp).
 *  - daha alçak (Stüdyo widget şeridi, dikey ekran): yatay kompakt kutular / tek satır.
 */
@Composable
private fun PhoneSlotCard(
    content: HomeSlotContent,
    streaming: Boolean,
    onContent: (HomeSlotContent) -> Unit,
    modifier: Modifier,
) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val ctx = LocalContext.current
    val (status, apps) = rememberProjection(streaming)
    val launch: (ProjectionTarget) -> Unit = { t ->
        val line = status?.line(t)
        if (line != null && !line.available) {
            Toast.makeText(ctx, line.text, Toast.LENGTH_SHORT).show()
        } else if (!PhoneProjection.launch(ctx, t, apps)) {
            Toast.makeText(ctx, "${t.title} açılamadı", Toast.LENGTH_SHORT).show()
        }
    }
    BoxWithConstraints(modifier.carCard(p, m)) {
        val compact = maxHeight < PhoneSlotTokens.CompactBelow
        val roomy = maxHeight >= PhoneSlotTokens.CompactBelow * 2
        val single = content.target
        when {
            compact && single == null -> Row(
                Modifier.fillMaxSize().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProjectionTarget.entries.forEach { t ->
                    CompactTile(t, status?.line(t), Modifier.weight(1f).fillMaxHeight()) { launch(t) }
                }
            }
            compact && single != null -> Row(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GlyphTile(single, PhoneSlotTokens.Glyph)
                Column(Modifier.weight(1f)) {
                    Text(single.title, style = textStyle(PhoneSlotTokens.RowText, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    StatusLine(status?.line(single), p, p.secondaryLabel)
                }
                PillButton("Aç", { launch(single) }, primary = status?.line(single)?.available != false, modifier = Modifier.height(TouchTarget))
            }
            else -> Column(
                Modifier.fillMaxSize().padding(m.cardPadding),
                verticalArrangement = Arrangement.spacedBy(m.gutter),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("TELEFON", style = eyebrow(PhoneSlotTokens.MetaText, p.secondaryLabel), maxLines = 1, modifier = Modifier.weight(1f))
                    CupertinoSegmented(
                        listOf("Müzik", "Telefon"), HomeSlotContent.segmentIndex(content),
                        { onContent(HomeSlotContent.fromSegment(it, content)) }, large = roomy,
                    )
                }
                if (single == null) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(if (roomy) 12.dp else 8.dp, Alignment.CenterVertically),
                    ) {
                        ProjectionTarget.entries.forEach { t ->
                            ProjectionRow(
                                t, status?.line(t),
                                Modifier.fillMaxWidth().weight(1f).heightIn(min = TouchTarget, max = PhoneSlotTokens.RowHeight),
                            ) { launch(t) }
                        }
                    }
                } else {
                    Column(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        GlyphTile(single, if (roomy) PhoneSlotTokens.HeroGlyph else PhoneSlotTokens.Glyph)
                        Text(single.title, style = textStyle(PhoneSlotTokens.TitleText, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        StatusLine(status?.line(single), p, p.secondaryLabel)
                    }
                    PillButton(
                        "Aç", { launch(single) }, primary = status?.line(single)?.available != false,
                        modifier = Modifier.fillMaxWidth().height(TouchTarget),
                    )
                }
                if (roomy) Text(
                    "CarPlay görüntüsünü DiPlay alır. Bu alana ne konacağını seçmek için basılı tutun.",
                    style = textStyle(PhoneSlotTokens.MetaText, FontWeight.Medium, p.tertiaryLabel), maxLines = 2,
                )
            }
        }
    }
}

/** Dikey satır: glif kutusu + ad + durum + ›. Yüzey etkin tuş stilinin "kutu" rolü. */
@Composable
private fun ProjectionRow(t: ProjectionTarget, line: ProjectionStatus.Line?, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val tok = rememberButtonTokens(ButtonRole.Tile)
    val sub = if (tok.content == p.label) p.secondaryLabel else tok.content.copy(alpha = 0.72f)
    Row(
        modifier.styledButton(ButtonRole.Tile, ContinuousRoundedShape(m.innerCorner + 4.dp), onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        GlyphTile(t, PhoneSlotTokens.Glyph)
        Column(Modifier.weight(1f)) {
            Text(t.title, style = textStyle(PhoneSlotTokens.RowText, FontWeight.SemiBold, tok.content), maxLines = 1, overflow = TextOverflow.Ellipsis)
            StatusLine(line, p, sub)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = sub)
    }
}

/** Kompakt kutu (alçak şerit): glif + kısa ad; durum sağ üstte nokta. */
@Composable
private fun CompactTile(t: ProjectionTarget, line: ProjectionStatus.Line?, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    val tok = rememberButtonTokens(ButtonRole.Tile)
    Box(
        modifier.heightIn(min = PhoneSlotTokens.CompactTileMinHeight)
            .styledButton(ButtonRole.Tile, ContinuousRoundedShape(18.dp), onClick)
            .semantics { contentDescription = listOfNotNull(t.title, line?.text).joinToString(", ") },
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            GlyphTile(t, PhoneSlotTokens.GlyphCompact)
            Text(
                t.short, style = textStyle(PhoneSlotTokens.MetaText, FontWeight.SemiBold, tok.content),
                maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false, textAlign = TextAlign.Center,
            )
        }
        if (line != null) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { StatusDot(statusColor(line.kind, p), 8.dp) }
    }
}

/** Durum satırı: nokta (yeşil bağlı · mavi hazır · turuncu eksik) + metin. */
@Composable
private fun StatusLine(line: ProjectionStatus.Line?, p: ApplePalette, textColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (line != null) StatusDot(statusColor(line.kind, p), 8.dp)
        Text(
            line?.text ?: "Denetleniyor…",
            style = textStyle(PhoneSlotTokens.MetaText, FontWeight.Medium, textColor),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun statusColor(kind: ProjectionStatus.Kind, p: ApplePalette): Color = when (kind) {
    ProjectionStatus.Kind.Connected -> p.green
    ProjectionStatus.Kind.Ready -> p.blue
    ProjectionStatus.Kind.Missing -> p.orange
}

/** Hedefin renkli kare kutusu (uygulama listesi dili) + beyaz telefon/araç glifi. Marka logosu yok. */
@Composable
private fun GlyphTile(t: ProjectionTarget, size: Dp) {
    val p = LocalApplePalette.current
    val tint = when (t) {
        ProjectionTarget.CARPLAY -> p.green
        ProjectionTarget.ANDROID_AUTO -> p.teal
        ProjectionTarget.DIPLAY -> p.indigo
    }
    val bottom = tint.copy(red = tint.red * 0.78f, green = tint.green * 0.78f, blue = tint.blue * 0.78f)
    Box(
        Modifier.size(size).clip(ContinuousRoundedShape.AppIcon).background(Brush.verticalGradient(listOf(tint, bottom))),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.70f)) {
            when (t) {
                ProjectionTarget.CARPLAY -> phoneAndCar(Color.White, bottom, carOnRight = true)
                ProjectionTarget.ANDROID_AUTO -> phoneAndCar(Color.White, bottom, carOnRight = false)
                ProjectionTarget.DIPLAY -> screenAndPhone(Color.White, bottom)
            }
        }
    }
}

/**
 * Telefon + araç (SF Symbols hissi: orta kalınlık, yuvarlak uç). [carOnRight] iki hedefi ayırır
 * (CarPlay: telefon solda; Android Auto: telefon sağda). [knock] glifin altındaki kutu rengi (çakışmayı temizler).
 */
private fun DrawScope.phoneAndCar(ink: Color, knock: Color, carOnRight: Boolean) {
    val s = size.minDimension
    val w = s * 0.075f
    val stroke = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val px = if (carOnRight) 0.10f else 0.56f
    // telefon
    drawRoundRect(ink, Offset(s * px, s * 0.06f), Size(s * 0.34f, s * 0.60f), CornerRadius(s * 0.08f), style = stroke)
    drawLine(ink, Offset(s * (px + 0.13f), s * 0.15f), Offset(s * (px + 0.21f), s * 0.15f), w * 0.8f, StrokeCap.Round)
    // araç (yandan sade): gövde + kabin + iki teker
    val cx = if (carOnRight) 0.34f else 0.04f
    val body = Path().apply {
        moveTo(s * (cx + 0.04f), s * 0.84f)
        lineTo(s * (cx + 0.04f), s * 0.70f)
        quadraticBezierTo(s * (cx + 0.05f), s * 0.62f, s * (cx + 0.14f), s * 0.61f)
        lineTo(s * (cx + 0.22f), s * 0.50f)
        lineTo(s * (cx + 0.44f), s * 0.50f)
        lineTo(s * (cx + 0.54f), s * 0.61f)
        quadraticBezierTo(s * (cx + 0.61f), s * 0.62f, s * (cx + 0.62f), s * 0.70f)
        lineTo(s * (cx + 0.62f), s * 0.84f)
        close()
    }
    drawPath(body, knock)
    drawPath(body, ink, style = stroke)
    drawCircle(knock, s * 0.075f, Offset(s * (cx + 0.17f), s * 0.86f))
    drawCircle(knock, s * 0.075f, Offset(s * (cx + 0.49f), s * 0.86f))
    drawCircle(ink, s * 0.065f, Offset(s * (cx + 0.17f), s * 0.86f))
    drawCircle(ink, s * 0.065f, Offset(s * (cx + 0.49f), s * 0.86f))
}

/** DiPlay: yatay ekran + ayak + önünde küçük telefon (yansıtma köprüsü). */
private fun DrawScope.screenAndPhone(ink: Color, knock: Color) {
    val s = size.minDimension
    val w = s * 0.075f
    val stroke = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawRoundRect(ink, Offset(s * 0.06f, s * 0.14f), Size(s * 0.80f, s * 0.52f), CornerRadius(s * 0.07f), style = stroke)
    drawLine(ink, Offset(s * 0.36f, s * 0.80f), Offset(s * 0.56f, s * 0.80f), w, StrokeCap.Round)
    drawLine(ink, Offset(s * 0.46f, s * 0.66f), Offset(s * 0.46f, s * 0.80f), w, StrokeCap.Round)
    // telefon (sağ alt, ekranın önünde)
    drawRoundRect(knock, Offset(s * 0.62f, s * 0.40f), Size(s * 0.30f, s * 0.52f), CornerRadius(s * 0.07f))
    drawRoundRect(ink, Offset(s * 0.64f, s * 0.42f), Size(s * 0.26f, s * 0.48f), CornerRadius(s * 0.06f), style = stroke)
}
