package com.bivaydi.premium.floating

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.bivaydi.premium.BivaydiApp
import com.bivaydi.premium.carbar.SystemBarHider
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.DockPosition
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.Motion
import com.bivaydi.premium.core.ui.QuickCleanText
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub
import com.bivaydi.premium.core.vehicle.perf.RuntimePace
import com.bivaydi.premium.feature.launcher.TurnGlyph
import com.bivaydi.premium.feature.launcher.applibrary.LaunchStatsStore
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.home.HomeRedirect
import com.bivaydi.premium.memory.MemoryCleaner
import com.bivaydi.premium.memory.UsageAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Yüzen bivaydi'nin ölçüleri: tek yer (ekranlara sabit serpiştirilmez). */
private object FloatingTokens {
    /** Ekran kenarından boşluk (Space ızgarası). */
    val EdgeMargin: Dp = Space.S2
    /** Şerit / balon kabuğunun kalınlığı: 64dp hedef + iki yanında 8dp. */
    val Shell: Dp = TouchTarget + Space.S1 * 2
    /** Balon / şerit öğesi: eldivenli parmak için ≥64dp. */
    val Target: Dp = TouchTarget
    /** Uygulama simgesi (balon ve son uygulamalar). */
    val AppIcon: Dp = 44.dp
    /** Şerit kendiliğinden kapanır (sürüşte açık kalıp dikkat çekmesin). */
    const val AutoCollapseMs = 8_000L
    const val CleanResultMs = 3_500L
    const val RecentCount = 3
}

/** Kullanım olaylarından türeyen durum (yalnız panel görünürken üretilir). */
private data class ForegroundState(
    val split: Boolean = false,
    val foreground: String? = null,
    val recents: List<String> = emptyList(),
    val audioActive: Boolean = false,
)

/** Kök: ayara ve duruma göre balon / mini dock / bilgi hapı. Gece-gündüz fark etmeksizin dock gibi koyu cam. */
@Composable
internal fun FloatingPanel(host: FloatingService.Host) {
    val ctx = host.context
    val container = remember { (ctx.applicationContext as BivaydiApp).container }
    val modeIdx by container.settings.floatingMode.collectAsState()
    val dockIdx by container.settings.dockPosition.collectAsState()
    val screen by host.screen.collectAsState()
    val bars by host.barsVisible.collectAsState()
    val outside by host.outside.collectAsState()
    val barState by remember { SystemBarHider.get(ctx) }.state.collectAsState()
    val nowPlaying by NowPlaying.state.collectAsState()
    val fg by rememberForegroundState(ctx)
    val mode = FloatingMode.fromIndex(modeIdx)

    var expanded by remember { mutableStateOf(false) }
    var touchStamp by remember { mutableIntStateOf(0) }
    val outsideAtStart = remember { outside }
    LaunchedEffect(outside) { if (outside != outsideAtStart) expanded = false }
    LaunchedEffect(expanded, touchStamp) {
        if (expanded) {
            delay(FloatingTokens.AutoCollapseMs)
            expanded = false
        }
    }
    val fullVideo = FloatingPolicy.fullScreenVideo(
        barsVisible = bars, barsEverVisible = host.barsEverVisible, policyHidesBars = barState.everywhere,
        foregroundPackage = fg.foreground, mediaPlaying = nowPlaying?.playing == true || fg.audioActive,
    )
    val layout = FloatingPolicy.layout(mode, fg.split, fullVideo, expanded)
    val actions = remember(ctx) { FloatingActions(ctx) }
    val strip: @Composable (Boolean) -> Unit = { vertical ->
        DockStrip(
            vertical = vertical, recents = fg.recents, playing = nowPlaying?.playing == true,
            actions = actions, onInteract = { touchStamp++ },
        )
    }

    CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
        when (layout.form) {
            FloatingForm.MiniDock -> {
                val edge = DockPosition.effective(DockPosition.fromIndex(dockIdx), screen.landscape)
                val marginPx = with(LocalDensity.current) { FloatingTokens.EdgeMargin.roundToPx() }
                LaunchedEffect(edge, marginPx) { host.anchorEdge(edge, marginPx) }
                val maxLen = with(LocalDensity.current) {
                    ((if (edge.vertical) screen.height else screen.width) - marginPx * 2).coerceAtLeast(0).toDp()
                }
                Box(if (edge.vertical) Modifier.heightIn(max = maxLen) else Modifier.widthIn(max = maxLen)) {
                    strip(edge.vertical)
                }
            }
            FloatingForm.Bubble, FloatingForm.InfoPill -> FreeFloating(
                host = host, expanded = layout.expanded,
                onTap = { expanded = !expanded; touchStamp++ },
                handle = {
                    if (layout.form == FloatingForm.InfoPill) InfoPill(container.vehicle.state.collectAsState().value, nowPlaying)
                    else Bubble(ctx)
                },
                strip = { strip(false) },
            )
        }
    }
}

