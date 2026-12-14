package com.bivaydi.premium.phone

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallMissed
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.carlink.DictationRecognizer
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.SafetyOverride
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.DriveMode
import com.bivaydi.premium.feature.launcher.resolveDriveMode
import com.bivaydi.premium.feature.navigation.voice.CommandParser
import com.bivaydi.premium.feature.navigation.voice.VoiceCommand
import kotlinx.coroutines.launch

/** Telefon ekranı ölçüleri. Tuşlar ≥72dp (eldivenli parmak), satırlar ≥64dp; sürüşte satırlar daha yüksek. */
internal object PhoneTokens {
    val Key: Dp = 80.dp
    val KeyMin: Dp = 72.dp
    val Row: Dp = TouchTarget
    val RowDrive: Dp = TouchTarget + Space.S2
    val FavoriteCell: Dp = 200.dp
    val DetailAvatar: Dp = IconSize.App + Space.S3
    val SearchCorner: Dp = Radius.Control
}

/**
 * Telefon + Rehber. Veri: Android sistem rehberi / arama kaydı (Bluetooth PBAP senkronu varsa dolu), boşsa BYD'nin
 * kendi telefon uygulamasını açan kart ve dürüst açıklama. Arama: ACTION_CALL (CALL_PHONE), yoksa numara çevirici.
 * Sürüşte (ve "tüm sürüş kilitleri" kapalıyken) sade görünüm: tuş takımı ve yazılı arama gizli, sesli arama öne çıkar.
 */
@Composable
fun PhoneScreen(state: VehicleState, initialTab: PhoneTab, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by PhoneHub.data.collectAsStateWithLifecycle()
    val overlay by PhoneHub.overlay.collectAsStateWithLifecycle()
    val drive = resolveDriveMode(state) == DriveMode.DRIVE && !SafetyOverride.allLocksOff
    var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }

    // Sekme isteği (sesli "son aramalar", Arşiv "Rehber" kutucuğu).
    val tabRequest by PhoneHub.tabRequest.collectAsState()
    LaunchedEffect(tabRequest) { tabRequest?.let { tab = it; PhoneHub.tabRequest.value = null } }
    // Açılışta ve arama kartı kapanınca (yeni kayıt) yenile.
    LaunchedEffect(overlay == null) { if (overlay == null) PhoneHub.refresh(ctx) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        scope.launch { PhoneHub.refresh(ctx) }
    }
    val askPermissions = { permissions.launch(PhoneRepository.PERMISSIONS) }

    // Sesli arama: sürüşte söylenen ad doğrudan onaylı arama; parkta ad → rehber araması, "X'i ara" → arama.
    var voiceReply by remember { mutableStateOf<String?>(null) }
    val onDictated: (String) -> Unit = { text ->
        voiceReply = null
        when (val cmd = CommandParser.parse(text)) {
            is VoiceCommand.Call -> voiceReply = PhoneHub.voiceCall(ctx, cmd.query).first
            VoiceCommand.RecentCalls -> tab = PhoneTab.RECENTS
            else -> if (drive) {
                voiceReply = PhoneHub.voiceCall(ctx, text).first
            } else {
                query = text.trim(); tab = PhoneTab.CONTACTS; selectedId = null
            }
        }
    }
    val dictated by androidx.compose.runtime.rememberUpdatedState(onDictated)
    val dictation = remember { DictationRecognizer(ctx) { dictated(it) } }
    DisposableEffect(dictation) { onDispose { dictation.destroy() } }
    val dictState by dictation.state.collectAsStateWithLifecycle()
    LaunchedEffect(voiceReply) { if (voiceReply != null) { kotlinx.coroutines.delay(5_000); voiceReply = null } }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) dictation.toggle() else dictation.reportError("Mikrofon izni verilmedi")
    }
    val startVoice: () -> Unit = {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) dictation.toggle()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val listening = dictState is DictationRecognizer.State.Listening
    val voiceHint = when (val s = dictState) {
        is DictationRecognizer.State.Listening -> s.partial.ifBlank { "Dinliyor… “Ahmet'i ara”" }
        is DictationRecognizer.State.Error -> s.message
        else -> voiceReply
    }

    val tabs = if (drive) listOf(PhoneTab.FAVORITES, PhoneTab.RECENTS, PhoneTab.CONTACTS) else PhoneTab.entries.toList()
    LaunchedEffect(drive) { if (tab !in tabs) tab = PhoneTab.FAVORITES }
    val byKey = remember(data.contacts) { CallLogFormat.indexByNumber(data.contacts) }
    val call: (CallOption) -> Unit = { PhoneHub.place(ctx, it) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S2)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            Text(
                if (tab == PhoneTab.CONTACTS) "Rehber" else "Telefon",
                style = TypeScale.largeTitle(p.label), maxLines = 1, modifier = Modifier.weight(1f),
            )
            CupertinoSegmented(tabs.map { it.title }, tabs.indexOf(tab).coerceAtLeast(0), { tab = tabs[it]; selectedId = null }, large = true)
            VoiceButton(p, listening, prominent = drive, onClick = startVoice)
        }
        voiceHint?.let { Text(it, style = TypeScale.callout(if (dictState is DictationRecognizer.State.Error) p.orange else p.blue), maxLines = 1) }

        val body = Modifier.fillMaxWidth().weight(1f)
        val noAccess = !data.contactsPermission && !data.callLogPermission
        when {
            noAccess && tab != PhoneTab.KEYPAD -> PermissionCard(p, body, onGrant = askPermissions)
            tab == PhoneTab.FAVORITES -> FavoritesPane(p, data, byKey, drive, body, call, onOpenContact = { selectedId = it.id; tab = PhoneTab.CONTACTS })
            tab == PhoneTab.RECENTS -> RecentsPane(p, data, byKey, drive, body, call, onGrant = askPermissions)
            tab == PhoneTab.CONTACTS -> ContactsPane(
                p, data, drive, query, { query = it }, selectedId, { selectedId = it }, body, call,
                onVoice = startVoice,
            )
            else -> KeypadPane(p, data.contacts, body, call)
        }
    }
}

