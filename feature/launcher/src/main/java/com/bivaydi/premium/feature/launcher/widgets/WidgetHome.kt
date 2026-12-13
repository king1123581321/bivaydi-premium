package com.bivaydi.premium.feature.launcher.widgets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingFlat
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.WidgetTokens
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.overWallpaper
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.rememberWallpaper
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.core.vehicle.settings.UnitPrefs
import com.bivaydi.premium.core.vehicle.settings.Units
import com.bivaydi.premium.feature.launcher.DriveMode
import com.bivaydi.premium.feature.launcher.HomeData
import com.bivaydi.premium.feature.launcher.MapSlot
import com.bivaydi.premium.feature.launcher.applibrary.AppEntry
import com.bivaydi.premium.feature.launcher.applibrary.AppLibraryRepository
import com.bivaydi.premium.feature.launcher.isCharging
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** DriveMode → widget sayfası (sıra aynı). */
fun DriveMode.widgetMode(): WidgetMode = WidgetMode.entries[ordinal]

/** Açık sayfa (galeri / ayarlar / uygulama seçici). */
internal sealed interface WidgetSheet {
    data object None : WidgetSheet
    data object Gallery : WidgetSheet
    data object Settings : WidgetSheet
    /** Uygulama seçici: [widgetId] verilirse o APP widget'ına, yoksa alt çubuğa eklenir. */
    data class AppPicker(val widgetId: String?) : WidgetSheet
}

/**
 * Widget ana ekranı (LauncherStyle.WIDGETS): üst şerit · widget ızgarası · kullanıcının alt çubuğu.
 * Uzun bas → düzenleme modu (sallanma, "–" kaldır, "+" galeri, köşeden boyutlandır, sürükle-bırak). Sürüşte düzenleme
 * ve sallanma kapalıdır (dikkat dağıtmaz). Park / Sürüş / Şarj için ayrı sayfa; düzen AppSettings'te JSON.
 * Araca hiçbir komut gönderilmez: widget'lar salt okunur ya da yalnız ekran/uygulama açar.
 */