/**
 * Balon / bilgi hapı: sürüklenir, bırakınca en yakın sol/sağ kenara yayla yapışır; konum kalıcı (kenar + yükseklik oranı).
 * Açıkken şerit tutamacın iç tarafında açılır (sağ kenarda solunda). Sürükleme ham ekran koordinatıyla izlenir
 * (pencere parmağın altında taşındığı için yerel koordinatlar kayar).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FreeFloating(
    host: FloatingService.Host,
    expanded: Boolean,
    onTap: () -> Unit,
    handle: @Composable () -> Unit,
    strip: @Composable () -> Unit,
) {
    val ctx = host.context
    val screen by host.screen.collectAsState()
    val density = LocalDensity.current
    val marginPx = with(density) { FloatingTokens.EdgeMargin.toPx() }
    val slop = remember { ViewConfiguration.get(ctx).scaledTouchSlop.toFloat() }
    val saved = remember { FloatingOverlay.loadSpot(ctx) }
    var side by remember { mutableStateOf(saved.first) }
    var frac by remember { mutableStateOf(saved.second) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var placed by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    var snapJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val press by animateFloatAsState(if (pressed && !dragging) Motion.PressedScale else 1f, Motion.press(), label = "floatPress")

    // Boyut (şerit açılıp kapanınca), ekran (dönüş) ya da kayıtlı yer değişince pencereyi yerine koy.
    LaunchedEffect(size, screen, side, frac) {
        if (size == IntSize.Zero || dragging || snapJob?.isActive == true) return@LaunchedEffect
        val x = FloatingSnap.xFor(side, size.width.toFloat(), screen.width.toFloat(), marginPx)
        val y = FloatingSnap.topFor(frac, size.height.toFloat(), screen.height.toFloat(), marginPx)
        host.moveTo(x.roundToInt(), y.roundToInt())
        placed = true
    }

    fun snap() {
        val (x0, y0) = host.position()
        val w = size.width.toFloat(); val h = size.height.toFloat()
        val sw = screen.width.toFloat(); val sh = screen.height.toFloat()
        val newSide = FloatingSnap.side(x0 + w / 2f, sw)
        val newFrac = FloatingSnap.fraction(y0.toFloat(), h, sh, marginPx)
        val tx = FloatingSnap.xFor(newSide, w, sw, marginPx)
        val ty = FloatingSnap.topFor(newFrac, h, sh, marginPx)
        snapJob?.cancel()
        snapJob = scope.launch {
            val a = Animatable(0f)
            a.animateTo(1f, Motion.standard()) {
                host.moveTo((x0 + (tx - x0) * value).roundToInt(), (y0 + (ty - y0) * value).roundToInt())
            }
            side = newSide
            frac = newFrac
            FloatingOverlay.saveSpot(ctx, newSide, newFrac)
        }
    }

    var down by remember { mutableStateOf(Offset.Zero) }
    var start by remember { mutableStateOf(0 to 0) }
    val handleModifier = Modifier
        .graphicsLayer { scaleX = press; scaleY = press }
        .pointerInteropFilter { ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapJob?.cancel()
                    down = Offset(ev.rawX, ev.rawY)
                    start = host.position()
                    pressed = true
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val d = Offset(ev.rawX, ev.rawY) - down
                    if (!dragging && d.getDistance() > slop) dragging = true
                    if (dragging) host.moveTo((start.first + d.x).roundToInt(), (start.second + d.y).roundToInt())
                    true
                }
                MotionEvent.ACTION_UP -> {
                    pressed = false
                    if (dragging) { dragging = false; snap() } else onTap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pressed = false
                    if (dragging) { dragging = false; snap() }
                    true
                }
                else -> false
            }
        }

    Row(
        Modifier.height(FloatingTokens.Shell).onSizeChanged { size = it }.graphicsLayer { alpha = if (placed) 1f else 0f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        val stripSlot: @Composable () -> Unit = {
            AnimatedVisibility(
                visible = expanded,
                enter = expandHorizontally(Motion.standard()) + fadeIn(Motion.standard()),
                exit = shrinkHorizontally(Motion.standard()) + fadeOut(Motion.standard()),
            ) {
                val maxW = with(density) { (screen.width - marginPx * 3).coerceAtLeast(0f).toDp() } - FloatingTokens.Shell
                Box(Modifier.widthIn(max = maxW)) { strip() }
            }
        }
        if (side == FloatingSnap.Side.End) stripSlot()
        Box(handleModifier, contentAlignment = Alignment.Center) { handle() }
        if (side == FloatingSnap.Side.Start) stripSlot()
    }
}

/** Balon: koyu cam daire içinde bivaydi simgesi (64dp hedef). */
@Composable
private fun Bubble(ctx: Context) {
    val p = LocalApplePalette.current
    val icon by rememberAppIcon(ctx, ctx.packageName)
    Box(
        Modifier.size(FloatingTokens.Target).glass(p, CircleShape, GlassLevel.Thick)
            .semantics { contentDescription = "bivaydi" },
        contentAlignment = Alignment.Center,
    ) {
        icon?.let {
            Image(it, contentDescription = null, modifier = Modifier.size(FloatingTokens.AppIcon).clip(ContinuousRoundedShape.AppIcon))
        }
    }
}

