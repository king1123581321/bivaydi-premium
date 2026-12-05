1. UI Spesifikasyonu (Apple HIG / CarPlay Estetiği)
Renk Paleti (Katmanlı Koyu Sistem)
| Token | HEX | Kullanım Alanı |
|---|---|---|
| BackgroundPrimary | #0F1115 | Ana launcher zemini (OLED/LCD yansıma azaltıcı derin antrasit) |
| SurfaceCard | #181B22 | Dashboard kartları ve sol dock zemini |
| SurfaceElevated | #222630 | Aktif butonlar, medya albüm kapağı/kontrol zemini, kısayol kutuları |
| BorderSubtle | #FFFFFF (%10 alfa — 0x1AFFFFFF) | 1.dp yarı saydam kart ve dock kenarlıkları |
| TextPrimary | #F5F7FA | Başlıklar, saat, aktif şarkı/rota bilgisi |
| TextSecondary | #9CA3AF | Alt etiketler, sanatçı adı, ikincil durum bilgisi (min. %7+ kontrast) |
| AccentPrimary | #0A84FF | CarPlay mavi vurgu: aktif navigasyon, "Mevcut Uygulamama Dön", sayfa göstergesi |
| AccentSuccess | #30D158 | Bağlantı aktif (Wi-Fi/BT), şarj/hazır durumu |
| AccentWarning | #FF9F0A | Düşük yakıt/menzil veya dikkat gerektiren telemetri |
Tipografi (Minimum 14.sp Kuralı + Tabular Rakamlar)
 * Saat (Dock): 20.sp, FontWeight.SemiBold, fontFeatureSettings = "tnum" (rakam genişliği sabit, titreşimsiz geçiş).
 * Kart Ana Başlığı: 20.sp (standart) / 18.sp (kompakt <= 520.dp), FontWeight.SemiBold, maxLines = 1, TextOverflow.Ellipsis.
 * İkincil Bilgi / Sanatçı / Mesafe: 15.sp (standart) / 14.sp (kompakt), FontWeight.Medium, maxLines = 1, TextOverflow.Ellipsis.
 * Buton ve Kısayol Etiketleri: 14.sp (alt sınır), FontWeight.Medium, maxLines = 1, TextOverflow.Ellipsis.
Ölçüler, Boşluklar ve Adaptif Kırılım (maxHeight <= 520.dp)
 * Sol Sabit Dock: Genişlik 88.dp. İçerik dikey Arrangement.SpaceBetween. Standart dikey padding 16.dp, kompakt (<= 520.dp) 10.dp.
 * Dokunma Hedefleri:
   * İkincil butonlar (Dock navigasyon, Medya ileri/geri, Kısayollar): min. 56.dp x 56.dp.
   * Birincil aksiyonlar ("Mevcut Uygulamama Dön", Play/Pause, Ana rota aksiyonu): 64.dp – 72.dp.
 * Dashboard Yerleşim Oranları: Dock sonrası kalan genişlikte yatay Row:
   * Sol Kart (Navigasyon / Araç Durumu): weight(0.40f) (%40)
   * Orta-Sağ Kart (Medya Oynatıcı): weight(0.35f) (%35)
   * Sağ Panel (4–6 Hızlı Erişim Kısayolu): weight(0.25f) (%25)
 * Köşe Yarıçapları ve Boşluklar:
   * Kart dış boşluğu (gutter): 16.dp (standart) / 10.dp (kompakt).
   * Kart iç padding: 20.dp (standart) / 12.dp (kompakt).
   * Kart köşe yarıçapı: 24.dp (standart) / 18.dp (kompakt).
   * İç buton köşe yarıçapı: 16.dp (veya dairesel aksiyonlarda CircleShape).
2. Derlenebilir Jetpack Compose Kodu
Gerekli bağımlılıklar (projenizde yoksa build.gradle.kts içine ekleyin):
 * androidx.compose.material3:material3
 * androidx.compose.foundation:foundation (HorizontalPager için)
 * androidx.compose.material:material-icons-extended
package com.example.carlauncher.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

