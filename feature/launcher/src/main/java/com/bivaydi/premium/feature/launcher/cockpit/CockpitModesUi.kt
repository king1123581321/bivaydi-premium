package com.bivaydi.premium.feature.launcher.cockpit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalCarWash
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.ModeTokens
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.PinDots
import com.bivaydi.premium.core.ui.PinPad
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.labelStyle
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.secondaryStyle
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.ui.titleStyle
import com.bivaydi.premium.core.vehicle.extras.CarWashSession
import com.bivaydi.premium.core.vehicle.extras.CockpitMode
import com.bivaydi.premium.core.vehicle.extras.CockpitModes
import com.bivaydi.premium.core.vehicle.extras.PinHasher
import com.bivaydi.premium.core.vehicle.extras.PinResult
import com.bivaydi.premium.core.vehicle.extras.RestRules
import com.bivaydi.premium.core.vehicle.extras.RestSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * Kokpit modları (Vale / Oto Yıkama / Mola) ve P-Kilidi arayüzü. HEPSİ YALNIZ UYGULAMA İÇİ:
 * araca hiçbir komut gönderilmez; ayna/sensör/silecek gibi ayarları kullanıcı aracın kendi menüsünden yapar.
 */

private fun CockpitMode.icon(): ImageVector = when (this) {
    CockpitMode.NORMAL -> Icons.Rounded.DirectionsCar
    CockpitMode.VALET -> Icons.Rounded.VpnKey
    CockpitMode.CAR_WASH -> Icons.Rounded.LocalCarWash
    CockpitMode.REST -> Icons.Rounded.LocalCafe
}

/**
 * 2×2 mod seçici (Aracım kartı ve Ayarlar). Etkin mod mavi kenar + mavi simge (etkileşim).
 * Vale'yi açmak PIN belirlenmesini, kapatmak PIN'i ister. Yıkama/Mola yalnız dururken başlar.
 */