@Composable
fun WidgetHome(
    data: HomeData,
    mode: DriveMode,
    palette: ApplePalette,
    settings: AppSettings,
    mapSlot: MapSlot,
    onOpen: (String) -> Unit,
    /** "Ana ekran düzeni" (düzen seçici: Stüdyo / Bölünmüş / … / Widget). */
    onEditHome: () -> Unit,
    modifier: Modifier = Modifier,
    mediaPanel: (@Composable (Modifier) -> Unit)? = null,
    mediaStrip: (@Composable (Modifier) -> Unit)? = null,
    avgKwhPerKm: Double? = null,
    dashcam: StateFlow<DashcamState>? = null,
    networkLabel: String? = null,
    /** Yol eğimi (%; + yokuş yukarı). Doğrulanmış kaynak yoksa null → şeritte gösterilmez. */
    slopePercent: Float? = null,
) {
    val drive = mode == DriveMode.DRIVE
    val p = if (rememberWallpaper(palette) != null) palette.overWallpaper(drive) else palette
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val json by settings.widgetLayout.collectAsStateWithLifecycle()
    val cfg = remember(json) { WidgetJson.decodeOrDefault(json) }
    val unitsRaw by settings.units.collectAsStateWithLifecycle()
    val units = remember(unitsRaw) { UnitPrefs.decode(unitsRaw) }
    val dashState = dashcam?.collectAsStateWithLifecycle()?.value
    val apps by AppLibraryRepository.apps.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (AppLibraryRepository.apps.value == null) AppLibraryRepository.refresh(ctx) }

    var editing by remember { mutableStateOf(false) }
    var editPage by remember { mutableStateOf(mode.widgetMode()) }
    var sheet by remember { mutableStateOf<WidgetSheet>(WidgetSheet.None) }
    var recentsOpen by remember { mutableStateOf(false) }
    // Sürüşe geçince düzenleme ve açık sayfalar kapanır.
    LaunchedEffect(drive) { if (drive) { editing = false; sheet = WidgetSheet.None } }
    val shown = if (editing) editPage else mode.widgetMode()

    // Son kullanılanlar: açılışta, panel açılınca ve dakikada bir.
    var recents by remember { mutableStateOf<RecentApps.Result?>(null) }
    LaunchedEffect(recentsOpen) {
        while (true) {
            recents = runCatching { RecentApps.load(ctx) }.getOrNull() ?: RecentApps.Result(emptyList(), RecentSource.OWN)
            delay(60_000)
        }
    }

    fun save(next: WidgetHomeConfig) = settings.setWidgetLayout(WidgetJson.encode(next))
    fun savePage(items: List<WidgetItem>) = save(cfg.withPage(shown, items))
    val launch: (AppEntry) -> Unit = { e -> AppLibraryRepository.launch(ctx, e) }
    val open: (String) -> Unit = { id ->
        when {
            id == WidgetDock.RECENTS_ID -> recentsOpen = !recentsOpen
            id.startsWith(WidgetDock.APP_PREFIX) ->
                apps?.firstOrNull { it.packageName == id.removePrefix(WidgetDock.APP_PREFIX) }?.let(launch)
            else -> { recentsOpen = false; onOpen(id) }
        }
    }

    val env = WidgetEnv(
        data = data, mode = mode, units = units, avgKwhPerKm = avgKwhPerKm,
        dashcamRecording = dashState is DashcamState.Recording,
        mapSlot = mapSlot, mediaPanel = mediaPanel, mediaStrip = mediaStrip,
        recents = recents, apps = apps.orEmpty(), editing = editing,
        onOpen = open, onLaunch = launch,
    )

    CompositionLocalProvider(LocalApplePalette provides p) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val portrait = maxHeight > maxWidth
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(WidgetTokens.Gap)) {
                if (editing) {
                    EditToolbar(
                        portrait = portrait, page = editPage, onPage = { editPage = it },
                        onAdd = { sheet = WidgetSheet.Gallery }, onSettings = { sheet = WidgetSheet.Settings },
                        onLayout = onEditHome, onDone = { editing = false },
                    )
                } else {
                    TopStrip(cfg, env, units, networkLabel, slopePercent, canEdit = !drive, onEdit = { editPage = mode.widgetMode(); editing = true })
                }
                // Durum değişince (Park → Sürüş → Şarj) sayfa yumuşakça belirir; harita tek örnek kaldığı için çapraz geçiş yok.
                val fade = remember { Animatable(1f) }
                LaunchedEffect(shown) { fade.snapTo(0f); fade.animateTo(1f, tween(300)) }
                WidgetGridView(
                    items = cfg.page(shown), env = env, portrait = portrait,
                    canEdit = !drive, editing = editing,
                    onStartEdit = { editPage = mode.widgetMode(); editing = true },
                    onStopEdit = { editing = false },
                    onCommit = ::savePage,
                    onPickApp = { id -> sheet = WidgetSheet.AppPicker(id) },
                    modifier = Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = fade.value },
                )
                if (cfg.dock.isNotEmpty()) BottomBar(cfg.dock, env.apps, recentsOpen, onOpen = open)
            }

            // Son kullanılanlar paneli (alt çubuğun üstünde, yay ile kayar).
            if (recentsOpen) {
                Box(
                    Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { recentsOpen = false },
                )
            }
            AnimatedVisibility(
                visible = recentsOpen,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = TouchTarget + WidgetTokens.BarPadding * 2 + WidgetTokens.Gap * 2),
                enter = slideInVertically(appleSpring()) { it / 3 } + fadeIn(appleSpring()),
                exit = slideOutVertically(appleSpring()) { it / 3 } + fadeOut(appleSpring()),
            ) {
                RecentsPanel(recents, onLaunch = { recentsOpen = false; launch(it) }, onGrant = { RecentApps.openUsageAccessSettings(ctx) })
            }

            when (val s = sheet) {
                WidgetSheet.None -> Unit
                WidgetSheet.Gallery -> WidgetGallerySheet(
                    page = cfg.page(shown), pageTitle = shown.title,
                    onAdd = { kind ->
                        val next = WidgetGrid.add(cfg.page(shown), kind)
                        savePage(next)
                        sheet = if (kind == WidgetKind.APP) WidgetSheet.AppPicker(next.last().id) else WidgetSheet.None
                    },
                    onClose = { sheet = WidgetSheet.None },
                )
                WidgetSheet.Settings -> WidgetSettingsSheet(
                    cfg = cfg, units = units, settings = settings, apps = env.apps,
                    onConfig = ::save, onUnits = { settings.setUnits(it.encode()) },
                    onAddApp = { sheet = WidgetSheet.AppPicker(null) },
                    onClose = { sheet = WidgetSheet.None },
                )
                is WidgetSheet.AppPicker -> AppPickerSheet(
                    apps = env.apps,
                    onPick = { e ->
                        if (s.widgetId != null) savePage(WidgetGrid.setArg(cfg.page(shown), s.widgetId, e.packageName))
                        else save(cfg.copy(dock = WidgetDock.add(cfg.dock, WidgetDock.APP_PREFIX + e.packageName)))
                        sheet = if (s.widgetId != null) WidgetSheet.None else WidgetSheet.Settings
                    },
                    onClose = { sheet = if (s.widgetId != null) WidgetSheet.None else WidgetSheet.Settings },
                )
            }
        }
    }
    // Uygulama listesi değişirse (kurulum/kaldırma) yeniden okunur.
    LaunchedEffect(sheet) { if (sheet is WidgetSheet.AppPicker) scope.launch { AppLibraryRepository.refresh(ctx) } }
}

