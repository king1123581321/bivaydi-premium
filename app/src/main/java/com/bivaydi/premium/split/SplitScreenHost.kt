package com.bivaydi.premium.split

import com.bivaydi.premium.core.ui.screenEnter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.bivaydi.premium.core.ui.CameraElsewhereCard
import com.bivaydi.premium.core.ui.CarLayoutMetrics
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.SplitAxis
import com.bivaydi.premium.core.ui.SplitDivider
import com.bivaydi.premium.core.ui.SplitPaneHeader
import com.bivaydi.premium.core.ui.SplitPaneLayout
import com.bivaydi.premium.core.ui.SplitPickerOption
import com.bivaydi.premium.core.ui.SplitPickerSheet
import com.bivaydi.premium.core.ui.SplitRatio
import com.bivaydi.premium.core.ui.SplitSlot
import com.bivaydi.premium.core.ui.SplitTokens
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.feature.navigation.LiveMapBudget
import com.bivaydi.premium.feature.navigation.LocalLiveMapBudget
import com.bivaydi.premium.feature.navigation.rememberLiveMapBudget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.reflect.KProperty

/**
 * Bölünmüş ekran isteği (kısayol / ekran görüntüsü testleri): `--es split ar,iptv --ef split_ratio 0.6`,
 * `--es split off`, isteğe bağlı `--es split_axis side|stack` (o anki ekran yönü için).
 */
data class SplitRequest(val first: String?, val second: String?, val ratio: Float?, val axis: SplitAxis?, val off: Boolean)

object SplitRequests {
    val pending = MutableStateFlow<SplitRequest?>(null)

    /** "ar,iptv" → istek; "off" → kapat. Boş/bozuk → null. */
    fun parse(spec: String?, ratio: Float?, axis: String?): SplitRequest? {
        val raw = spec?.trim()?.lowercase() ?: return null
        val ax = when (axis?.trim()?.lowercase()) {
            "side", "yan", "yanyana", "sbs" -> SplitAxis.SideBySide
            "stack", "stacked", "ust-alt", "ustalt", "top" -> SplitAxis.Stacked
            else -> null
        }
        if (raw in setOf("off", "kapat", "0", "false")) return SplitRequest(null, null, null, null, off = true)
        val ids = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return null
        return SplitRequest(ids.getOrNull(0), ids.getOrNull(1), ratio?.takeIf { !it.isNaN() }, ax, off = false)
    }
}

/**
 * Bölünmüş ekran denetleyicisi (anlık durum). Kökteki `selected` bu nesneye devredilir:
 * tek ekranda tek içerik, bölünmüşte ODAKLI bölmenin içeriği okunur/yazılır — böylece dock, sekme istekleri,
 * rota gelen kutusu, Geliştiriciye Yaz gibi tüm mevcut `selected = …` yolları bölünmüş ekranda da çalışır.
 * Bölmeye konamayan bir içerik (Ana ekran) istenirse bölünmüş ekran kapanır, düzen saklı kalır.
 */
