package com.bivaydi.premium.mapsource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.DiPlayBridge
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.GroupedTokens
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.feature.navigation.DiPlayCardReason
import com.bivaydi.premium.feature.navigation.DiPlayLauncher
import com.bivaydi.premium.feature.navigation.HomeMapSource

/** Ayarlar → "Ana ekran haritası": bivaydi haritası / DiPlay (CarPlay) / Otomatik (varsayılan). */
@Composable
fun HomeMapSourceSettingsSection(settings: AppSettings) {
    val raw by settings.homeMapSource.collectAsStateWithLifecycle()
    val current = HomeMapSource.parse(raw)
    val order = listOf(HomeMapSource.BIVAYDI, HomeMapSource.DIPLAY, HomeMapSource.AUTO)
    GroupedSection(
        header = "Ana ekran haritası",
        footer = "Stüdyo harita kartı, Widget harita widget'ı, Klasik/Izgara harita alanı ve Kokpit haritası. " +
            "Otomatik: DiPlay CarPlay haritasını akıtıyorsa o, yoksa bivaydi haritası. DiPlay: akmıyorsa \"DiPlay'i aç\" kartı. " +
            "Gömülü DiPlay haritasına dokunmak DiPlay'i tam ekran açar. Aynı anda yalnız bir alan canlı DiPlay gösterir. " +
            "Gösterge ekranı bu ayardan etkilenmez.",
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = GroupedTokens.RowPadH, vertical = Space.S2)) {
            CupertinoSegmented(
                order.map { it.title }, order.indexOf(current).coerceAtLeast(0),
                { settings.setHomeMapSource(order[it].id) }, large = true,
            )
        }
    }
}

/**
 * Harita alanında DiPlay kartı: kurulu değil / CarPlay haritası akmıyor / canlı harita başka alanda.
 * "DiPlay'i aç" DiPlay'i tam ekran açar (gömülü harita servisinin paketi, yoksa etiketi "DiPlay" olan uygulama).
 */
@Composable
fun DiPlayMapCard(p: ApplePalette, reason: DiPlayCardReason, modifier: Modifier) {
    val ctx = LocalContext.current
    val installed = remember { DiPlayLauncher.servicePackage(ctx) != null || DiPlayBridge.isInstalled(ctx) }
    val (title, detail) = when (reason) {
        DiPlayCardReason.NOT_AVAILABLE ->
            if (installed) "DiPlay haritası yok" to "Bu DiPlay sürümü haritayı paylaşmıyor (Android 11+ ve gömülü harita servisi gerekir)."
            else "DiPlay kurulu değil" to "CarPlay görüntüsünü DiPlay alır; kurulunca CarPlay haritası burada görünür."
        DiPlayCardReason.NOT_STREAMING -> "CarPlay haritası akmıyor" to "iPhone bağlanıp DiPlay haritayı paylaşınca canlı CarPlay haritası burada görünür."
        DiPlayCardReason.IN_USE_ELSEWHERE -> "CarPlay haritası diğer alanda" to "Canlı DiPlay haritası aynı anda tek alanda gösterilir."
    }
    Column(
        modifier.glass(p, com.bivaydi.premium.core.ui.Radius.Card, GlassLevel.Thick).padding(Space.S3),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterVertically),
    ) {
        StatusGlyph(Icons.Rounded.CastConnected, if (reason == DiPlayCardReason.NOT_AVAILABLE && !installed) p.orange else p.green, IconSize.App)
        Text(title, style = TypeScale.headline(p.label), maxLines = 1, textAlign = TextAlign.Center)
        Text(detail, style = TypeScale.footnote(p.secondaryLabel), maxLines = 3, textAlign = TextAlign.Center)
        if (installed) {
            PillButton(
                "DiPlay'i aç", { if (!DiPlayLauncher.open(ctx)) DiPlayBridge.launch(ctx) }, primary = true,
                modifier = Modifier.height(TouchTarget),
            )
        }
    }
}