@Composable
fun CockpitModePicker(
    modes: CockpitModes,
    stationary: Boolean,
    onStartCarWash: () -> Unit,
    onStartRest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val valet by modes.valet.collectAsState()
    val wash by modes.carWash.collectAsState()
    val rest by modes.rest.collectAsState()
    val current = when {
        wash != null -> CockpitMode.CAR_WASH
        rest != null -> CockpitMode.REST
        valet -> CockpitMode.VALET
        else -> CockpitMode.NORMAL
    }
    var pinFlow by remember { mutableStateOf<PinFlow?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(note) { if (note != null) { delay(4_000); note = null } }

    fun select(mode: CockpitMode) {
        when (mode) {
            CockpitMode.NORMAL -> if (valet) pinFlow = PinFlow.DISABLE_VALET
            CockpitMode.VALET -> if (!valet) {
                if (modes.hasPin()) modes.enableValet() else pinFlow = PinFlow.SET_AND_ENABLE
            }
            CockpitMode.CAR_WASH -> if (stationary) onStartCarWash() else note = "Oto Yıkama yalnız araç dururken başlar"
            CockpitMode.REST -> if (stationary) onStartRest() else note = "Mola yalnız araç dururken başlar"
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("MOD", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
        listOf(CockpitMode.NORMAL to CockpitMode.VALET, CockpitMode.CAR_WASH to CockpitMode.REST).forEach { (a, b) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeTile(a, a == current, Modifier.weight(1f)) { select(a) }
                ModeTile(b, b == current, Modifier.weight(1f)) { select(b) }
            }
        }
        Text(
            note ?: if (valet) "Vale açık: kayıtlı yerler, geçmiş, mesajlar ve Nöbetçi kayıtları bu uygulamada gizli."
            else "Modlar yalnız bu uygulamada çalışır; araca komut gönderilmez.",
            style = m.labelStyle(if (note != null) p.orange else p.secondaryLabel), maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
    pinFlow?.let { flow -> ValetPinDialog(flow, modes, onDone = { pinFlow = null }, onDismiss = { pinFlow = null }) }
}

@Composable
private fun ModeTile(mode: CockpitMode, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val shape = RoundedCornerShape(m.innerCorner)
    val edge by animateColorAsState(if (active) p.blue else p.border, appleSpring(), label = "modeEdge")
    val fg by animateColorAsState(if (active) p.blue else p.label, appleSpring(), label = "modeFg")
    Row(
        modifier.height(ModeTokens.ModeTile).clip(shape).background(p.surfaceElevated).border(if (active) 2.dp else 1.dp, edge, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(mode.icon(), null, tint = fg, modifier = Modifier.size(24.dp))
        Text(mode.label, style = textStyle(m.secondarySize, FontWeight.SemiBold, fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** P-Kilidi: ayar değil, değişmez kural — anahtarsız bilgi satırı (Aracım kartı). */
@Composable
fun PLockLine(modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Rounded.Lock, null, tint = p.green, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text("P-Kilidi · Her zaman açık", style = m.secondaryStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Video yalnız P'de oynar", style = m.labelStyle(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------------------------------------------------------------- PIN

enum class PinFlow { SET_AND_ENABLE, DISABLE_VALET, CHANGE }

/**
 * PIN penceresi (Material iletişim kutusu değil: cam kart + iOS tarzı noktalar ve 76dp tuşlar).
 *  - SET_AND_ENABLE: yeni PIN → tekrar → Vale açılır.
 *  - DISABLE_VALET: PIN → Vale kapanır.
 *  - CHANGE: eski PIN → yeni PIN → tekrar.
 */
@Composable
fun ValetPinDialog(flow: PinFlow, modes: CockpitModes, onDone: () -> Unit, onDismiss: () -> Unit) {
    val p = LocalApplePalette.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.appleMaterial(p, 36.dp).padding(32.dp)) {
            PinEntry(flow, modes, onDone, onCancel = onDismiss)
        }
    }
}

/** Vale açıkken kilitli sayfaların yerine (Ayarlar, geçmiş, Nöbetçi): doğru PIN Vale'yi kapatır. */
@Composable
fun ValetLockedPage(modes: CockpitModes, modifier: Modifier = Modifier, onUnlocked: () -> Unit = {}) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        PinEntry(PinFlow.DISABLE_VALET, modes, onDone = onUnlocked, onCancel = null)
    }
}

private enum class PinStage { OLD, NEW, CONFIRM }

@Composable
private fun PinEntry(flow: PinFlow, modes: CockpitModes, onDone: () -> Unit, onCancel: (() -> Unit)?) {
    val p = LocalApplePalette.current
    var stage by remember(flow) {
        mutableStateOf(if (flow == PinFlow.SET_AND_ENABLE || (flow == PinFlow.CHANGE && !modes.hasPin())) PinStage.NEW else PinStage.OLD)
    }
    var entered by remember { mutableStateOf("") }
    var firstNew by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var lockedUntil by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lockedUntil) {
        while (System.currentTimeMillis() < lockedUntil) { now = System.currentTimeMillis(); delay(500) }
        now = System.currentTimeMillis()
    }
    val locked = now < lockedUntil

    val title = when (stage) {
        PinStage.OLD -> if (flow == PinFlow.CHANGE) "Mevcut PIN" else "Vale Modunu kapat"
        PinStage.NEW -> "Yeni 4 haneli PIN"
        PinStage.CONFIRM -> "PIN'i tekrar girin"
    }
    val subtitle = error ?: when {
        locked -> "Çok fazla deneme. ${((lockedUntil - now) / 1000) + 1} sn bekleyin."
        stage == PinStage.OLD && flow == PinFlow.DISABLE_VALET -> "Kişisel veriler bu uygulamada gizli. Kapatmak için PIN girin."
        stage == PinStage.NEW -> "Vale Modu yalnız bu uygulamayı kilitler; aracın kendi menüleri etkilenmez."
        else -> " "
    }

    fun submit(pin: String) {
        when (stage) {
            PinStage.OLD -> {
                val r = if (flow == PinFlow.DISABLE_VALET) modes.disableValet(pin) else modes.verifyPin(pin)
                when (r) {
                    PinResult.Ok -> if (flow == PinFlow.CHANGE) { stage = PinStage.NEW; error = null } else onDone()
                    is PinResult.Wrong -> error = "Yanlış PIN · ${r.attemptsLeft} deneme kaldı"
                    is PinResult.Locked -> { error = null; lockedUntil = System.currentTimeMillis() + r.remainingMs; now = System.currentTimeMillis() }
                    PinResult.NoPin -> { stage = PinStage.NEW; error = null }
                }
            }
            PinStage.NEW -> { firstNew = pin; stage = PinStage.CONFIRM; error = null }
            PinStage.CONFIRM -> if (pin == firstNew && modes.setPin(pin)) {
                if (flow == PinFlow.SET_AND_ENABLE) modes.enableValet()
                onDone()
            } else {
                error = "PIN'ler eşleşmedi, yeniden belirleyin"
                firstNew = ""
                stage = PinStage.NEW
            }
        }
        entered = ""
    }

    val header: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusGlyph(Icons.Rounded.Lock, if (error != null || locked) p.orange else p.blue, 72.dp)
            Text(title, style = displayNumber(28.sp, FontWeight.SemiBold, p.label).copy(fontFeatureSettings = null), maxLines = 1)
            Text(
                subtitle, style = textStyle(MinLabelSize, FontWeight.Medium, if (error != null || locked) p.orange else p.secondaryLabel),
                textAlign = TextAlign.Center, maxLines = 3, modifier = Modifier.widthIn(max = 360.dp),
            )
            PinDots(entered.length, PinHasher.LENGTH, error = error != null, modifier = Modifier.padding(top = 8.dp))
            if (onCancel != null) PillButton("Vazgeç", onCancel, modifier = Modifier.padding(top = 8.dp).height(TouchTarget))
        }
    }
    val pad: @Composable () -> Unit = {
        PinPad(
            onDigit = { d ->
                if (entered.length < PinHasher.LENGTH) {
                    entered += d
                    error = null
                    if (entered.length == PinHasher.LENGTH) submit(entered)
                }
            },
            onDelete = { entered = entered.dropLast(1) },
            enabled = !locked,
        )
    }
    // Yatay (≥ 1,2 oran): yan yana — 480dp yükseklikte de taşmaz. Dikey: alt alta, gerekirse kaydırılır.
    BoxWithConstraints {
        if (maxWidth > maxHeight * 1.2f || maxHeight < 640.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
                header(); pad()
            }
        } else {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(32.dp),
            ) { header(); pad() }
        }
    }
}

// ---------------------------------------------------------------- Oto Yıkama

/**
 * Oto Yıkama ekranı (tam ekran): kontrol listesi (aracın KENDİ menüsünden yapılacaklar), Nöbetçi ve kamera
 * duraklatıldı bilgisi. Dokunmalar kapalı; yalnız büyük "Bitir" düğmesi basılı tutularak (su/fırça yanlış
 * dokunmasın) çalışır. Araca hiçbir komut gönderilmez.
 */
@Composable
fun CarWashScreen(session: CarWashSession, onFinish: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(15_000) } }
    val elapsed = RestRules.elapsedText(now - session.startedAtMs)

    // Tüm dokunmalar burada biter (alttaki hiçbir şeye geçmez); yalnız Bitir düğmesi kendi hareketini işler.
    Box(
        modifier.fillMaxSize().background(p.background)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .padding(32.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth > maxHeight
            val info: @Composable (Modifier) -> Unit = { mod ->
                Column(mod, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("OTO YIKAMA MODU · $elapsed", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
                    Text("Yıkamaya hazır", style = displayNumber(44.sp, FontWeight.SemiBold, p.label).copy(fontFeatureSettings = null), maxLines = 1)
                    Text(
                        "Ekran dokunmaya kapalı. Bu uygulamada Nöbetçi kaydı ile kör nokta ve AR kamerası duraklatıldı.",
                        style = m.secondaryStyle(p.secondaryLabel), maxLines = 3,
                    )
                    Text(
                        "Bu uygulama araca komut göndermez.", style = m.labelStyle(p.secondaryLabel), maxLines = 1,
                    )
                }
            }
            val checklist: @Composable (Modifier) -> Unit = { mod ->
                Column(mod.appleMaterial(p, m.cardCorner).padding(vertical = 8.dp)) {
                    Text(
                        "ARACIN KENDİ MENÜSÜNDEN", style = eyebrow(m.labelSize, p.secondaryLabel),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                    CheckRow(Icons.Rounded.Flip, "Aynaları katlayın", p.blue)
                    CheckRow(Icons.Rounded.SettingsInputAntenna, "Park sensörlerini kapatın", p.blue)
                    CheckRow(Icons.Rounded.Opacity, "Otomatik silecekleri kapatın", p.blue)
                    CheckRow(Icons.Rounded.ArrowUpward, "Camları ve tavanı kapatın", p.blue, divider = false)
                }
            }
            val finish: @Composable (Modifier) -> Unit = { mod -> HoldToFinishButton("Bitir", "Bitirmek için basılı tutun", onFinish, mod) }
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                        info(Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Rounded.VideocamOff, null, tint = p.secondaryLabel, modifier = Modifier.size(24.dp))
                            Text("Kameralar ve Nöbetçi yıkama bitince geri açılır", style = m.labelStyle(p.secondaryLabel), maxLines = 2)
                        }
                        finish(Modifier.fillMaxWidth())
                    }
                    checklist(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    info(Modifier.fillMaxWidth())
                    checklist(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()))
                    Box(Modifier.weight(1f))
                    finish(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun CheckRow(icon: ImageVector, text: String, tint: Color, divider: Boolean = true) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = TouchTarget).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconTile(icon, tint, 40.dp)
            Text(text, style = m.titleStyle(p.label), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (divider) Box(Modifier.fillMaxWidth().padding(start = 76.dp).height(1.dp).background(p.separator))
    }
}

/** Basılı tutunca dolan büyük düğme (≈1,2 sn); erken bırakılırsa yayla geri döner. */
@Composable
private fun HoldToFinishButton(label: String, hint: String, onFinish: () -> Unit, modifier: Modifier) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(m.cardCorner)
    Box(
        modifier.height(ModeTokens.FinishButtonHeight).clip(shape).background(p.surfaceElevated).border(1.dp, p.border, shape)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                        onFinish()
                    }
                    tryAwaitRelease()
                    if (progress.value < 1f) {
                        job.cancel()
                        scope.launch { progress.animateTo(0f, appleSpring()) }
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(progress.value).background(p.blue))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = displayNumber(34.sp, FontWeight.SemiBold, if (progress.value > 0.5f) Color.White else p.label).copy(fontFeatureSettings = null))
            Text(hint, style = m.labelStyle(if (progress.value > 0.5f) Color.White else p.secondaryLabel), maxLines = 1)
        }
    }
}

