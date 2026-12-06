package com.bivaydi.premium.feature.media.vod

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.SubPage
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.feature.media.iptv.GlassIconButton
import com.bivaydi.premium.feature.media.iptv.SoftSpinner
import kotlinx.coroutines.launch

private val ADDABLE = listOf(VodSourceType.JELLYFIN, VodSourceType.EMBY, VodSourceType.PLEX, VodSourceType.PLAYLIST)

/**
 * "Kaynaklar": kaynak aç/kapat, sil, bağlantı testi, yeni kaynak (Jellyfin / Emby / Plex / M3U-JSON listesi), TMDB anahtarı.
 * Anahtarlar yalnız bu cihazda (uygulamanın özel dizini) saklanır.
 */
@Composable
fun VodSourcesScreen(repository: VodRepository, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val sources by repository.sources.collectAsStateWithLifecycle()
    val status by repository.status.collectAsStateWithLifecycle()
    val syncing by repository.syncing.collectAsStateWithLifecycle()
    val tmdbKey by repository.tmdbKey.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var typeIdx by rememberSaveable { mutableStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var token by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var rowTest by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var tmdbDraft by rememberSaveable { mutableStateOf("") }
    val type = ADDABLE[typeIdx]
    fun draft() = VodSourceConfig(
        id = "", type = type, name = name.trim().ifEmpty { type.label }, url = url.trim(), token = token.trim(), user = user.trim(),
    )

    CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
        val p = LocalApplePalette.current
        Column(modifier.background(VodTheme.Background).verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 20.dp)) {
            SubPage(
                "Kaynaklar", onBack = onBack, backLabel = "Film & Dizi",
                trailing = {
                    if (syncing) SoftSpinner(32.dp)
                    GlassIconButton(Icons.Rounded.Sync, "Şimdi eşitle", 64.dp, { repository.refreshNow() })
                },
                modifier = Modifier.widthIn(max = 980.dp),
            ) {
                GroupedSection(
                    header = "Etkin kaynaklar",
                    footer = "Yalnız kamu malı / açık lisanslı içerik ve kendi sunucularınız. Katalog açılışta ve 6 saatte bir eşitlenir.",
                ) {
                    sources.forEachIndexed { i, c ->
                        val stt = status[c.id]
                        val sub = rowTest[c.id] ?: when {
                            stt == null -> c.url.ifBlank { c.type.label }
                            stt.syncing -> "Eşitleniyor…"
                            stt.error != null -> "Hata: ${stt.error}"
                            else -> "${stt.count} içerik" + (if (c.url.isNotBlank()) " · ${c.url}" else "")
                        }
                        GroupedRow(
                            title = c.name,
                            subtitle = sub,
                            icon = iconFor(c.type),
                            iconTint = if (stt?.error != null) p.orange else p.blue,
                            divider = i < sources.lastIndex,
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PillButton("Test", {
                                        rowTest = rowTest + (c.id to "Deneniyor…")
                                        scope.launch {
                                            val r = repository.test(c)
                                            rowTest = rowTest + (c.id to (r.getOrNull()?.let { "Bağlantı tamam · $it" } ?: "Hata: ${r.exceptionOrNull()?.message}"))
                                        }
                                    }, modifier = Modifier.height(TouchTarget))
                                    if (!c.builtIn) {
                                        GlassIconButton(Icons.Rounded.Delete, "Sil", 56.dp, { repository.removeSource(c.id) })
                                    }
                                    CupertinoSwitch(c.enabled, { on -> repository.setEnabled(c.id, on) })
                                }
                            },
                        )
                    }
                }

                GroupedSection(header = "Kaynak ekle", footer = footerFor(type)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CupertinoSegmented(ADDABLE.map { it.label }, typeIdx, { typeIdx = it; testResult = null }, large = true)
                        CupertinoTextField(name, { name = it }, "Ad (ör. Evdeki sunucu)", maxLines = 1, modifier = Modifier.fillMaxWidth())
                        CupertinoTextField(
                            url, { url = it },
                            if (type == VodSourceType.PLAYLIST) "Liste adresi (https://…/liste.m3u ya da .json)" else "Sunucu adresi (ör. http://192.168.1.10:8096)",
                            maxLines = 1, modifier = Modifier.fillMaxWidth(),
                        )
                        CupertinoTextField(
                            token, { token = it },
                            when (type) {
                                VodSourceType.PLEX -> "X-Plex-Token"
                                VodSourceType.PLAYLIST -> "Erişim belirteci (isteğe bağlı)"
                                else -> "API anahtarı"
                            },
                            maxLines = 1, secret = true, modifier = Modifier.fillMaxWidth(),
                        )
                        if (type == VodSourceType.JELLYFIN || type == VodSourceType.EMBY) {
                            CupertinoTextField(user, { user = it }, "Kullanıcı adı (boşsa ilk kullanıcı)", maxLines = 1, modifier = Modifier.fillMaxWidth())
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            PillButton("Bağlantıyı test et", {
                                testing = true
                                testResult = null
                                scope.launch {
                                    val r = repository.test(draft())
                                    testResult = r.isSuccess to (r.getOrNull() ?: (r.exceptionOrNull()?.message ?: "Hata"))
                                    testing = false
                                }
                            }, enabled = url.isNotBlank() && !testing, modifier = Modifier.height(TouchTarget))
                            PillButton("Kaydet", {
                                repository.addSource(draft())
                                name = ""; url = ""; token = ""; user = ""; testResult = null
                            }, primary = true, enabled = url.isNotBlank(), modifier = Modifier.height(TouchTarget))
                            if (testing) SoftSpinner(32.dp)
                        }
                        testResult?.let { (ok, msg) ->
                            Text(
                                (if (ok) "Bağlantı tamam · " else "Bağlanamadı · ") + msg,
                                style = textStyle(16.sp, FontWeight.Medium, if (ok) p.green else p.orange),
                            )
                        }
                    }
                }

                GroupedSection(
                    header = "TMDB (isteğe bağlı)",
                    footer = "Afiş, Türkçe özet, oyuncular ve trend sırası için. v3 API Key ya da v4 Read Access Token. " +
                        "Boşsa Internet Archive ve küratörlü üst veri kullanılır. TMDB yalnız üst veri sağlar, içerik sağlamaz.",
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            if (tmdbKey.isBlank()) "Durum: kapalı" else "Durum: açık",
                            style = textStyle(16.sp, FontWeight.Medium, if (tmdbKey.isBlank()) p.secondaryLabel else p.green),
                        )
                        CupertinoTextField(tmdbDraft, { tmdbDraft = it }, "TMDB anahtarı", maxLines = 1, secret = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PillButton("Kaydet", { repository.setTmdbKey(tmdbDraft); tmdbDraft = "" }, primary = true, enabled = tmdbDraft.isNotBlank(), modifier = Modifier.height(TouchTarget))
                            PillButton("Kaldır", { repository.setTmdbKey("") }, modifier = Modifier.height(TouchTarget))
                        }
                    }
                }
                Text(
                    "This product uses the TMDB API but is not endorsed or certified by TMDB.",
                    style = textStyle(14.sp, FontWeight.Medium, p.tertiaryLabel), modifier = Modifier.padding(bottom = 140.dp),
                )
            }
        }
    }
}