@Composable
private fun VoiceButton(p: ApplePalette, listening: Boolean, prominent: Boolean, onClick: () -> Unit) {
    val role = if (listening || prominent) ButtonRole.Primary else ButtonRole.Secondary
    Row(
        Modifier.height(TouchTarget).styledButton(role, RoundedCornerShape(50), onClick).padding(horizontal = Space.S3),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        val fg = if (role == ButtonRole.Primary) Color.White else p.blue
        Icon(Icons.Rounded.Mic, null, tint = fg, modifier = Modifier.size(IconSize.Control))
        Text(if (listening) "Dinliyor…" else "Sesli ara", style = textStyle(TypeScale.Headline, FontWeight.SemiBold, fg), maxLines = 1)
    }
}

@Composable
private fun EmptyState(p: ApplePalette, icon: ImageVector, title: String, detail: String, modifier: Modifier, actions: @Composable () -> Unit = {}) {
    Column(
        modifier.glass(p, Radius.Card, GlassLevel.Regular).padding(Space.S4),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterVertically),
    ) {
        StatusGlyph(icon, p.blue, IconSize.App)
        Text(title, style = TypeScale.title(p.label), textAlign = TextAlign.Center, maxLines = 2)
        Text(detail, style = TypeScale.callout(p.secondaryLabel), textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) { actions() }
    }
}

@Composable
private fun PermissionCard(p: ApplePalette, modifier: Modifier, onGrant: () -> Unit) {
    val ctx = LocalContext.current
    val carApp = remember { PhoneRepository.findCarPhoneApp(ctx) }
    EmptyState(
        p, Icons.Rounded.Contacts, "Rehber ve arama kaydı izni",
        "Bluetooth ile eşlenen telefonun kişileri ve son aramaları, aracın sistem rehberine aktarıldıysa burada görünür. " +
            "Okuma ve arama izni verin (yalnız okunur; hiçbir şey değiştirilmez).",
        modifier,
    ) {
        PillButton("İzin ver", onGrant, primary = true, modifier = Modifier.height(TouchTarget))
        if (carApp != null) PillButton("Aracın telefonunu aç", { PhoneRepository.openCarPhoneApp(ctx) }, modifier = Modifier.height(TouchTarget))
    }
}