@Stable
class SplitController internal constructor(
    private val singleState: MutableState<String>,
    initial: SplitConfig,
    private val persist: (SplitConfig) -> Unit,
) {
    var session by mutableStateOf(SplitSession(first = initial.first, second = initial.second))
        private set
    var config by mutableStateOf(initial)
        private set

    val active: Boolean get() = session.active

    /** Ekranda görünen içerikler (bölünmüşte iki, değilse bir). */
    val visible: List<String> get() = if (session.active) listOf(session.first, session.second) else listOf(singleState.value)

    var selected: String
        get() = if (session.active) session.focused else singleState.value
        set(v) {
            if (session.active && SplitRouting.canPane(v)) {
                update(SplitRouting.navigate(session, v))
            } else {
                if (session.active) session = session.copy(active = false)
                singleState.value = v
            }
        }

    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = selected
    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { selected = value }

    /** Aç (dock'ta uzun basma için [with]); zaten açıksa [with] odaklı bölmeye gelir. */
    fun open(with: String? = null) {
        if (session.active) { with?.let { selected = it }; return }
        update(SplitRouting.open(singleState.value, config, with))
    }

    fun toggle() { if (session.active) close(session.focus.other) else open() }

    fun navigateFrom(pane: SplitPane, id: String) {
        if (!session.active) { selected = id; return }
        if (!SplitRouting.canPane(id)) { selected = id; return }
        update(SplitRouting.navigateFrom(session, pane, id))
    }

    fun pick(pane: SplitPane, id: String) = update(SplitRouting.pick(session, pane, id))

    fun swap() = update(SplitRouting.swap(session))

    fun focus(pane: SplitPane) { if (session.active && session.focus != pane) session = session.copy(focus = pane) }

    fun takeCamera(pane: SplitPane) = update(SplitRouting.takeCamera(session, pane))

    /** Bölmeyi kapat: öbür bölmenin içeriği tek ekranda kalır. */
    fun close(pane: SplitPane) {
        if (!session.active) return
        val keep = SplitRouting.survivorOnClose(session, pane)
        session = session.copy(active = false)
        singleState.value = keep
    }

    /** Ayırıcı bırakıldığında / çift dokunmada: oran kalıcı (yön başına). */
    fun commitRatio(landscape: Boolean, r: Float) = save(config.withRatio(landscape, r))

    fun setAxis(landscape: Boolean, a: SplitAxis) = save(config.withAxis(landscape, a))

    /** Dış istek (intent): içerikler, oran, diziliş. */
    fun applyRequest(req: SplitRequest, landscape: Boolean, resolve: (String) -> String) {
        if (req.off) { if (session.active) close(session.focus.other); return }
        req.ratio?.let { save(config.withRatio(landscape, it)) }
        req.axis?.let { save(config.withAxis(landscape, it)) }
        val a = req.first?.let(resolve)?.takeIf(SplitRouting::canPane)
        val b = req.second?.let(resolve)?.takeIf(SplitRouting::canPane)
        val first = a ?: config.first
        val second = (b ?: config.second).takeIf { it != first } ?: SplitRouting.fallbackOther(first)
        update(SplitRouting.settle(SplitSession(true, first, second, SplitPane.First)))
    }

    private fun update(s: SplitSession) {
        session = s
        if (s.active) save(config.copy(first = s.first, second = s.second))
    }

    private fun save(c: SplitConfig) {
        if (c == config) return
        config = c
        persist(c)
    }
}

@Composable
fun rememberSplitController(singleState: MutableState<String>, initial: () -> SplitConfig, persist: (SplitConfig) -> Unit): SplitController {
    val save by rememberUpdatedState(persist)
    return remember { SplitController(singleState, initial()) { save(it) } }
}

/** Bölme seçicisinin öğeleri ve başlık/simge çözümü (uygulama kökü verir; palet/TV sekmesi değişince yeniden kurulur). */
@Stable
class SplitCatalog(
    val options: List<SplitPickerOption>,
    /** Seçici kimliği → bölme içeriği (ör. "live"/"vod" → "iptv"; TV merkezinin sekmesini de seçer). */
    val resolve: (String) -> String,
    /** Bölme içeriği → seçicide vurgulanacak kimlik. */
    val highlight: (String) -> String,
    val title: (String) -> String,
    val icon: (String) -> ImageVector,
    val tint: (String) -> Color,
)

/**
 * Bölünmüş ekran ana bileşeni. Tek ekranda yalnız [content]'i tam alanda çizer (mevcut davranış);
 * bölünmüşte iki bölme + ayırıcı. Bölmeler içerik kimliğiyle anahtarlanır: açma/kapama/yer değiştirmede kalan bölmenin
 * içeriği (AR kamerası, harita, oynatıcı yüzeyi) yeniden oluşturulmaz. Her bölme gerçek boyutuyla ölçülür
 * ([LocalCarMetrics] bölme yüksekliğinden) → ≤520dp kompakt kuralları kendiliğinden devreye girer.
 * Ekranda en fazla 2 canlı harita: [LocalLiveMapBudget] bölünmüşte 2, tek ekranda sınırsız.
 *
 * [content]: (içerik kimliği, bölme içi gezinme, değiştirici).
 */