/**
 * Bilgi hapı: hız (tek dev değer) · sıradaki dönüş + mesafe (yalnız taze yönlendirme varsa) · saat · şimdi çalan.
 * Üç yazı boyu: 34 (hız, LargeTitle) · 17 (değer, Headline) · 14 (etiket, Footnote/Eyebrow). Doğrulanmamış hız gösterilmez ("GPS bekleniyor").
 */
@Composable
private fun InfoPill(state: VehicleState, nowPlaying: com.bivaydi.premium.feature.media.NowPlayingState?) {
    val p = LocalApplePalette.current
    val clock = rememberClockText()
    val guidance by CarPlayGuidanceHub.guidance.collectAsState()
    val fresh = guidance?.takeIf { CarPlayGuidanceHub.fresh(SystemClock.elapsedRealtime()) != null }
    val speed = verifiedSpeedKmh(state)
    val shape = ContinuousRoundedShape(Radius.Sheet)
    Row(
        Modifier.height(FloatingTokens.Target).glass(p, shape, GlassLevel.Thick).padding(horizontal = Space.S3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        if (speed != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.Half)) {
                Text(
                    "$speed", style = displayNumber(TypeScale.LargeTitle, FontWeight.SemiBold, p.label), maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
                Text("KM/S", style = eyebrow(TypeScale.Eyebrow, p.secondaryLabel), maxLines = 1, modifier = Modifier.alignByBaseline())
            }
        } else {
            Icon(Icons.Rounded.Speed, contentDescription = null, tint = p.secondaryLabel, modifier = Modifier.size(IconSize.Inline))
            Text("GPS bekleniyor", style = TypeScale.footnote(p.secondaryLabel), maxLines = 1)
        }
        val ins = fresh?.toHudInstruction()
        if (ins != null) {
            PillDivider()
            TurnGlyph(ins.maneuver, p.blue, Modifier.size(IconSize.Control))
            Column {
                Text(FloatingText.distance(ins.distanceMeters), style = TypeScale.headline(p.label), maxLines = 1)
                if (ins.street.isNotBlank()) {
                    Text(
                        ins.street, style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp),
                    )
                }
            }
        }
        PillDivider()
        Text(clock, style = TypeScale.headline(p.label), maxLines = 1)
        val title = nowPlaying?.title?.takeIf { it.isNotBlank() }
        if (title != null) {
            PillDivider()
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = p.pink, modifier = Modifier.size(IconSize.Inline))
            Text(
                title, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
        }
    }
}

@Composable
private fun PillDivider() {
    val p = LocalApplePalette.current
    Box(Modifier.width(1.dp).height(Space.S4).background(p.separator))
}