// ============================================================================
// 1. TASARIM TOKENLARI & ADAPTİF ÖLÇÜLER
// ============================================================================

object CarColors {
    val BackgroundPrimary = Color(0xFF0F1115)
    val SurfaceCard = Color(0xFF181B22)
    val SurfaceElevated = Color(0xFF222630)
    val BorderSubtle = Color(0x1AFFFFFF) // 10% beyaz
    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xFF9CA3AF)
    val AccentPrimary = Color(0xFF0A84FF)
    val AccentSuccess = Color(0xFF30D158)
    val AccentWarning = Color(0xFFFF9F0A)
}

@Immutable
data class CarLayoutMetrics(
    val isCompactHeight: Boolean,
    val outerPadding: Dp,
    val cardSpacing: Dp,
    val cardPadding: Dp,
    val cardCornerRadius: Dp,
    val titleSize: androidx.compose.ui.unit.TextUnit,
    val subtitleSize: androidx.compose.ui.unit.TextUnit,
    val labelSize: androidx.compose.ui.unit.TextUnit,
    val primaryActionSize: Dp,
    val secondaryActionSize: Dp
) {
    companion object {
        fun fromHeight(maxHeight: Dp): CarLayoutMetrics {
            val compact = maxHeight <= 520.dp
            return CarLayoutMetrics(
                isCompactHeight = compact,
                outerPadding = if (compact) 10.dp else 18.dp,
                cardSpacing = if (compact) 10.dp else 16.dp,
                cardPadding = if (compact) 12.dp else 20.dp,
                cardCornerRadius = if (compact) 18.dp else 24.dp,
                titleSize = if (compact) 18.sp else 22.sp,
                subtitleSize = if (compact) 14.sp else 16.sp,
                labelSize = 14.sp, // Ergonomik alt sınır
                primaryActionSize = if (compact) 64.dp else 72.dp,
                secondaryActionSize = 56.dp // Ergonomik alt sınır
            )
        }
    }
}

// ============================================================================
// 2. DURUM MODELLERİ (STATE)
// ============================================================================

enum class LauncherDestination { DASHBOARD, APP_DRAWER }

data class NavigationState(
    val isActive: Boolean = false,
    val nextManeuver: String = "",
    val distanceToTurn: String = "",
    val etaText: String = "",
    val vehicleRangeKm: Int = 340,
    val outsideTempCelsius: Int = 19
)

data class MediaState(
    val hasActiveMedia: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val progress: Float = 0f
)

data class QuickShortcut(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val tint: Color = CarColors.TextPrimary
)

data class CarAppItem(
    val packageName: String,
    val name: String,
    val icon: ImageVector,
    val accentColor: Color
)

data class CarLauncherUiState(
    val currentTime: String = "13:04",
    val isWifiConnected: Boolean = true,
    val isBluetoothConnected: Boolean = true,
    val currentDestination: LauncherDestination = LauncherDestination.DASHBOARD,
    val navigation: NavigationState = NavigationState(),
    val media: MediaState = MediaState(),
    val shortcuts: List<QuickShortcut> = defaultShortcuts(),
    val installedApps: List<CarAppItem> = defaultApps()
)

private fun defaultShortcuts() = listOf(
    QuickShortcut("nav", "Harita", Icons.Rounded.Map, CarColors.AccentPrimary),
    QuickShortcut("phone", "Telefon", Icons.Rounded.Call, CarColors.AccentSuccess),
    QuickShortcut("music", "Müzik", Icons.Rounded.MusicNote, Color(0xFFFF375F)),
    QuickShortcut("climate", "Klima", Icons.Rounded.AcUnit, Color(0xFF64D2FF)),
    QuickShortcut("messages", "Mesajlar", Icons.Rounded.ChatBubble, CarColors.AccentSuccess),
    QuickShortcut("settings", "Ayarlar", Icons.Rounded.Settings, CarColors.TextSecondary)
)