@Composable
fun SplitScreenHost(
    controller: SplitController,
    catalog: SplitCatalog,
    landscape: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (id: String, navigate: (String) -> Unit, modifier: Modifier) -> Unit,
) {
    val session = controller.session
    val active = session.active
    val config = controller.config
    val axis = config.axis(landscape)
    val scope = rememberCoroutineScope()

    // Açılış yayı (0 → 1); kapanış anında (kalan bölme hemen tam alan).
    val reveal = remember { Animatable(if (active) 1f else 0f) }
    LaunchedEffect(active) { if (active) reveal.animateTo(1f, appleSpring()) else reveal.snapTo(0f) }

    // Oran: sürüklerken anında, bırakınca 1/3 · 1/2 · 2/3'e yakınsa yayla oturur; yön başına saklı.
    val ratio = remember(landscape) { Animatable(config.ratio(landscape)) }
    var dragging by remember { mutableStateOf(false) }
    var dragStart by remember { mutableStateOf(SplitRatio.DEFAULT) }
    var dragAccum by remember { mutableStateOf(0f) }
    val savedRatio = config.ratio(landscape)
    LaunchedEffect(savedRatio, landscape) { if (!dragging && ratio.value != savedRatio) ratio.animateTo(savedRatio, appleSpring()) }

    val budget = rememberLiveMapBudget(if (active) LiveMapBudget.DEFAULT_CAP else LiveMapBudget.UNLIMITED)
    val density = LocalDensity.current

    CompositionLocalProvider(LocalLiveMapBudget provides budget) {
        BoxWithConstraints(modifier.clipToBounds()) {
            val totalPx = with(density) {
                ((if (axis == SplitAxis.SideBySide) maxWidth else maxHeight) - SplitTokens.DividerTouch).toPx()
            }
            SplitPaneLayout(axis = axis, ratio = ratio.value, reveal = reveal.value, modifier = Modifier.fillMaxSize()) {
                val panes = if (active) listOf(SplitPane.First, SplitPane.Second) else listOf(null)
                for (pane in panes) {
                    val id = if (pane == null) controller.selected else session.content(pane)
                    key(id) {
                        PaneFrame(
                            id = id, pane = pane, controller = controller, catalog = catalog, axis = axis,
                            landscape = landscape, reveal = reveal.value, content = content,
                            // Yeni ekran: HMI Kit yayıyla (0.94 → 1 + soluklaşma); sürüşte yalnız kısa soluklaşma.
                            modifier = Modifier.layoutId(SplitSlot.Pane).screenEnter(),
                        )
                    }
                }
                if (active) {
                    SplitDivider(
                        axis = axis,
                        onDragStart = { dragging = true; dragStart = ratio.value; dragAccum = 0f },
                        onDrag = { d ->
                            dragAccum += d
                            val r = SplitRatio.dragged(dragStart, dragAccum, totalPx)
                            scope.launch { ratio.snapTo(r) }
                        },
                        onDragEnd = {
                            val target = SplitRatio.snap(ratio.value)
                            scope.launch { ratio.animateTo(target, appleSpring()); dragging = false }
                            controller.commitRatio(landscape, target)
                        },
                        onDoubleTap = {
                            scope.launch { ratio.animateTo(SplitRatio.DEFAULT, appleSpring()) }
                            controller.commitRatio(landscape, SplitRatio.DEFAULT)
                        },
                        modifier = Modifier.layoutId(SplitSlot.Divider),
                    )
                }
            }
        }
    }
}