/** Hız yalnız doğrulanmış kaynaktan: taze GPS ya da (demo değilse / CarProperty'den gerçekten okunduysa) OEM hızı. */
private fun verifiedSpeedKmh(s: VehicleState): Int? {
    val gpsOk = s.gps != null && (s.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000
    val oemOk = s.snapshot.oemSpeedKmh != null && (!s.isDemo || CarPropertyField.SPEED in s.snapshot.carPropertyFields)
    return if (gpsOk || oemOk) s.displaySpeedKmh.roundToInt().coerceAtLeast(0) else null
}

/**
 * Mini dock şeridi: bivaydi'ye dön · Harita · Medya | son 3 uygulama | hızlı RAM temizle · oynat/duraklat.
 * Her öğe ≥64dp; dokunma geri bildirimi tuş stilinden (basma 0.96 + parlaklık). Sığmazsa kaydırılır.
 */
@Composable
private fun DockStrip(
    vertical: Boolean,
    recents: List<String>,
    playing: Boolean,
    actions: FloatingActions,
    onInteract: () -> Unit,
) {
    val p = LocalApplePalette.current
    val ctx = actions.ctx
    val scope = rememberCoroutineScope()
    var cleaning by remember { mutableStateOf(false) }
    var cleanResult by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(cleanResult) {
        if (cleanResult != null) { delay(FloatingTokens.CleanResultMs); cleanResult = null }
    }
    val items: @Composable () -> Unit = {
        AppButton(ctx, ctx.packageName, "bivaydi") { onInteract(); actions.openApp("home") }
        IconButton(Icons.Rounded.Map, "Harita", p.label) { onInteract(); actions.openApp("navigation") }
        IconButton(Icons.Rounded.PlayCircle, "Medya", p.label) { onInteract(); actions.openApp("media") }
        if (recents.isNotEmpty()) {
            StripDivider(vertical)
            recents.take(FloatingTokens.RecentCount).forEach { pkg ->
                AppButton(ctx, pkg, null) { onInteract(); actions.launch(pkg) }
            }
        }
        StripDivider(vertical)
        CleanButton(cleaning) {
            onInteract()
            if (!cleaning) {
                cleaning = true
                scope.launch {
                    val freed = runCatching { MemoryCleaner.get(ctx).quickClean() }.getOrNull()
                    cleaning = false
                    cleanResult = QuickCleanText.result(freed)
                }
            }
        }
        IconButton(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Duraklat" else "Oynat", p.label) {
            onInteract(); actions.playPause()
        }
        cleanResult?.let { msg ->
            Text(
                msg, style = TypeScale.footnote(p.label), maxLines = 1,
                modifier = Modifier.padding(horizontal = Space.S1),
            )
        }
    }
    val shell = Modifier.glass(p, ContinuousRoundedShape(Radius.Sheet), GlassLevel.Thick).padding(Space.S1)
    if (vertical) {
        Column(
            shell.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.Half),
        ) { items() }
    } else {
        Row(
            shell.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.Half),
        ) { items() }
    }
}

@Composable
private fun StripDivider(vertical: Boolean) {
    val p = LocalApplePalette.current
    Box(
        (if (vertical) Modifier.width(Space.S5).height(1.dp) else Modifier.width(1.dp).height(Space.S5))
            .background(p.separator),
    )
}

@Composable
private fun IconButton(icon: ImageVector, label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Box(
        Modifier.size(FloatingTokens.Target)
            .styledButton(ButtonRole.Ghost, ContinuousRoundedShape(Radius.Control), onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(IconSize.Control)) }
}

@Composable
private fun AppButton(ctx: Context, pkg: String, label: String?, onClick: () -> Unit) {
    val icon by rememberAppIcon(ctx, pkg)
    Box(
        Modifier.size(FloatingTokens.Target)
            .styledButton(ButtonRole.Ghost, ContinuousRoundedShape(Radius.Control), onClick = onClick)
            .semantics { contentDescription = label ?: pkg },
        contentAlignment = Alignment.Center,
    ) {
        icon?.let {
            Image(it, contentDescription = null, modifier = Modifier.size(FloatingTokens.AppIcon).clip(ContinuousRoundedShape.AppIcon))
        }
    }
}