private const val HOLD_MS = 1_200

// ---------------------------------------------------------------- Mola

/**
 * Mola / Kamp ekranı: arayüz karartılır (pencere parlaklığı + örtü), istenirse ekran açık kalır; dev saat,
 * molanın süresi, başlangıçtan bu yana batarya/menzil değişimi (YALNIZ gerçek veri; DEMO'da açıklama) ve medya.
 */
@Composable
fun RestModeScreen(
    session: RestSession,
    socPercent: Float?,
    rangeKm: Float?,
    isDemo: Boolean,
    keepScreenOn: Boolean,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    mediaSlot: (@Composable (Modifier) -> Unit)? = null,
) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    WindowDim(ModeTokens.RestWindowBrightness, keepScreenOn)
    val clock = rememberClockText()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
    val drain = RestRules.drain(session, socPercent, rangeKm)

    Box(modifier.fillMaxSize().background(p.background)) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(32.dp)) {
            val wide = maxWidth > maxHeight
            val left: @Composable (Modifier) -> Unit = { mod ->
                Column(mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("MOLA · ${RestRules.elapsedText(now - session.startedAtMs)}", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
                    Text(clock, style = displayNumber(if (m.compact) 88.sp else ModeTokens.RestClockSize, FontWeight.Light, p.label), maxLines = 1)
                    BatteryBlock(socPercent, drain, isDemo, session)
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    left(Modifier.weight(1f))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        mediaSlot?.invoke(Modifier.fillMaxWidth().height(if (m.compact) 180.dp else 220.dp))
                        PillButton("Molayı Bitir", onFinish, primary = true, modifier = Modifier.fillMaxWidth().height(TouchTarget))
                    }
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    left(Modifier.fillMaxWidth())
                    Box(Modifier.weight(1f))
                    mediaSlot?.invoke(Modifier.fillMaxWidth().height(220.dp))
                    PillButton("Molayı Bitir", onFinish, primary = true, modifier = Modifier.fillMaxWidth().height(TouchTarget))
                }
            }
        }
        // Gece gözü yormasın: hafif karartma örtüsü (dokunmayı engellemez).
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (p.dark) ModeTokens.RestDimAlpha else 0f)))
    }
}