// ------------------------------------------------------------------ ızgara

@Composable
private fun WidgetGridView(
    items: List<WidgetItem>,
    env: WidgetEnv,
    portrait: Boolean,
    canEdit: Boolean,
    editing: Boolean,
    onStartEdit: () -> Unit,
    onStopEdit: () -> Unit,
    onCommit: (List<WidgetItem>) -> Unit,
    onPickApp: (String) -> Unit,
    modifier: Modifier,
) {
    // Düzenleme sırasında yerel çalışma kopyası; bırakınca kaydedilir.
    var working by remember(items) { mutableStateOf(items) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current

    BoxWithConstraints(modifier) {
        val cols = if (portrait) WidgetGrid.PORTRAIT_COLS else WidgetGrid.LANDSCAPE_COLS
        val gap = WidgetTokens.Gap
        val cellW = (maxWidth - gap * (cols - 1)) / cols
        val cellH = if (portrait) cellW * WidgetTokens.PortraitCellAspect
        else ((maxHeight - gap * (WidgetGrid.LANDSCAPE_ROWS - 1)) / WidgetGrid.LANDSCAPE_ROWS).coerceAtLeast(TouchTarget)
        val placed = remember(working, cols) { WidgetGrid.pack(working, cols) }
        val rows = WidgetGrid.rows(placed).coerceAtLeast(if (portrait) 1 else WidgetGrid.LANDSCAPE_ROWS)
        val contentH = cellH * rows + gap * (rows - 1)
        val stepX = with(density) { (cellW + gap).toPx() }
        val stepY = with(density) { (cellH + gap).toPx() }

        Box(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState(), enabled = dragId == null)
                .pointerInput(canEdit, editing) {
                    // Boş alana uzun bas → düzenle; düzenlerken boş alana dokun → bitir (iOS).
                    detectTapGestures(
                        onLongPress = { if (canEdit && !editing) onStartEdit() },
                        onTap = { if (editing) onStopEdit() },
                    )
                },
        ) {
            Box(Modifier.fillMaxWidth().height(contentH)) {
                if (working.isEmpty()) EmptyPage(canEdit, Modifier.align(Alignment.Center))
                placed.forEachIndexed { index, pw ->
                    key(pw.item.id) {
                        val dragging = dragId == pw.item.id
                        WidgetSlot(
                            pw = pw, index = index, env = env, editing = editing, dragging = dragging,
                            canEdit = canEdit, cellW = cellW, cellH = cellH, gap = gap,
                            dragPos = { dragPos },
                            onLongPress = onStartEdit,
                            onDragStart = { start -> dragId = pw.item.id; dragPos = start },
                            onDrag = { delta ->
                                dragPos += delta
                                val w = with(density) { (cellW * pw.w + gap * (pw.w - 1)).toPx() }
                                val h = with(density) { (cellH * pw.h + gap * (pw.h - 1)).toPx() }
                                val c = ((dragPos.x + w / 2f) / stepX).toInt().coerceIn(0, cols - 1)
                                val r = ((dragPos.y + h / 2f) / stepY).toInt().coerceAtLeast(0)
                                val cur = WidgetGrid.pack(working, cols)
                                val from = working.indexOfFirst { it.id == pw.item.id }
                                val to = WidgetGrid.targetIndex(cur, c, r)
                                if (from >= 0 && to != from) working = WidgetGrid.move(working, from, to)
                            },
                            onDragEnd = { dragId = null; onCommit(working) },
                            onRemove = { working = WidgetGrid.remove(working, pw.item.id); onCommit(working) },
                            onResize = { span -> if (span != pw.item.span) working = WidgetGrid.resize(working, pw.item.id, span) },
                            onResizeEnd = { onCommit(working) },
                            onPickApp = { onPickApp(pw.item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyPage(canEdit: Boolean, modifier: Modifier) {
    val p = LocalApplePalette.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IconTile(Icons.Rounded.Add, p.blue, 64.dp)
        Text("Bu sayfada widget yok", style = textStyle(WidgetTokens.StripText, FontWeight.SemiBold, p.label))
        Text(
            if (canEdit) "Uzun basın, sonra + ile widget ekleyin" else "Park hâlindeyken düzenlenebilir",
            style = textStyle(WidgetTokens.BodyText, FontWeight.Medium, p.secondaryLabel),
        )
    }
}

/** Tek widget: konum yayla izlenir; düzenlemede sallanır, "–" rozeti ve köşe tutamağı görünür. */
@Composable
private fun WidgetSlot(
    pw: PlacedWidget,
    index: Int,
    env: WidgetEnv,
    editing: Boolean,
    dragging: Boolean,
    canEdit: Boolean,
    cellW: Dp,
    cellH: Dp,
    gap: Dp,
    dragPos: () -> Offset,
    onLongPress: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onRemove: () -> Unit,
    onResize: (WidgetSpan) -> Unit,
    onResizeEnd: () -> Unit,
    onPickApp: () -> Unit,
) {
    val p = LocalApplePalette.current
    val density = LocalDensity.current
    val targetPx = with(density) {
        Offset(((cellW + gap) * pw.col).toPx(), ((cellH + gap) * pw.row).toPx())
    }
    val pos = remember { Animatable(targetPx, Offset.VectorConverter) }
    LaunchedEffect(dragging) {
        if (dragging) snapshotFlow { dragPos() }.collect { pos.snapTo(it) }
    }
    LaunchedEffect(targetPx, dragging) {
        if (!dragging) pos.animateTo(targetPx, appleSpring())
    }
    val w by animateDpAsState(cellW * pw.w + gap * (pw.w - 1), appleSpring(), label = "w")
    val h by animateDpAsState(cellH * pw.h + gap * (pw.h - 1), appleSpring(), label = "h")

    // iOS sallanması: yalnız düzenlemede (sürüşte düzenleme zaten kapalı); komşular ters yönde.
    val wiggle = if (editing && !dragging) {
        val t = rememberInfiniteTransition(label = "jiggle")
        val a by t.animateFloat(
            -WidgetTokens.JiggleDegrees, WidgetTokens.JiggleDegrees,
            infiniteRepeatable(tween(WidgetTokens.JiggleMs), RepeatMode.Reverse), label = "rot",
        )
        if (index % 2 == 0) a else -a
    } else 0f

    Box(
        Modifier
            .offset { IntOffset(pos.value.x.roundToInt(), pos.value.y.roundToInt()) }
            .size(w, h)
            .zIndex(if (dragging) 2f else 0f)
            .graphicsLayer {
                rotationZ = wiggle
                val s = if (dragging) WidgetTokens.DragScale else 1f
                scaleX = s; scaleY = s
                alpha = if (dragging) 0.92f else 1f
            }
            .then(if (canEdit && !editing) Modifier.longPressCapture(onLongPress) else Modifier),
    ) {
        WidgetContent(pw, env)
        if (editing) {
            // İçeriği (harita, medya) örten dokunma katmanı: sürükle-bırak; APP widget'ında dokun → uygulama seç.
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(pw.item.id) {
                        detectDragGestures(
                            onDragStart = { onDragStart(pos.value) },
                            onDrag = { change, delta -> change.consume(); onDrag(delta) },
                            onDragEnd = onDragEnd,
                            onDragCancel = onDragEnd,
                        )
                    }
                    .pointerInput(pw.item.kind) {
                        detectTapGestures(onTap = { if (pw.item.kind == WidgetKind.APP) onPickApp() })
                    },
            )
            RemoveBadge(onRemove, Modifier.align(Alignment.TopStart))
            if (pw.item.kind.spans.size > 1) {
                ResizeHandle(
                    pw = pw, cellW = cellW, cellH = cellH, gap = gap, onResize = onResize, onEnd = onResizeEnd,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
            Text(
                pw.item.span.toString(),
                style = eyebrow(WidgetTokens.EyebrowText, p.secondaryLabel),
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
                    .appleMaterial(p, 999.dp).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

/** "–" kaldır rozeti: 32dp görünür, 64dp dokunma alanı. */
@Composable
private fun RemoveBadge(onRemove: () -> Unit, modifier: Modifier) {
    val p = LocalApplePalette.current
    Box(
        // Kart sınırının dışına taşan alan dokunuş almaz: rozet köşenin hemen içinde durur.
        modifier.size(TouchTarget).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onRemove)
            .padding(6.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        Box(
            Modifier.size(WidgetTokens.RemoveBadge).clip(CircleShape).background(if (p.dark) Color(0xFF3A3A3C) else Color(0xFFE5E5EA)),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.width(12.dp).height(3.dp).clip(CircleShape).background(p.label)) }
    }
}

/** Köşe tutamağı: sürükle → en yakın izinli kaplam; dokun → sıradaki kaplam. */
@Composable
private fun ResizeHandle(
    pw: PlacedWidget, cellW: Dp, cellH: Dp, gap: Dp,
    onResize: (WidgetSpan) -> Unit, onEnd: () -> Unit, modifier: Modifier,
) {
    val p = LocalApplePalette.current
    val density = LocalDensity.current
    var acc by remember { mutableStateOf(Offset.Zero) }
    val start = remember(pw.item.id) { mutableStateOf(pw.item.span) }
    Box(
        modifier.size(TouchTarget)
            .pointerInput(pw.item.id, pw.item.span) {
                detectTapGestures(onTap = { onResize(WidgetGrid.nextSpan(pw.item.kind, pw.item.span)); onEnd() })
            }
            .pointerInput(pw.item.id) {
                detectDragGestures(
                    onDragStart = { acc = Offset.Zero; start.value = pw.item.span },
                    onDrag = { change, delta ->
                        change.consume()
                        acc += delta
                        val sw = with(density) { (cellW * start.value.w + gap * (start.value.w - 1)).toPx() } + acc.x
                        val sh = with(density) { (cellH * start.value.h + gap * (start.value.h - 1)).toPx() } + acc.y
                        val wc = ((sw + with(density) { gap.toPx() }) / with(density) { (cellW + gap).toPx() }).roundToInt().coerceAtLeast(1)
                        val hc = ((sh + with(density) { gap.toPx() }) / with(density) { (cellH + gap).toPx() }).roundToInt().coerceAtLeast(1)
                        onResize(WidgetGrid.snapSpan(pw.item.kind, wc, hc))
                    },
                    onDragEnd = onEnd,
                    onDragCancel = onEnd,
                )
            },
        contentAlignment = Alignment.BottomEnd,
    ) {
        // iOS'taki gibi köşeye oturan ince yay.
        Canvas(Modifier.padding(10.dp).size(WidgetTokens.ResizeHandle)) {
            val s = 4.dp.toPx()
            drawArc(
                color = p.label, startAngle = 0f, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(-size.width + s / 2, -size.height + s / 2), size = Size(size.width * 2 - s, size.height * 2 - s),
                style = Stroke(s, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * İçerik dokunuşlarını bozmadan uzun basmayı yakalar (harita/medya kartları kendi tıklamalarını alır): parmak
 * uzun basma süresi boyunca kaymadan kalırsa [onLongPress] çağrılır ve hareketin geri kalanı tüketilir.
 */
private fun Modifier.longPressCapture(onLongPress: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var done = false
            while (!done) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id }
                done = c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop
            }
            true
        }
        if (ended == null) {
            onLongPress()
            var up = false
            while (!up) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                ev.changes.forEach { it.consume() }
                up = ev.changes.none { it.pressed }
            }
        }
    }
}

// ------------------------------------------------------------------ üst şerit

@Composable
private fun TopStrip(
    cfg: WidgetHomeConfig,
    env: WidgetEnv,
    units: UnitPrefs,
    networkLabel: String?,
    slopePercent: Float?,
    canEdit: Boolean,
    onEdit: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(WidgetTokens.StripHeight).padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WidgetTokens.StripGap),
    ) {
        cfg.stripSide(StripSide.LEFT).forEach { StripCell(it, env, units, networkLabel, slopePercent) }
        Spacer(Modifier.weight(1f))
        cfg.stripSide(StripSide.RIGHT).forEach { StripCell(it, env, units, networkLabel, slopePercent) }
        if (canEdit) RoundIconButton(Icons.Rounded.MoreHoriz, "Widget'ları düzenle", onEdit)
    }
}

@Composable
private fun StripCell(item: StripItem, env: WidgetEnv, units: UnitPrefs, networkLabel: String?, slopePercent: Float?) {
    val p = LocalApplePalette.current
    val state = env.data.state
    val text = textStyle(WidgetTokens.StripText, FontWeight.SemiBold, p.label)
    val dim = textStyle(WidgetTokens.StripText, FontWeight.Medium, p.secondaryLabel)
    @Suppress("NAME_SHADOWING")
    when (item) {
        StripItem.CLOCK -> Text(rememberClockText(Units.clockPattern(units)), style = text, maxLines = 1)
        StripItem.DATE -> {
            val day = rememberClockText("yyyyMMdd")
            val s = remember(day) { SimpleDateFormat("EEE d MMM", Locale("tr", "TR")).format(Date()) }
            Text(s, style = dim, maxLines = 1)
        }
        StripItem.MODE -> Text(env.mode.title, style = dim, maxLines = 1)
        StripItem.GEAR -> {
            // Vites yalnız doğrulanmış kaynaktan (OverDrive ya da CarPropertyManager okuması).
            val trusted = !state.isDemo || CarPropertyField.GEAR in state.snapshot.carPropertyFields
            val g = state.snapshot.gear.takeIf { trusted && it != Gear.UNKNOWN } ?: return
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Gear.P, Gear.R, Gear.N, Gear.D).forEach {
                    Text(it.name, style = if (it == g) text else textStyle(WidgetTokens.StripText, FontWeight.Medium, p.tertiaryLabel))
                }
            }
        }
        StripItem.BATTERY -> {
            val soc = state.snapshot.socPercent?.takeIf { !state.isDemo && it.isFinite() } ?: return
            val color = when { state.isCharging() -> p.green; soc < 20f -> p.orange; else -> p.label }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BatteryGlyph(soc / 100f, color)
                Text("${soc.toInt()}%", style = text, maxLines = 1)
            }
        }
        StripItem.NETWORK -> {
            val n = networkLabel?.takeIf { it.isNotBlank() && it != "—" } ?: return
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    if (n.contains("wi", ignoreCase = true)) Icons.Rounded.Wifi else Icons.Rounded.SettingsInputAntenna,
                    null, tint = p.secondaryLabel, modifier = Modifier.size(WidgetTokens.StripGlyph),
                )
                Text(n, style = dim, maxLines = 1)
            }
        }
        StripItem.TEMP -> {
            val w = env.data.weather ?: return
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(weatherIcon(w.code), null, tint = p.secondaryLabel, modifier = Modifier.size(WidgetTokens.StripGlyph))
                Text(Units.temperature(w.tempC.toDouble(), units), style = text, maxLines = 1)
            }
        }
        StripItem.SLOPE -> {
            val s = slopePercent?.takeIf { it.isFinite() } ?: return
            val icon = when { s > 1f -> Icons.Rounded.TrendingUp; s < -1f -> Icons.Rounded.TrendingDown; else -> Icons.Rounded.TrendingFlat }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, null, tint = p.secondaryLabel, modifier = Modifier.size(WidgetTokens.StripGlyph))
                Text("${s.roundToInt()}%", style = text, maxLines = 1)
            }
        }
    }
}

/** İnce çizgili pil simgesi (SF Symbols hissi): gövde + uç + doluluk. */
@Composable
private fun BatteryGlyph(level: Float, color: Color) {
    val p = LocalApplePalette.current
    Canvas(Modifier.width(30.dp).height(14.dp)) {
        val s = 1.5.dp.toPx()
        val bodyW = size.width - 3.dp.toPx()
        drawRoundRect(p.secondaryLabel, Offset(s / 2, s / 2), Size(bodyW - s, size.height - s), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()), style = Stroke(s))
        drawRoundRect(p.secondaryLabel, Offset(bodyW + 1.dp.toPx(), size.height * 0.32f), Size(2.dp.toPx(), size.height * 0.36f), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
        val inset = 2.5.dp.toPx()
        val fillW = (bodyW - inset * 2) * level.coerceIn(0f, 1f)
        if (fillW > 0f) drawRoundRect(color, Offset(inset, inset), Size(fillW, size.height - inset * 2), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    }
}

// ------------------------------------------------------------------ düzenleme araç çubuğu

@Composable
private fun EditToolbar(
    portrait: Boolean,
    page: WidgetMode,
    onPage: (WidgetMode) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onLayout: () -> Unit,
    onDone: () -> Unit,
) {
    val actions: @Composable () -> Unit = {
        RoundIconButton(Icons.Rounded.Add, "Widget ekle", onAdd, filled = true)
        PillButton("Ayarlar", onSettings, modifier = Modifier.height(TouchTarget))
        PillButton("Düzen", onLayout, modifier = Modifier.height(TouchTarget))
    }
    val pages: @Composable () -> Unit = {
        CupertinoSegmented(WidgetMode.entries.map { it.title }, page.ordinal, { onPage(WidgetMode.entries[it]) }, large = true)
    }
    if (portrait) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WidgetTokens.Gap)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                actions()
                Spacer(Modifier.weight(1f))
                PillButton("Bitti", onDone, primary = true, modifier = Modifier.height(TouchTarget))
            }
            pages()
        }
    } else {
        Row(Modifier.fillMaxWidth().height(WidgetTokens.StripHeight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            actions()
            Spacer(Modifier.weight(1f))
            pages()
            PillButton("Bitti", onDone, primary = true, modifier = Modifier.height(TouchTarget))
        }
    }
}