private fun defaultApps() = listOf(
    CarAppItem("app.maps", "Navigasyon", Icons.Rounded.Navigation, Color(0xFF0A84FF)),
    CarAppItem("app.spotify", "Müzik", Icons.Rounded.LibraryMusic, Color(0xFF30D158)),
    CarAppItem("app.phone", "Telefon", Icons.Rounded.Phone, Color(0xFF32D74B)),
    CarAppItem("app.radio", "Radyo", Icons.Rounded.Radio, Color(0xFFFF9F0A)),
    CarAppItem("app.climate", "İklimlendirme", Icons.Rounded.Thermostat, Color(0xFF64D2FF)),
    CarAppItem("app.vehicle", "Araç Verisi", Icons.Rounded.DirectionsCar, Color(0xFFBF5AF2)),
    CarAppItem("app.podcast", "Podcast", Icons.Rounded.Podcasts, Color(0xFFFF375F)),
    CarAppItem("app.calendar", "Takvim", Icons.Rounded.CalendarToday, Color(0xFFFF453A)),
    CarAppItem("app.settings", "Ayarlar", Icons.Rounded.Tune, Color(0xFF8E8E93)),
    CarAppItem("app.weather", "Hava Durumu", Icons.Rounded.WbSunny, Color(0xFFFFD60A))
)

// ============================================================================
// 3. ANA LAUNCHER EKRANI
// ============================================================================