@Composable
private fun BatteryBlock(soc: Float?, drain: RestRules.Drain, isDemo: Boolean, session: RestSession) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("BATARYA", style = eyebrow(m.labelSize, p.secondaryLabel), maxLines = 1)
        if (soc == null || isDemo) {
            Text("Batarya verisi yok", style = m.titleStyle(p.label), maxLines = 1)
            Text(
                if (isDemo) "Gerçek değerler OverDrive bağlanınca görünür" else "Araç verisi bekleniyor",
                style = m.secondaryStyle(p.secondaryLabel), maxLines = 2,
            )
        } else {
            BatteryValues(soc, drain, session)
        }
    }
}

@Composable
private fun BatteryValues(soc: Float, drain: RestRules.Drain, session: RestSession) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("%${soc.roundToInt()}", style = m.titleStyle(if (soc < CockpitHomeState.LOW_SOC) p.orange else p.label), maxLines = 1)
        val parts = listOfNotNull(
            drain.socDelta?.let { "%+.1f puan".format(it).replace('.', ',') },
            drain.rangeDeltaKm?.let { "%+d km".format(it.roundToInt()) },
        )
        Text(
            if (parts.isEmpty()) (if (session.startSocPercent == null) "Mola başında veri yoktu" else "Değişim hesaplanıyor")
            else "Mola başından beri " + parts.joinToString(" · "),
            style = m.secondaryStyle(p.secondaryLabel), maxLines = 2,
        )
    }
}