// ------------------------------------------------------------------ alt çubuk

/** Alt çubuk ve ayarlar için kısayol görünümü (yalnız ApplePalette renkleri). */
internal data class DockLook(val title: String, val icon: ImageVector, val tint: Color)

internal fun dockLook(id: String, p: ApplePalette, apps: List<AppEntry>): DockLook = when (id) {
    "navigation" -> DockLook("Harita", Icons.Rounded.Map, p.blue)
    "ar" -> DockLook("AR Nav", Icons.Rounded.Navigation, p.blue)
    "carplay" -> DockLook("CarPlay", Icons.Rounded.CastConnected, p.green)
    "media" -> DockLook("Medya", Icons.Rounded.PlayCircle, p.pink)
    "iptv" -> DockLook("TV", Icons.Rounded.LiveTv, p.indigo)
    "cluster" -> DockLook("Kadran", Icons.Rounded.Speed, p.indigo)
    "vehicle" -> DockLook("Araç", Icons.Rounded.DirectionsCar, p.blue)
    "sentry" -> DockLook("Nöbetçi", Icons.Rounded.Shield, p.teal)
    "telemetry" -> DockLook("Sürüş ve enerji", Icons.Rounded.BatteryChargingFull, p.green)
    "surround" -> DockLook("360° Görüş", Icons.Rounded.Camera, p.indigo)
    WidgetDock.APPS_ID -> DockLook("Uygulamalar", Icons.Rounded.Apps, p.gray)
    WidgetDock.RECENTS_ID -> DockLook("Son kullanılanlar", Icons.Rounded.Restore, p.gray)
    else -> {
        val pkg = id.removePrefix(WidgetDock.APP_PREFIX)
        DockLook(apps.firstOrNull { it.packageName == pkg }?.label ?: pkg, Icons.Rounded.Apps, p.gray)
    }
}

