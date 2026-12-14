package com.bivaydi.premium.extras

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.vehicle.extras.HomeAssistantWebhook
import com.bivaydi.premium.core.vehicle.extras.RestRules
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.cockpit.CockpitModePicker
import com.bivaydi.premium.feature.launcher.cockpit.PinFlow
import com.bivaydi.premium.feature.launcher.cockpit.ValetPinDialog
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.feature.navigation.voice.VoiceCommandSettings

/**
 * "Modlar ve akıllı özellikler" ayar sayfası (Araç → Ayarlar). Vale açıkken kök bu sayfayı PIN'in arkasına alır.
 * "Araç konfor kontrolleri" bölümü dışında hiçbir satır araca yazmaz; o bölüm yalnız ana anahtarı ve tanılamayı yönetir.
 */
@Composable
fun ExtrasSettingsScreen(x: ExtrasController, state: VehicleState, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val c = x.container
    val e = c.extras
    val keepOn by e.restKeepScreenOn.collectAsStateWithLifecycle()
    val fatigueOn by e.fatigueReminder.collectAsStateWithLifecycle()
    val hazardsOn by e.roadHazards.collectAsStateWithLifecycle()
    val routineOn by e.routineSuggestions.collectAsStateWithLifecycle()
    val readOn by e.readMessages.collectAsStateWithLifecycle()
    val haOn by e.homeAssistantEnabled.collectAsStateWithLifecycle()
    val haUrl by e.homeAssistantUrl.collectAsStateWithLifecycle()
    val points by c.hazards.points.collectAsStateWithLifecycle()
    val visits by c.routes.visits.collectAsStateWithLifecycle()
    val valet by c.modes.valet.collectAsStateWithLifecycle()
    var pinFlow by remember { mutableStateOf<PinFlow?>(null) }
    var urlDraft by remember(haUrl) { mutableStateOf(haUrl) }
    var haStatus by remember { mutableStateOf<String?>(null) }
    var pinVersion by remember { mutableStateOf(0) }
    val hasPin = remember(pinVersion, valet) { c.modes.hasPin() }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        // Tam ekran + araç kontrol çubuğu (yalnız görünüm; araca komut yok).
        com.bivaydi.premium.carbar.DisplaySettingsSection(c.settings)
        // Ekran → "Uygulamaların üstünde göster" (yüzen bivaydi; varsayılan Kapalı) + izin durumu.
        com.bivaydi.premium.floating.FloatingSettingsSection(c.settings)
        // Ana ekran haritası: bivaydi / DiPlay (CarPlay) / Otomatik (yalnız görüntü; DiPlay'e komut yok).
        com.bivaydi.premium.mapsource.HomeMapSourceSettingsSection(c.settings)
        // Gizlilik → Gizli uygulamalar (yalnız bu başlatıcıdaki görünürlük; sistem listesine dokunmaz) + gizli klasör PIN'i.
        com.bivaydi.premium.feature.launcher.applibrary.HiddenAppsSettingsSection()

        GroupedSection(
            header = "Modlar",
            footer = "Vale, Oto Yıkama ve Mola yalnız bu uygulamada çalışır; aracın ayarlarını değiştirmez ve araca komut göndermez. " +
                "Vale açıkken Ev/İş, rota geçmişi, mesaj okuma, Nöbetçi olayları ve yolculuk geçmişi gizlenir; ayarlar PIN ister. " +
                "PIN cihazda yalnız tuzlanmış SHA-256 özeti olarak saklanır.",
        ) {
            CockpitModePicker(
                modes = c.modes,
                stationary = RestRules.canStart(state.displaySpeedKmh),
                onStartCarWash = x::startCarWash,
                onStartRest = x::startRest,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp).widthIn(max = 560.dp),
            )
            GroupedRow(
                "Vale PIN'i", subtitle = if (hasPin) "Belirlendi · 4 hane" else "Vale'yi açmadan önce belirlenir",
                icon = Icons.Rounded.Lock, iconTint = p.indigo,
                trailing = { PillButton(if (hasPin) "Değiştir" else "Belirle", { pinFlow = PinFlow.CHANGE }) },
            )
            GroupedRow(
                "Mola'da ekran açık kalsın", subtitle = "Mola Modu ekranı karartır; kapanmasını önler",
                icon = Icons.Rounded.LocalCafe, iconTint = p.orange,
                trailing = { CupertinoSwitch(keepOn, e::setRestKeepScreenOn) },
            )
            // P-Kilidi değişmez bir kuraldır: anahtar yok, yalnız bilgi.
            GroupedRow(
                "P-Kilidi", subtitle = "Video yalnız P'de (park) oynar; sürüşte kapatılamaz",
                icon = Icons.Rounded.Lock, iconTint = p.green, value = "Her zaman açık", divider = false,
            )
        }

        VoiceCommandSettings(c.settings, currentGps = { c.vehicle.state.value.gps })

        com.bivaydi.premium.home.HomeButtonSettingsSection(c.settings)

        val locksOff by c.settings.allLocksOff.collectAsStateWithLifecycle()
        var confirmLocks by remember { mutableStateOf(false) }
        GroupedSection(
            header = "Sürüş kilitleri",
            footer = "Açıkken video hareket hâlinde de oynar, 360° görüş her viteste açılır, Oto Yıkama/Mola araç giderken de başlar. " +
                "Ekranın üstünde turuncu \"Kilitler kapalı\" rozeti görünür. Sorumluluk sürücüdedir.",
        ) {
            GroupedRow(
                "Tüm sürüş kilitlerini kaldır", subtitle = if (locksOff) "Kilitler kapalı" else "Kilitler açık (önerilen)",
                icon = Icons.Rounded.LocalCafe, iconTint = p.orange,
                trailing = { CupertinoSwitch(locksOff, { v -> if (v) confirmLocks = true else c.settings.setAllLocksOff(false) }) },
            )
        }
        if (confirmLocks) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmLocks = false },
                title = { androidx.compose.material3.Text("Tüm sürüş kilitleri kaldırılsın mı?") },
                text = { androidx.compose.material3.Text("Sürüş sırasında video ve diğer kilitli özellikler açılır. Sorumluluk sürücüdedir.") },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { c.settings.setAllLocksOff(true); confirmLocks = false }) {
                        androidx.compose.material3.Text("Kilitleri kaldır")
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { confirmLocks = false }) { androidx.compose.material3.Text("Vazgeç") }
                },
            )
        }

        // Araç konfor kontrolleri (deneysel; CLAUDE.md 2026-12-14): ana anahtar, kilit açma otomasyonu, tanılama, günlük.
        com.bivaydi.premium.comfort.ComfortSettingsSection(c)
        // Telefon uygulaması (iPhone PWA / Android): sunucu adresi, telefon ekleme (kod + QR), eşleşmiş telefonlar.
        com.bivaydi.premium.link.PhoneLinkSection(c.phoneLink)

        GroupedSection(
            header = "Sürüş",
            footer = "Yorgunluk süresi GPS hızından hesaplanır (10 km/s üstü); 5 dakikadan kısa duraklar sayacı sıfırlamaz. " +
                "Bozuk yol noktaları ivmeölçer sarsıntısı + GPS ile yalnız bu cihazda tutulur (en çok 2000); " +
                "aynı noktada en az 3 kez hissedilen yere yaklaşırken küçük bir uyarı çıkar.",
        ) {
            GroupedRow(
                "Yorgunluk hatırlatıcısı", subtitle = "2 saat kesintisiz sürüşte, sonra 30 dakikada bir mola önerisi",
                icon = Icons.Rounded.LocalCafe, iconTint = p.orange,
                trailing = { CupertinoSwitch(fatigueOn, e::setFatigueReminder) },
            )
            GroupedRow(
                "Bozuk yol hafızası",
                subtitle = if (!c.hazards.available) "İvmeölçer bulunamadı" else "${points.size} nokta · ${points.count { it.confirmed }} doğrulanmış",
                icon = Icons.Rounded.Warning, iconTint = p.orange,
                trailing = { CupertinoSwitch(hazardsOn, e::setRoadHazards, enabled = c.hazards.available) },
            )
            GroupedRow(
                "Bozuk yol noktalarını sil", divider = false,
                trailing = { PillButton("Sil", { c.hazards.clear() }, tint = p.red, enabled = points.isNotEmpty()) },
            )
        }

        GroupedSection(
            header = "Rutin hedefler",
            footer = "Yalnız bu uygulamada istediğiniz rotalardan (hedef, gün, saat) öğrenilir ve cihazda kalır. " +
                "Aynı saat diliminde en az 3 kez gidilen hedef Kokpit'te \"Hedef Ara\" altında önerilir.",
        ) {
            GroupedRow(
                "Hedef önerisi", subtitle = "${visits.size} kayıtlı rota",
                icon = Icons.Rounded.Place, iconTint = p.blue,
                trailing = { CupertinoSwitch(routineOn, e::setRoutineSuggestions) },
            )
            GroupedRow(
                "Rota geçmişini sil", divider = false,
                trailing = { PillButton("Sil", { c.routes.clear(); x.suggestion = null }, tint = p.red, enabled = visits.isNotEmpty()) },
            )
        }

        com.bivaydi.premium.feature.media.sound.CabinSoundSettingsSection(c.cabinSound, state)

        // Müzik: Spotify Web API (kullanıcının kendi Client ID'si) + Müzik'e geçiş.
        com.bivaydi.premium.feature.media.music.MusicSettingsSection(state) {
            com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.MUSIC_APP)
            com.bivaydi.premium.TabRequests.pending.value = "media"
        }

        val access = NowPlaying.hasAccess(ctx)
        GroupedSection(
            header = "Mesajlar",
            footer = "WhatsApp, SMS ve Telegram bildirimlerinin başlığı ve metni sesli okunur; içerik saklanmaz. " +
                "Navigasyon anonsu sırasında ve manevraya yaklaşırken okunmaz; Vale açıkken kapalıdır.",
        ) {
            GroupedRow(
                "Mesajları sesli oku", subtitle = if (access) "Varsayılan kapalı" else "Bildirim erişimi gerekli",
                icon = Icons.Rounded.Notifications, iconTint = p.green, divider = !access,
                trailing = { CupertinoSwitch(readOn, e::setReadMessages, enabled = access) },
            )
            if (!access) {
                GroupedRow(
                    "Bildirim erişimi", divider = false,
                    trailing = { PillButton("Erişim ver", { NowPlaying.openAccessSettings(ctx) }, primary = true) },
                )
            }
        }

        val urlOk = HomeAssistantWebhook.isValidUrl(urlDraft)
        GroupedSection(
            header = "Home Assistant",
            footer = "Kayıtlı Ev'e 300 m kala, her varışta bir kez {\"event\":\"arriving_home\"} gönderilir. " +
                "Yalnız kendi sunucunuza giden bir istektir; araca erişim yoktur. Vale açıkken gönderilmez.",
        ) {
            GroupedRow(
                "Eve varış bildirimi", subtitle = if (x.savedPlace(com.bivaydi.premium.feature.navigation.voice.PlaceKind.HOME) == null)
                    "Önce Sesli komut bölümünden Ev'i kaydedin" else "Webhook adresine POST",
                icon = Icons.Rounded.Home, iconTint = p.teal,
                trailing = { CupertinoSwitch(haOn, e::setHomeAssistantEnabled, enabled = urlOk || haOn) },
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CupertinoTextField(
                    urlDraft, { urlDraft = it }, "http://homeassistant.local:8123/api/webhook/…",
                    modifier = Modifier.weight(1f), error = urlDraft.isNotBlank() && !urlOk,
                )
                PillButton("Kaydet", { e.setHomeAssistantUrl(urlDraft) }, primary = true, enabled = urlOk && urlDraft != haUrl)
            }
            GroupedRow(
                "Test gönder", subtitle = haStatus ?: "Kayıtlı adrese örnek olay gönderir", divider = false,
                trailing = {
                    PillButton("Gönder", {
                        haStatus = "Gönderiliyor…"
                        x.sendHomeAssistantTest { haStatus = it }
                    }, enabled = HomeAssistantWebhook.isValidUrl(haUrl))
                },
            )
        }
    }

    pinFlow?.let { f ->
        ValetPinDialog(f, c.modes, onDone = { pinFlow = null; pinVersion++ }, onDismiss = { pinFlow = null })
    }
}