/** Bu pencerenin parlaklığını düşürür ve istenirse ekranı açık tutar; ekrandan çıkınca eski hâline döner. */
@Composable
private fun WindowDim(brightness: Float, keepOn: Boolean) {
    val view = LocalView.current
    val ctx = LocalContext.current
    DisposableEffect(brightness, keepOn) {
        val w = ctx.findActivity()?.window
        val old = w?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        w?.let { win -> win.attributes = win.attributes.apply { screenBrightness = brightness } }
        val oldKeep = view.keepScreenOn
        view.keepScreenOn = keepOn
        onDispose {
            w?.let { win -> win.attributes = win.attributes.apply { screenBrightness = old } }
            view.keepScreenOn = oldKeep
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// ---------------------------------------------------------------- Yorgunluk kartı

/** Mola önerisi kartı (turuncu = uyarı). Sürüşte hareketsiz; 64dp düğmeler. */
@Composable
fun FatigueCard(drivingText: String, canRest: Boolean, onRest: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Row(
        modifier.widthIn(max = 640.dp).appleMaterial(p, m.cardCorner).padding(m.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconTile(Icons.Rounded.LocalCafe, p.orange, 48.dp)
        Column(Modifier.weight(1f)) {
            Text("Mola zamanı", style = m.titleStyle(p.label), maxLines = 1)
            Text(
                "$drivingText mola vermeden sürüyorsunuz. Uygun bir yerde kısa bir mola verin.",
                style = m.secondaryStyle(p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (canRest) PillButton("Mola Modu", onRest, primary = true, modifier = Modifier.height(TouchTarget))
        PillButton("Tamam", onDismiss, modifier = Modifier.height(TouchTarget))
    }
}

/** Klasik düzende önümüzdeki bozuk yol çipi (Kokpit'te harita kartının altında). */
@Composable
fun HazardChip(text: String, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Text(
        text, style = eyebrow(m.labelSize, Color.White), maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(p.orange).padding(horizontal = 16.dp, vertical = 10.dp),
    )
}