/** Hızlı RAM temizliği: dock'taki düğmeyle aynı simge; sürerken sakin biçimde söner (dönen animasyon yok). */
@Composable
private fun CleanButton(running: Boolean, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    val dim by animateFloatAsState(if (running) 0.45f else 1f, Motion.standard(), label = "floatClean")
    Box(
        Modifier.size(FloatingTokens.Target)
            .styledButton(ButtonRole.Ghost, ContinuousRoundedShape(Radius.Control), onClick = onClick)
            .semantics { contentDescription = "Belleği hızlı temizle" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(IconSize.Control).graphicsLayer { alpha = dim }) {
            Icon(Icons.Rounded.Memory, contentDescription = null, tint = p.label, modifier = Modifier.size(IconSize.Control))
            Icon(
                Icons.Rounded.AutoAwesome, contentDescription = null, tint = p.label,
                modifier = Modifier.size(IconSize.Control * 0.5f).align(Alignment.TopEnd),
            )
        }
    }
}

/** Şerit eylemleri (yalnız uygulama açma / medya tuşu; araca komut yok). */
private class FloatingActions(val ctx: Context) {
    fun openApp(tab: String) = FloatingOverlay.openApp(ctx, tab)
    fun launch(pkg: String) { FloatingOverlay.launch(ctx, pkg) }
    fun playPause() {
        NowPlaying.attach(ctx)
        NowPlaying.playPause()
    }
}

/** Uygulama simgesi (küçük önbellekli; IO'da yüklenir). */
@Composable
private fun rememberAppIcon(ctx: Context, pkg: String): State<ImageBitmap?> =
    produceState(AppIconCache.get(pkg), pkg) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val px = (FloatingTokens.AppIcon.value * ctx.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
                ctx.packageManager.getApplicationIcon(pkg).toBitmap(px, px).asImageBitmap()
            }.getOrNull()?.also { AppIconCache.put(pkg, it) }
        }
    }

private object AppIconCache {
    private val cache = android.util.LruCache<String, ImageBitmap>(16)
    fun get(pkg: String): ImageBitmap? = cache.get(pkg)
    fun put(pkg: String, bmp: ImageBitmap) { cache.put(pkg, bmp) }
}

/**
 * Öndeki uygulama / bölünmüş ekran / son uygulamalar: yalnız panel görünürken, RuntimePace temposunda
 * (arka planda ~3 sn, ısınmada seyrek) kullanım olayları okunur. Kullanım erişimi yoksa son uygulamalar
 * bivaydi'nin Uygulama Arşivi'nden açılanlardır; bölünmüş ekran sezilemez (panel kendi biçiminde kalır).
 */
@Composable
private fun rememberForegroundState(ctx: Context): State<ForegroundState> = produceState(ForegroundState()) {
    val own = ctx.packageName
    val launchers = withContext(Dispatchers.IO) { runCatching { HomeRedirect.systemLaunchers(ctx) }.getOrDefault(emptySet()) }
    val tracker = ForegroundTracker(own) { it == SYSTEM_UI || it in launchers }
    val usm = ctx.getSystemService(UsageStatsManager::class.java)
    val am = ctx.getSystemService(AudioManager::class.java)
    val event = UsageEvents.Event()
    val launchable = HashMap<String, Boolean>()
    var since = System.currentTimeMillis() - HISTORY_MS
    while (isActive) {
        val next = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val access = usm != null && UsageAccess.granted(ctx)
            if (access) {
                runCatching {
                    val events = usm!!.queryEvents(since, now)
                    while (events.hasNextEvent()) {
                        if (!events.getNextEvent(event)) break
                        val pkg = event.packageName ?: continue
                        tracker.onEvent(pkg, event.className, event.eventType, event.timeStamp)
                    }
                    since = now
                }
            }
            val front = tracker.foreground()
            val exclude = setOfNotNull(front, own)
            val fromUsage = if (access) tracker.recent(FloatingTokens.RecentCount * 2, exclude) else emptyList()
            val candidates = fromUsage.ifEmpty {
                LaunchStatsStore.get(ctx).stats.value.entries
                    .sortedByDescending { it.value.lastMs }.map { it.key }.filter { it !in exclude }
            }
            val recents = candidates.filter { pkg ->
                launchable.getOrPut(pkg) { runCatching { ctx.packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false) }
            }.take(FloatingTokens.RecentCount)
            ForegroundState(
                split = access && tracker.splitScreen(),
                foreground = front,
                recents = recents,
                audioActive = runCatching { am?.isMusicActive == true }.getOrDefault(false),
            )
        }
        if (next != value) value = next
        delay(RuntimePace.scaled(POLL_MS, maxFactor = 3))
    }
}

private const val SYSTEM_UI = "com.android.systemui"
private const val HISTORY_MS = 10 * 60_000L
private const val POLL_MS = 1_000L
