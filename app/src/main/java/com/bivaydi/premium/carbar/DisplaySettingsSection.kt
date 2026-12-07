package com.bivaydi.premium.carbar

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CarBarEditorSheet
import com.bivaydi.premium.core.ui.CarBarHonestyText
import com.bivaydi.premium.core.ui.CarBarLayout
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.FullScreen
import com.bivaydi.premium.core.ui.FullScreenStatus
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.rememberCarBarStore
import com.bivaydi.premium.core.vehicle.settings.AppSettings

/**
 * Ayarlar → Modlar ve ayarlar → "Ekran ve araç çubuğu": Tam ekran (ve gerçekten gizlenip gizlenemediği), araç kontrol
 * çubuğunu aç/kapa ve düzenleyici. Araca komut yok; dürüst açıklama altbilgide.
 */
@Composable
fun DisplaySettingsSection(settings: AppSettings) {
    val p = LocalApplePalette.current
    val immersive by settings.immersive.collectAsStateWithLifecycle()
    val status by FullScreen.status.collectAsStateWithLifecycle()
    val store = rememberCarBarStore()
    val config by store.config.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val blocked = immersive && status == FullScreenStatus.Blocked

    GroupedSection(
        header = "Ekran ve araç çubuğu",
        footer = "$CarBarHonestyText Dış sıcaklık hava durumu servisinden gelir (araç sensörü değil); kabin sıcaklığı " +
            "okunamadığı için klima öğesi simgeyle görünür. Çubuğa basılı tutarak da düzenleyebilirsiniz.",
    ) {
        GroupedRow(
            "Tam ekran",
            subtitle = if (immersive) status.text else FullScreenStatus.Off.text,
            icon = Icons.Rounded.Fullscreen, iconTint = p.blue,
            trailing = { CupertinoSwitch(immersive, settings::setImmersive) },
        )
        if (blocked) {
            GroupedRow(
                "Araç kendi çubuklarını gizlemeye izin vermiyor",
                subtitle = "BYD'nin üst ve alt çubuğu ayrı bir sistem penceresi; uygulamalar gizleyemez. " +
                    "Çift çubuk görmek istemezseniz araç kontrol çubuğunu kapatabilirsiniz.",
                icon = Icons.Rounded.Warning, iconTint = p.orange,
            )
        }
        GroupedRow(
            "Araç kontrol çubuğu",
            subtitle = if (config.enabled) {
                "${config.visibleEntries.size} grup · ${CarBarLayout.effectiveHeight(config)} dp · en altta"
            } else "Kapalı",
            icon = Icons.Rounded.Dashboard, iconTint = p.indigo,
            trailing = { CupertinoSwitch(config.enabled, store::setEnabled) },
        )
        GroupedRow(
            "Kontrol çubuğunu düzenle",
            subtitle = "Gruplar, sıra, 7 tasarım, yükseklik",
            icon = Icons.Rounded.Tune, iconTint = p.gray, divider = false,
            onClick = { editing = true },
        )
    }
    if (editing) CarBarEditorSheet(config, store::update, onDismiss = { editing = false })
}