@Composable
fun CarLauncherScreen(
    uiState: CarLauncherUiState,
    onNavigateHome: () -> Unit,
    onNavigateBack: () -> Unit,
    onToggleAppDrawer: () -> Unit,
    onReturnToHostApp: () -> Unit,
    onOpenNavigation: () -> Unit,
    onMediaPlayPause: () -> Unit,
    onMediaPrevious: () -> Unit,
    onMediaNext: () -> Unit,
    onShortcutClick: (QuickShortcut) -> Unit,
    onAppClick: (CarAppItem) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(CarColors.BackgroundPrimary)
    ) {
        val metrics = remember(maxHeight) { CarLayoutMetrics.fromHeight(maxHeight) }

        Row(modifier = Modifier.fillMaxSize()) {
            // SOL SABİT DOCK (88.dp)
            LeftCarDock(
                currentTime = uiState.currentTime,
                isWifiConnected = uiState.isWifiConnected,
                isBluetoothConnected = uiState.isBluetoothConnected,
                currentDestination = uiState.currentDestination,
                isCompact = metrics.isCompactHeight,
                onHomeClick = onNavigateHome,
                onBackClick = onNavigateBack,
                onAppDrawerClick = onToggleAppDrawer,
                onReturnToHostApp = onReturnToHostApp
            )

            // ANA İÇERİK ALANI
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(metrics.outerPadding)
            ) {
                AnimatedContent(
                    targetState = uiState.currentDestination,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "LauncherContentTransition"
                ) { destination ->
                    when (destination) {
                        LauncherDestination.DASHBOARD -> {
                            SplitDashboard(
                                navigation = uiState.navigation,
                                media = uiState.media,
                                shortcuts = uiState.shortcuts,
                                metrics = metrics,
                                onOpenNavigation = onOpenNavigation,
                                onMediaPlayPause = onMediaPlayPause,
                                onMediaPrevious = onMediaPrevious,
                                onMediaNext = onMediaNext,
                                onShortcutClick = onShortcutClick
                            )
                        }
                        LauncherDestination.APP_DRAWER -> {
                            PaginatedAppDrawer(
                                apps = uiState.installedApps,
                                metrics = metrics,
                                onAppClick = onAppClick
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 4. SOL SABİT DOCK (88dp)
// ============================================================================

@Composable
private fun LeftCarDock(
    currentTime: String,
    isWifiConnected: Boolean,
    isBluetoothConnected: Boolean,
    currentDestination: LauncherDestination,
    isCompact: Boolean,
    onHomeClick: () -> Unit,
    onBackClick: () -> Unit,
    onAppDrawerClick: () -> Unit,
    onReturnToHostApp: () -> Unit
) {
    val verticalPad = if (isCompact) 10.dp else 16.dp

    Column(
        modifier = Modifier
            .width(88.dp)
            .fillMaxHeight()
            .background(CarColors.SurfaceCard)
            .border(width = 1.dp, color = CarColors.BorderSubtle)
            .padding(vertical = verticalPad, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Üst: Tabular Saat + Bağlantı Durumları
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = currentTime,
                color = CarColors.TextPrimary,
                style = TextStyle(
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = "Wi-Fi",
                    tint = if (isWifiConnected) CarColors.AccentSuccess else CarColors.TextSecondary.copy(alpha = 0.4f),
                    modifier = Modifier.size(16.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.Bluetooth,
                    contentDescription = "Bluetooth",
                    tint = if (isBluetoothConnected) CarColors.AccentPrimary else CarColors.TextSecondary.copy(alpha = 0.4f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Orta: Ana Sayfa, Geri, Uygulamalar Menüsü (Min 56dp dokunma hedefi)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 12.dp)
        ) {
            DockIconButton(
                icon = Icons.Rounded.Home,
                contentDescription = "Ana Sayfa",
                isActive = currentDestination == LauncherDestination.DASHBOARD,
                onClick = onHomeClick
            )
            DockIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Geri",
                isActive = false,
                onClick = onBackClick
            )
            DockIconButton(
                icon = Icons.Rounded.Apps,
                contentDescription = "Uygulamalar",
                isActive = currentDestination == LauncherDestination.APP_DRAWER,
                onClick = onAppDrawerClick
            )
        }

        // Alt: Mevcut Uygulamama Dön (64dp ana aksiyon hedefi)
        Surface(
            onClick = onReturnToHostApp,
            shape = RoundedCornerShape(18.dp),
            color = CarColors.AccentPrimary,
            modifier = Modifier.size(64.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ExitToApp,
                    contentDescription = "Mevcut Uygulamama Dön",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@Composable
private fun DockIconButton(
    icon: ImageVector,
    contentDescription: String,
    isActive: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isActive) CarColors.SurfaceElevated else Color.Transparent,
        border = if (isActive) BorderStroke(1.dp, CarColors.BorderSubtle) else null,
        modifier = Modifier.size(56.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isActive) CarColors.AccentPrimary else CarColors.TextSecondary,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

// ============================================================================
// 5. SPLIT DASHBOARD (%40 / %35 / %25)
// ============================================================================

@Composable
private fun SplitDashboard(
    navigation: NavigationState,
    media: MediaState,
    shortcuts: List<QuickShortcut>,
    metrics: CarLayoutMetrics,
    onOpenNavigation: () -> Unit,
    onMediaPlayPause: () -> Unit,
    onMediaPrevious: () -> Unit,
    onMediaNext: () -> Unit,
    onShortcutClick: (QuickShortcut) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(metrics.cardSpacing)
    ) {
        // SOL (%40): Navigasyon & Araç Durum Kartı
        NavigationVehicleCard(
            state = navigation,
            metrics = metrics,
            onOpenNavigation = onOpenNavigation,
            modifier = Modifier
                .weight(0.40f)
                .fillMaxHeight()
        )

        // ORTA-SAĞ (%35): Medya Oynatıcı Kartı
        MediaPlayerCard(
            state = media,
            metrics = metrics,
            onPlayPause = onMediaPlayPause,
            onPrevious = onMediaPrevious,
            onNext = onMediaNext,
            modifier = Modifier
                .weight(0.35f)
                .fillMaxHeight()
        )

        // SAĞ (%25): 4–6 Hızlı Erişim Kısayolu
        QuickShortcutsPanel(
            shortcuts = shortcuts.take(6),
            metrics = metrics,
            onShortcutClick = onShortcutClick,
            modifier = Modifier
                .weight(0.25f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun CarCardContainer(
    metrics: CarLayoutMetrics,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = CarColors.SurfaceCard,
        border = BorderStroke(1.dp, CarColors.BorderSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(metrics.cardPadding),
            verticalArrangement = Arrangement.SpaceBetween,
            content = content
        )
    }
}

@Composable
private fun NavigationVehicleCard(
    state: NavigationState,
    metrics: CarLayoutMetrics,
    onOpenNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    CarCardContainer(metrics = metrics, modifier = modifier) {
        // Üst Telemetri Şeridi
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.EvStation,
                    contentDescription = null,
                    tint = CarColors.AccentSuccess,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "${state.vehicleRangeKm} km menzil",
                    color = CarColors.TextSecondary,
                    fontSize = metrics.labelSize,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "${state.outsideTempCelsius}°C",
                color = CarColors.TextPrimary,
                fontSize = metrics.labelSize,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        // Orta: Aktif Rota veya Boş Placeholder
        if (state.isActive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (metrics.isCompactHeight) 52.dp else 64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(CarColors.AccentPrimary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TurnRight,
                        contentDescription = null,
                        tint = CarColors.AccentPrimary,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.distanceToTurn,
                        color = CarColors.AccentPrimary,
                        fontSize = metrics.titleSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = state.nextManeuver,
                        color = CarColors.TextPrimary,
                        fontSize = metrics.subtitleSize,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.etaText.isNotBlank()) {
                        Text(
                            text = state.etaText,
                            color = CarColors.TextSecondary,
                            fontSize = metrics.labelSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Aktif Rota Yok",
                    color = CarColors.TextPrimary,
                    fontSize = metrics.titleSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Sürüşe hazır • Haritayı açmak için dokunun",
                    color = CarColors.TextSecondary,
                    fontSize = metrics.labelSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Alt Ana Aksiyon (64dp yükseklik)
        Button(
            onClick = onOpenNavigation,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = CarColors.SurfaceElevated,
                contentColor = CarColors.TextPrimary
            ),
            border = BorderStroke(1.dp, CarColors.BorderSubtle),
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Navigation,
                contentDescription = null,
                tint = CarColors.AccentPrimary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (state.isActive) "Rotayı Yönet" else "Navigasyonu Başlat",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MediaPlayerCard(
    state: MediaState,
    metrics: CarLayoutMetrics,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    CarCardContainer(metrics = metrics, modifier = modifier) {
        // Üst: Albüm Kapağı & Parça Bilgisi
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (metrics.isCompactHeight) 52.dp else 68.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(CarColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Album,
                    contentDescription = null,
                    tint = if (state.hasActiveMedia) CarColors.AccentPrimary else CarColors.TextSecondary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (state.hasActiveMedia) state.title else "Medya Oynatılmıyor",
                    color = CarColors.TextPrimary,
                    fontSize = metrics.titleSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (state.hasActiveMedia) state.artist else "Ses kaynağı bekleniyor",
                    color = CarColors.TextSecondary,
                    fontSize = metrics.subtitleSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Orta: İlerleme Çubuğu
        LinearProgressIndicator(
            progress = { if (state.hasActiveMedia) state.progress.coerceIn(0f, 1f) else 0f },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = CarColors.AccentPrimary,
            trackColor = CarColors.SurfaceElevated
        )

        // Alt: Medya Kontrolleri (56dp / 64-72dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onPrevious,
                enabled = state.hasActiveMedia,
                shape = CircleShape,
                color = CarColors.SurfaceElevated,
                modifier = Modifier.size(metrics.secondaryActionSize)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Önceki",
                        tint = if (state.hasActiveMedia) CarColors.TextPrimary else CarColors.TextSecondary.copy(alpha = 0.4f),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Surface(
                onClick = onPlayPause,
                shape = CircleShape,
                color = CarColors.AccentPrimary,
                modifier = Modifier.size(metrics.primaryActionSize)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Duraklat" else "Oynat",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Surface(
                onClick = onNext,
                enabled = state.hasActiveMedia,
                shape = CircleShape,
                color = CarColors.SurfaceElevated,
                modifier = Modifier.size(metrics.secondaryActionSize)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Sonraki",
                        tint = if (state.hasActiveMedia) CarColors.TextPrimary else CarColors.TextSecondary.copy(alpha = 0.4f),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickShortcutsPanel(
    shortcuts: List<QuickShortcut>,
    metrics: CarLayoutMetrics,
    onShortcutClick: (QuickShortcut) -> Unit,
    modifier: Modifier = Modifier
) {
    val rows = shortcuts.chunked(2)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(metrics.cardSpacing)
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(metrics.cardSpacing)
            ) {
                rowItems.forEach { item ->
                    Surface(
                        onClick = { onShortcutClick(item) },
                        shape = RoundedCornerShape(metrics.cardCornerRadius),
                        color = CarColors.SurfaceCard,
                        border = BorderStroke(1.dp, CarColors.BorderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = 56.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = item.tint,
                                modifier = Modifier.size(if (metrics.isCompactHeight) 24.dp else 28.dp)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = item.label,
                                color = CarColors.TextPrimary,
                                fontSize = metrics.labelSize,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                if (rowItems.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

// ============================================================================
// 6. APP DRAWER (Yatay Kaydırmalı HorizontalPager + Sayfa Göstergesi)
// ============================================================================

@Composable
private fun PaginatedAppDrawer(
    apps: List<CarAppItem>,
    metrics: CarLayoutMetrics,
    onAppClick: (CarAppItem) -> Unit
) {
    val columns = 4
    val rows = 2
    val itemsPerPage = columns * rows
    val pageCount = maxOf(1, ceil(apps.size / itemsPerPage.toFloat()).toInt())
    val pagerState = rememberPagerState(pageCount = { pageCount })

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            pageSpacing = metrics.cardSpacing
        ) { pageIndex ->
            val pageApps = apps.drop(pageIndex * itemsPerPage).take(itemsPerPage)
            val appRows = pageApps.chunked(columns)

            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(metrics.cardSpacing)
            ) {
                for (r in 0 until rows) {
                    val rowApps = appRows.getOrNull(r) ?: emptyList()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(metrics.cardSpacing)
                    ) {
                        for (c in 0 until columns) {
                            val app = rowApps.getOrNull(c)
                            if (app != null) {
                                AppDrawerTile(
                                    app = app,
                                    metrics = metrics,
                                    onClick = { onAppClick(app) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Sayfa Göstergesi (Page Indicator)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (metrics.isCompactHeight) 8.dp else 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(pageCount) { index ->
                val isSelected = pagerState.currentPage == index
                Box(
                    modifier = Modifier
                        .padding(horizontal = 5.dp)
                        .height(8.dp)
                        .width(if (isSelected) 24.dp else 8.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSelected) CarColors.AccentPrimary
                            else CarColors.TextSecondary.copy(alpha = 0.35f)
                        )
                )
            }
        }
    }
}

@Composable
private fun AppDrawerTile(
    app: CarAppItem,
    metrics: CarLayoutMetrics,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = CarColors.SurfaceCard,
        border = BorderStroke(1.dp, CarColors.BorderSubtle),
        modifier = modifier.heightIn(min = 72.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(if (metrics.isCompactHeight) 52.dp else 64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(app.accentColor.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = app.icon,
                    contentDescription = app.name,
                    tint = app.accentColor,
                    modifier = Modifier.size(if (metrics.isCompactHeight) 30.dp else 36.dp)
                )
            }
            Spacer(Modifier.height(if (metrics.isCompactHeight) 6.dp else 10.dp))
            Text(
                text = app.name,
                color = CarColors.TextPrimary,
                fontSize = metrics.labelSize,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

Entegrasyon Notu
Mevcut Android aktiviteniz veya Compose navigasyonunuz içinde CarLauncherScreen bileşenini doğrudan çağırabilirsiniz:
 * "Mevcut Uygulamama Dön" butonu onReturnToHostApp callback'i ile tetiklenir; buraya mevcut aktivitenize dönüş (finish() veya ilgili NavController rotası) bağlanmalıdır.
 * Ekran yüksekliği 1280x480 gibi <= 520.dp değerine düştüğünde CarLayoutMetrics.fromHeight tüm boşlukları, köşe yarıçaplarını ve ikon boyutlarını otomatik daraltarak dikey taşmayı önler; 56.dp ve 64.dp dokunma hedefleri korunur.