@Composable
private fun BottomBar(dock: List<String>, apps: List<AppEntry>, recentsOpen: Boolean, onOpen: (String) -> Unit) {
    val p = LocalApplePalette.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.appleMaterial(p, WidgetTokens.BarCorner).horizontalScroll(rememberScrollState()).padding(WidgetTokens.BarPadding),
            horizontalArrangement = Arrangement.spacedBy(WidgetTokens.BarPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Uygulama kısayolu: gizlenmiş ya da kaldırılmışsa çubukta görünmez (apps = görünür liste).
            dock.filter { id -> !id.startsWith(WidgetDock.APP_PREFIX) || apps.any { it.packageName == id.removePrefix(WidgetDock.APP_PREFIX) } }.forEach { id ->
                val look = dockLook(id, p, apps)
                val selected = id == WidgetDock.RECENTS_ID && recentsOpen
                Box(
                    Modifier.size(WidgetTokens.BarItem)
                        .styledButton(if (selected) ButtonRole.Selected else ButtonRole.Ghost, ContinuousRoundedShape(20.dp), { onOpen(id) }),
                    contentAlignment = Alignment.Center,
                ) {
                    if (id.startsWith(WidgetDock.APP_PREFIX)) {
                        WidgetAppIcon(apps.firstOrNull { it.packageName == id.removePrefix(WidgetDock.APP_PREFIX) }, WidgetTokens.BarIcon)
                    } else IconTile(look.icon, look.tint, WidgetTokens.BarIcon)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ son kullanılanlar paneli

@Composable
private fun RecentsPanel(result: RecentApps.Result?, onLaunch: (AppEntry) -> Unit, onGrant: () -> Unit) {
    val p = LocalApplePalette.current
    Column(
        Modifier.widthIn(max = WidgetTokens.SheetMaxWidth)
            .appleMaterial(p, WidgetTokens.SheetCorner)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .padding(WidgetTokens.PaddingLarge),
        verticalArrangement = Arrangement.spacedBy(WidgetTokens.Gap),
    ) {
        Text("SON KULLANILANLAR", style = eyebrow(WidgetTokens.EyebrowText, p.secondaryLabel))
        val apps = result?.apps.orEmpty()
        if (apps.isEmpty()) {
            Text(
                if (result == null) "Yükleniyor…" else "Henüz uygulama açılmadı. Uygulama Arşivi'nden açtıklarınız burada görünür.",
                style = textStyle(WidgetTokens.BodyText, FontWeight.Medium, p.secondaryLabel),
            )
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                apps.forEach { a ->
                    Column(
                        Modifier.width(WidgetTokens.RecentCell)
                            .styledButton(ButtonRole.Ghost, ContinuousRoundedShape(20.dp), { onLaunch(a) })
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WidgetAppIcon(a, WidgetTokens.RecentIcon)
                        Text(a.label, style = textStyle(WidgetTokens.EyebrowText, FontWeight.Medium, p.label), maxLines = 1)
                    }
                }
            }
        }
        if (result?.source == RecentSource.OWN) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetTokens.Gap)) {
                Text(
                    "Yalnız bivaydi'den açılanlar. Tüm uygulamalar için Kullanım erişimi verin.",
                    style = textStyle(WidgetTokens.EyebrowText, FontWeight.Medium, p.tertiaryLabel),
                    modifier = Modifier.weight(1f),
                )
                PillButton("Erişim ver", onGrant, modifier = Modifier.height(TouchTarget))
            }
        }
    }
}
