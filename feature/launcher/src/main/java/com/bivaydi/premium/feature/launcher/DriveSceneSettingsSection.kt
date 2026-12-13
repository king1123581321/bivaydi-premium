package com.bivaydi.premium.feature.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.vehicle.settings.AppSettings

/**
 * "Sürüş sahnesi" ayarları: otomatik geçiş (varsayılan KAPALI), gösterge, ve her görsel uyarı ayrı ayrı.
 * Yalnız ekran; araca hiçbir komut gönderilmez.
 */
@Composable
fun DriveSceneSettingsSection(settings: AppSettings) {
    val autoD by settings.driveSceneAutoD.collectAsState()
    val onCluster by settings.driveSceneOnCluster.collectAsState()
    val lead by settings.driveSceneLead.collectAsState()
    val ped by settings.driveScenePedestrian.collectAsState()
    val lane by settings.driveSceneLane.collectAsState()
    val bs by settings.driveSceneBlindSpot.collectAsState()
    val wx by settings.driveSceneWeather.collectAsState()
    GroupedSection(
        header = "Sürüş sahnesi",
        footer = "Önden kameranın tespitlerinden çizilen sade bir yol görünümüdür; mesafeler tek kamera tahminidir (≈). " +
            "Tahmine dayalı görsel uyarılardır, aracı kontrol etmez. Kamera açık değilse sahne yalnız yolu ve hızı gösterir. " +
            "Kör nokta vurgusu yalnız araçtan kör nokta bilgisi okunabiliyorsa görünür.",
    ) {
        GroupedRow("Vites D'de otomatik aç", subtitle = "Orta ekran sahneye geçer; P/R/N'de önceki ekrana döner",
            trailing = { CupertinoSwitch(autoD, settings::setDriveSceneAutoD) })
        GroupedRow("Göstergede göster", subtitle = "Kadranın sahne katmanında (varsa)",
            trailing = { CupertinoSwitch(onCluster, settings::setDriveSceneOnCluster) })
        GroupedRow("Öndeki araç vurgusu", subtitle = "≈ 1,5 sn'den yakın takipte turuncu, ≈ 0,9 sn'de kırmızı · 30 km/s üstü",
            trailing = { CupertinoSwitch(lead, settings::setDriveSceneLead) })
        GroupedRow("Yaya / bisikletli vurgusu", subtitle = "Önde ≈ 25 m içinde",
            trailing = { CupertinoSwitch(ped, settings::setDriveScenePedestrian) })
        GroupedRow("Şerit çizgisi vurgusu", subtitle = "60 km/s üstü · sinyal verince susar",
            trailing = { CupertinoSwitch(lane, settings::setDriveSceneLane) })
        GroupedRow("Kör nokta kırmızısı", subtitle = "Yalnız araç verisi varsa",
            trailing = { CupertinoSwitch(bs, settings::setDriveSceneBlindSpot) })
        GroupedRow("Yağmur / kar efekti", subtitle = "Hava durumuna göre · \"kaygan yol olabilir\" notu", divider = false,
            trailing = { CupertinoSwitch(wx, settings::setDriveSceneWeather) })
    }
}