/** Rehber boş (PBAP sistem sağlayıcısına senkron değil): aracın kendi telefon uygulaması + dürüst açıklama. */
@Composable
private fun CarPhoneAppCard(p: ApplePalette, modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val carApp = remember { PhoneRepository.findCarPhoneApp(ctx) }
    EmptyState(
        p, Icons.Rounded.Contacts, "Rehber bu ekrana aktarılmamış",
        "DiLink, Bluetooth ile eşlenen telefonun rehberini (PBAP) bazı sürümlerde yalnız kendi telefon uygulamasına alır; " +
            "Android sistem rehberi boş görünüyor. Telefon bağlıysa aracın telefon uygulamasından arayabilir, " +
            "tuş takımından numara girebilirsiniz." + if (carApp == null) " Aracın telefon uygulaması bulunamadı." else "",
        modifier,
    ) {
        if (carApp != null) PillButton("Aracın telefonunu aç", { PhoneRepository.openCarPhoneApp(ctx) }, primary = true, modifier = Modifier.height(TouchTarget))
        PillButton("Yenile", { scope.launch { PhoneHub.refresh(ctx) } }, modifier = Modifier.height(TouchTarget))
    }
}

@Composable
private fun SourceNote(p: ApplePalette, data: PhoneData) {
    if (data.source == PhonebookSource.BYD_PROVIDER) {
        Text("Kişiler aracın telefon uygulamasının rehberinden okundu (yalnız okunur).", style = TypeScale.footnote(p.secondaryLabel), maxLines = 1)
    }
}

// ---------------------------------------------------------------- Favoriler

@Composable
private fun FavoritesPane(
    p: ApplePalette, data: PhoneData, byKey: Map<String, PhoneContact>, drive: Boolean, modifier: Modifier,
    call: (CallOption) -> Unit, onOpenContact: (PhoneContact) -> Unit,
) {
    val starred = remember(data.contacts) { data.contacts.filter { it.starred } }
    val frequent = remember(data.calls, byKey) { if (starred.isEmpty()) CallLogFormat.frequent(data.calls, byKey) else emptyList() }
    if (starred.isEmpty() && frequent.isEmpty()) {
        if (data.loaded && data.contacts.isEmpty()) CarPhoneAppCard(p, modifier)
        else EmptyState(
            p, Icons.Rounded.Star, "Favori yok",
            "Telefonunuzda yıldızlı kişiler burada görünür. Arama yaptıkça sık arananlar da listelenir.", modifier,
        )
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S1)) {
        Text(if (starred.isNotEmpty()) "FAVORİLER" else "SIK ARANANLAR", style = eyebrow(TypeScale.Eyebrow, p.secondaryLabel))
        LazyVerticalGrid(
            GridCells.Adaptive(if (drive) PhoneTokens.FavoriteCell + Space.S4 else PhoneTokens.FavoriteCell),
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2),
        ) {
            if (starred.isNotEmpty()) items(starred, key = { it.id }) { c ->
                FavoriteCell(p, c.name, c.numbers.singleOrNull()?.label ?: "${c.numbers.size} numara") {
                    val only = c.numbers.singleOrNull()
                    if (only != null) call(CallOption(c.name, only)) else onOpenContact(c)
                }
            } else items(frequent) { o ->
                FavoriteCell(p, o.name, o.name?.let { PhoneText.formatNumber(o.number.number) } ?: o.number.label) { call(o) }
            }
        }
    }
}