private fun iconFor(t: VodSourceType) = when (t) {
    VodSourceType.CURATED -> Icons.Rounded.Movie
    VodSourceType.INTERNET_ARCHIVE -> Icons.Rounded.LibraryBooks
    VodSourceType.JELLYFIN, VodSourceType.EMBY -> Icons.Rounded.Dns
    VodSourceType.PLEX -> Icons.Rounded.Cloud
    VodSourceType.PLAYLIST -> Icons.Rounded.List
}

private fun footerFor(t: VodSourceType) = when (t) {
    VodSourceType.JELLYFIN -> "Jellyfin: Pano → API Anahtarları'ndan anahtar oluşturun. Özgün dosya oynatılır; açılmazsa sunucu HLS'e dönüştürür."
    VodSourceType.EMBY -> "Emby: Ayarlar → API Anahtarları. Adres gerekirse /emby ile biter (ör. http://ip:8096/emby)."
    VodSourceType.PLEX -> "Plex: yerel adres (http://ip:32400) ve X-Plex-Token (plex.tv destek makalesindeki yöntemle)."
    VodSourceType.PLAYLIST -> "Yalnız hakkına sahip olduğunuz ya da açık lisanslı içerik listeleri. M3U'da group-title tür olur; \"Ad S01E02\" bölümleri diziye toplanır. JSON şeması: VodJson.kt."
    else -> null
}