/** Tek bölme: (bölünmüşte) cam başlık + içerik; odak halkası, dokununca odak, kamera hakemliği. */
@Composable
private fun PaneFrame(
    id: String,
    pane: SplitPane?,
    controller: SplitController,
    catalog: SplitCatalog,
    axis: SplitAxis,
    landscape: Boolean,
    reveal: Float,
    content: @Composable (id: String, navigate: (String) -> Unit, modifier: Modifier) -> Unit,
    modifier: Modifier,
) {
    val p = LocalApplePalette.current
    val session = controller.session
    val split = pane != null && session.active
    val focused = split && session.focus == pane
    val paneNow by rememberUpdatedState(pane)
    var picker by remember { mutableStateOf(false) }
    val ring by animateColorAsState(
        if (focused) p.blue.copy(alpha = SplitTokens.FocusRingAlpha) else Color.Transparent, appleSpring(), label = "paneRing",
    )
    val headerSpace = if (split) (SplitTokens.HeaderHeight + SplitTokens.HeaderGap) * reveal.coerceIn(0f, 1f) else 0.dp

    Column(
        modifier.fillMaxSize().pointerInput(Unit) {
            // Bölmeye dokunmak onu odaklar (dokunuş tüketilmez; içerik normal çalışır).
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                paneNow?.let { controller.focus(it) }
            }
        },
    ) {
        // Başlık alanı her zaman var (yüksekliği 0 olabilir): içerik grubu yerinden oynamaz, bölünmüşe geçişte yeniden kurulmaz.
        Box(Modifier.fillMaxWidth().height(headerSpace).clipToBounds()) {
            if (split && pane != null) {
                SplitPaneHeader(
                    title = catalog.title(id), icon = catalog.icon(id), tint = catalog.tint(id),
                    focused = focused, axis = axis,
                    onPick = { controller.focus(pane); picker = true },
                    onSwap = { controller.swap() },
                    onClose = { controller.close(pane) },
                    modifier = Modifier.height(SplitTokens.HeaderHeight),
                )
                if (picker) {
                    Popup(
                        alignment = Alignment.TopStart,
                        offset = with(LocalDensity.current) { IntOffset(0, (SplitTokens.HeaderHeight + SplitTokens.HeaderGap).roundToPx()) },
                        onDismissRequest = { picker = false },
                        properties = PopupProperties(focusable = true),
                    ) {
                        CompositionLocalProvider(LocalApplePalette provides p) {
                            SplitPickerSheet(
                                options = catalog.options,
                                selectedId = catalog.highlight(id),
                                axis = axis,
                                axisCaption = if (landscape) "Yatay ekranda düzen" else "Dikey ekranda düzen",
                                onPick = { opt -> picker = false; controller.pick(pane, catalog.resolve(opt)) },
                                onAxis = { a -> controller.setAxis(landscape, a) },
                            )
                        }
                    }
                }
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(1f)
                .border(SplitTokens.FocusRing, ring, ContinuousRoundedShape(SplitTokens.PaneCorner)),
        ) {
            // Bölünmüşte bölme kendi yüksekliğiyle ölçülür (≤520dp → kompakt kurallar); tek ekranda pencereninki kalır.
            val paneMetrics = remember(maxHeight) { CarLayoutMetrics.fromHeight(maxHeight) }
            val metrics = if (split) paneMetrics else LocalCarMetrics.current
            CompositionLocalProvider(LocalCarMetrics provides metrics) {
                val navigate: (String) -> Unit = { target ->
                    val pn = paneNow
                    if (pn != null && controller.active) controller.navigateFrom(pn, target) else controller.selected = target
                }
                if (pane != null && PaneCamera.blocked(session, pane)) {
                    CameraElsewhereCard(
                        title = catalog.title(id),
                        onTakeHere = { controller.takeCamera(pane) },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    content(id, navigate, Modifier.fillMaxSize())
                }
            }
        }
    }
}