@Composable
private fun FavoriteCell(p: ApplePalette, name: String?, sub: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().styledButton(ButtonRole.Tile, RoundedCornerShape(Radius.Card), onClick).padding(Space.S2),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        ContactAvatar(name, IconSize.App, p)
        Text(name ?: "Bilinmeyen", style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- Son aramalar

@Composable
private fun RecentsPane(
    p: ApplePalette, data: PhoneData, byKey: Map<String, PhoneContact>, drive: Boolean, modifier: Modifier,
    call: (CallOption) -> Unit, onGrant: () -> Unit,
) {
    if (!data.callLogPermission) {
        EmptyState(p, Icons.Rounded.Call, "Arama kaydı izni yok", "Son aramaları görmek için arama kaydı okuma izni verin.", modifier) {
            PillButton("İzin ver", onGrant, primary = true, modifier = Modifier.height(TouchTarget))
        }
        return
    }
    if (data.calls.isEmpty()) {
        EmptyState(
            p, Icons.Rounded.Call, "Arama kaydı boş",
            "Bluetooth telefonun arama kaydı aracın sistem kaydına aktarılmamış olabilir; aracın telefon uygulamasında görünebilir.",
            modifier,
        ) {
            val ctx = LocalContext.current
            if (remember { PhoneRepository.findCarPhoneApp(ctx) } != null) {
                PillButton("Aracın telefonunu aç", { PhoneRepository.openCarPhoneApp(ctx) }, modifier = Modifier.height(TouchTarget))
            }
        }
        return
    }
    val now = remember(data.calls) { System.currentTimeMillis() }
    LazyColumn(modifier.glass(p, Radius.Group, GlassLevel.Regular), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Space.S1)) {
        items(data.calls) { e ->
            val name = CallLogFormat.displayName(e, byKey)
            val contact = byKey[PhoneText.numberKey(e.number)]
            val label = contact?.numbers?.firstOrNull { PhoneText.numberKey(it.number) == PhoneText.numberKey(e.number) }?.label.orEmpty()
            val missed = e.type == CallType.MISSED || e.type == CallType.REJECTED
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (drive) PhoneTokens.RowDrive else PhoneTokens.Row)
                    .styledButton(ButtonRole.Ghost, RoundedCornerShape(Radius.Control), { call(CallOption(contact?.name ?: e.name, PhoneNumber(e.number, label))) })
                    .padding(horizontal = Space.S3, vertical = Space.S1),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2),
            ) {
                Icon(
                    when (e.type) { CallType.OUTGOING -> Icons.Rounded.CallMade; CallType.MISSED, CallType.REJECTED -> Icons.Rounded.CallMissed; else -> Icons.Rounded.CallReceived },
                    e.type.title, tint = if (missed) p.red else p.secondaryLabel, modifier = Modifier.size(IconSize.Row),
                )
                Column(Modifier.weight(1f)) {
                    Text(name, style = TypeScale.headline(if (missed) p.red else p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(e.type.title, label.ifBlank { if (contact != null || !e.name.isNullOrBlank()) PhoneText.formatNumber(e.number) else "" })
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(CallLogFormat.time(e.dateMs, now), style = TypeScale.callout(p.secondaryLabel), maxLines = 1)
                    if (!missed) Text(CallLogFormat.duration(e.durationSec), style = TypeScale.footnote(p.tertiaryLabel), maxLines = 1)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Rehber

@Composable
private fun ContactsPane(
    p: ApplePalette, data: PhoneData, drive: Boolean,
    query: String, onQuery: (String) -> Unit,
    selectedId: Long?, onSelect: (Long?) -> Unit,
    modifier: Modifier, call: (CallOption) -> Unit, onVoice: () -> Unit,
) {
    if (data.loaded && data.contacts.isEmpty()) {
        CarPhoneAppCard(p, modifier)
        return
    }
    // Sürüşte yazılı arama yok (sorgu yalnız sesle gelir; temizlenebilir).
    val results = remember(data.contacts, query) { ContactSearch.search(data.contacts, query) }
    val selected = data.contacts.firstOrNull { it.id == selectedId }
    BoxWithConstraints(modifier) {
        val wide = maxWidth > maxHeight
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            if (selected == null || wide) Column(Modifier.weight(1.2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
                if (!drive) SearchField(p, query, onQuery, onVoice)
                else if (query.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1)) {
                    Text("“$query”", style = TypeScale.headline(p.label), maxLines = 1, modifier = Modifier.weight(1f))
                    PillButton("Temizle", { onQuery("") }, modifier = Modifier.height(TouchTarget))
                }
                SourceNote(p, data)
                if (results.isEmpty()) {
                    EmptyState(p, Icons.Rounded.Search, "Sonuç yok", "“$query” rehberde bulunamadı. Ad, baş harf ya da numara ile arayın.", Modifier.fillMaxSize())
                } else ContactList(p, results, query.isBlank(), drive, selected?.id, onSelect, call, Modifier.fillMaxSize())
            }
            if (selected != null) ContactDetail(p, selected, drive, onClose = { onSelect(null) }, call = call, modifier = Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun SearchField(p: ApplePalette, query: String, onQuery: (String) -> Unit, onVoice: () -> Unit) {
    val shape = RoundedCornerShape(PhoneTokens.SearchCorner)
    Row(
        Modifier.fillMaxWidth().heightIn(min = TouchTarget).glass(p, shape, GlassLevel.Clear).padding(start = Space.S2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        Icon(Icons.Rounded.Search, null, tint = p.secondaryLabel, modifier = Modifier.size(IconSize.Row))
        BasicTextField(
            value = query, onValueChange = onQuery, singleLine = true,
            textStyle = textStyle(TypeScale.Body, FontWeight.Medium, p.label),
            cursorBrush = SolidColor(p.blue),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrect = false, keyboardType = KeyboardType.Text, imeAction = ImeAction.Search),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("Ad, baş harf ya da numara", style = textStyle(TypeScale.Body, FontWeight.Normal, p.tertiaryLabel), maxLines = 1)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) Box(
            Modifier.size(TouchTarget).styledButton(ButtonRole.Ghost, CircleShape, { onQuery("") }), contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, "Temizle", tint = p.secondaryLabel, modifier = Modifier.size(IconSize.Row)) }
        Box(
            Modifier.size(TouchTarget).styledButton(ButtonRole.Ghost, CircleShape, onVoice), contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Mic, "Sesle ara", tint = p.blue, modifier = Modifier.size(IconSize.Row)) }
    }
}

@Composable
private fun ContactList(
    p: ApplePalette, contacts: List<PhoneContact>, sections: Boolean, drive: Boolean, selectedId: Long?,
    onSelect: (Long?) -> Unit, call: (CallOption) -> Unit, modifier: Modifier,
) {
    LazyColumn(modifier.glass(p, Radius.Group, GlassLevel.Regular), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Space.S1)) {
        var last: String? = null
        contacts.forEach { c ->
            val section = ContactSearch.sectionOf(c.name)
            if (sections && section != last) {
                last = section
                item(key = "h$section${c.id}") {
                    Text(section, style = eyebrow(TypeScale.Eyebrow, p.secondaryLabel), modifier = Modifier.padding(start = Space.S3, top = Space.S1))
                }
            }
            item(key = c.id) {
                val single = c.numbers.singleOrNull()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = if (drive) PhoneTokens.RowDrive else PhoneTokens.Row)
                        .styledButton(if (c.id == selectedId) ButtonRole.Selected else ButtonRole.Ghost, RoundedCornerShape(Radius.Control), { onSelect(c.id) })
                        .padding(horizontal = Space.S3, vertical = Space.S1),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2),
                ) {
                    ContactAvatar(c.name, IconSize.Tile, p)
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            single?.let { listOf(it.label, PhoneText.formatNumber(it.number)).filter { s -> s.isNotBlank() }.joinToString(" · ") }
                                ?: "${c.numbers.size} numara",
                            style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (c.starred) Icon(Icons.Rounded.Star, "Favori", tint = p.orange, modifier = Modifier.size(IconSize.Inline))
                    if (single != null) CallButton(p) { call(CallOption(c.name, single)) }
                }
            }
        }
    }
}

@Composable
private fun CallButton(p: ApplePalette, size: Dp = TouchTarget, onClick: () -> Unit) {
    Box(
        Modifier.size(size).styledButton(ButtonRole.Primary, CircleShape, onClick, tint = p.green),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Call, "Ara", tint = Color.White, modifier = Modifier.size(IconSize.Control)) }
}

@Composable
private fun ContactDetail(p: ApplePalette, c: PhoneContact, drive: Boolean, onClose: () -> Unit, call: (CallOption) -> Unit, modifier: Modifier) {
    Column(
        modifier.glass(p, Radius.Card, GlassLevel.Thick).padding(Space.S3),
        verticalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            ContactAvatar(c.name, PhoneTokens.DetailAvatar, p)
            Column(Modifier.weight(1f)) {
                Text(c.name, style = TypeScale.title(p.label), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (c.starred) Text("Favori", style = TypeScale.footnote(p.orange))
            }
            Box(
                Modifier.size(TouchTarget).styledButton(ButtonRole.Secondary, CircleShape, onClose), contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Kapat", tint = p.secondaryLabel, modifier = Modifier.size(IconSize.Row)) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.S1)) {
            items(c.numbers) { n ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = if (drive) PhoneTokens.RowDrive else PhoneTokens.Row)
                        .styledButton(ButtonRole.Tile, RoundedCornerShape(Radius.Control), { call(CallOption(c.name, n)) })
                        .padding(horizontal = Space.S2, vertical = Space.S1),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(n.label.ifBlank { "Telefon" }.uppercase(java.util.Locale("tr", "TR")), style = eyebrow(TypeScale.Eyebrow, p.secondaryLabel), maxLines = 1)
                        Text(PhoneText.formatNumber(n.number), style = displayNumber(TypeScale.Title, FontWeight.Medium, p.label), maxLines = 1)
                    }
                    CallButton(p) { call(CallOption(c.name, n)) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Tuş takımı

private val KEYS = listOf(
    "1" to "", "2" to "ABC", "3" to "DEF",
    "4" to "GHI", "5" to "JKL", "6" to "MNO",
    "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
    "*" to "", "0" to "+", "#" to "",
)

@Composable
private fun KeypadPane(p: ApplePalette, contacts: List<PhoneContact>, modifier: Modifier, call: (CallOption) -> Unit) {
    var number by rememberSaveable { mutableStateOf("") }
    val matches = remember(number, contacts) {
        if (PhoneText.digits(number).length >= 3) ContactSearch.search(contacts, number, limit = 3) else emptyList()
    }
    BoxWithConstraints(modifier) {
        val key = ((maxHeight - Space.S2 * 4) / 5).coerceIn(PhoneTokens.KeyMin, PhoneTokens.Key)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
            // Sol: numara + eşleşen kişiler
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterVertically)) {
                Text(
                    number.ifEmpty { "Numara girin" },
                    style = displayNumber(TypeScale.Display * 0.75f, FontWeight.Medium, if (number.isEmpty()) p.tertiaryLabel else p.label),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                matches.forEach { c ->
                    val n = c.numbers.firstOrNull { it.number.filter(Char::isDigit).contains(PhoneText.digits(number)) } ?: c.numbers.first()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = TouchTarget)
                            .styledButton(ButtonRole.Tile, RoundedCornerShape(Radius.Control), { call(CallOption(c.name, n)) })
                            .padding(horizontal = Space.S2, vertical = Space.S1),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2),
                    ) {
                        ContactAvatar(c.name, IconSize.Tile, p)
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(PhoneText.formatNumber(n.number), style = TypeScale.footnote(p.secondaryLabel), maxLines = 1)
                        }
                    }
                }
            }
            // Sağ: 3×4 tuşlar + arama / sil
            Column(verticalArrangement = Arrangement.spacedBy(Space.S2), horizontalAlignment = Alignment.CenterHorizontally) {
                KEYS.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
                        row.forEach { (digit, letters) ->
                            KeypadKey(p, digit, letters, key, onClick = { if (number.length < 24) number += digit }, onLongClick = if (digit == "0") {
                                { if (number.length < 24) number += "+" }
                            } else null)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(key))
                    Box(
                        Modifier.size(key).styledButton(ButtonRole.Primary, CircleShape, {
                            if (number.isNotBlank()) call(CallOption(null, PhoneNumber(number)))
                        }, enabled = number.isNotBlank(), tint = p.green),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Call, "Ara", tint = Color.White, modifier = Modifier.size(key * 0.42f)) }
                    Box(
                        Modifier.size(key).styledButton(ButtonRole.Ghost, CircleShape, { number = number.dropLast(1) }, enabled = number.isNotEmpty(), onLongClick = { number = "" }),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Sil", tint = p.secondaryLabel, modifier = Modifier.size(IconSize.Control)) }
                }
            }
        }
    }
}

@Composable
private fun KeypadKey(p: ApplePalette, digit: String, letters: String, size: Dp, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    Column(
        Modifier.size(size).styledButton(ButtonRole.Secondary, CircleShape, onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(digit, style = displayNumber(TypeScale.LargeTitle, FontWeight.Normal, p.label), maxLines = 1)
        if (letters.isNotEmpty()) Text(letters, style = eyebrow(TypeScale.Eyebrow, p.secondaryLabel), maxLines = 1)
    }
}
