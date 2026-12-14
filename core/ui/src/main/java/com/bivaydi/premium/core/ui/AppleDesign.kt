package com.bivaydi.premium.core.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Apple Human Interface Guidelines tabanlı tasarım dili:
 * SF Pro'ya en yakın açık lisanslı yazı (Inter / Inter Display, SIL OFL), Apple sistem renkleri,
 * "material" buzlu cam katmanları, 0.5–1pt ayraçlar, eşit genişlikli rakamlar, sürekli köşeler.
 */
val InterDisplay = FontFamily(
    Font(R.font.inter_display_extralight, FontWeight.ExtraLight),
    Font(R.font.inter_display_light, FontWeight.Light),
    Font(R.font.inter_display_regular, FontWeight.Normal),
    Font(R.font.inter_display_medium, FontWeight.Medium),
    Font(R.font.inter_display_semibold, FontWeight.SemiBold),
)

val InterText = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/** Apple sistem renkleri (koyu / açık görünüm). */
@Immutable
data class ApplePalette(
    val dark: Boolean,
    val background: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    val fill: Color,
    val material: Color,
    val materialEdge: Color,
    val blue: Color,
    val green: Color,
    val orange: Color,
    val red: Color,
    val indigo: Color,
    val purple: Color,
    val teal: Color,
    val pink: Color,
    /** systemGray: kapalı/pasif durumlar (anlam taşımayan nötr). */
    val gray: Color = Color(0xFF8E8E93),
    /** Kart / dock zemini (CarPlay katmanlı sistem: SurfaceCard). */
    val surface: Color = material,
    /** Kartın üstündeki katman: aktif düğme, kapak, kısayol kutusu (SurfaceElevated). */
    val surfaceElevated: Color = fill,
    /** 1dp kart / dock kenarı (BorderSubtle). */
    val border: Color = separator,
) {
    companion object {
        /**
         * Gece: katmanlı koyu sistem (docs/design/carplay-ui-spec.md) —
         * BackgroundPrimary #0F1115 → SurfaceCard #181B22 → SurfaceElevated #222630, kenar %10 beyaz.
         * Gölge yok; derinlik yalnız katman parlaklığıyla.
         */
        val Dark = ApplePalette(
            dark = true,
            background = CarTokens.BackgroundPrimary,
            label = CarTokens.TextPrimary,
            secondaryLabel = CarTokens.TextSecondary,
            tertiaryLabel = Color(0xFF6B7280),
            separator = CarTokens.BorderSubtle,
            fill = Color(0x14FFFFFF),
            material = CarTokens.SurfaceCard.copy(alpha = 0.96f),
            materialEdge = CarTokens.BorderSubtle,
            blue = CarTokens.AccentPrimary, green = CarTokens.AccentSuccess, orange = CarTokens.AccentWarning,
            red = Color(0xFFFF453A), indigo = Color(0xFF5E5CE6), purple = Color(0xFFBF5AF2),
            teal = Color(0xFF64D2FF), pink = Color(0xFFFF375F),
            surface = CarTokens.SurfaceCard,
            surfaceElevated = CarTokens.SurfaceElevated,
            border = CarTokens.BorderSubtle,
        )
        val Light = ApplePalette(
            dark = false,
            background = Color(0xFFF2F2F7),
            label = Color.Black,
            secondaryLabel = Color(0x993C3C43),
            tertiaryLabel = Color(0x4D3C3C43),
            separator = Color(0x1F000000),
            fill = Color(0x14000000),
            // Gündüz camı: daha opak (güneşte okunurluk), kenarda güçlü beyaz parıltı.
            material = Color(0xC7FFFFFF),
            materialEdge = Color(0xE6FFFFFF),
            blue = Color(0xFF007AFF), green = Color(0xFF34C759), orange = Color(0xFFFF9500),
            red = Color(0xFFFF3B30), indigo = Color(0xFF5856D6), purple = Color(0xFFAF52DE),
            teal = Color(0xFF32ADE6), pink = Color(0xFFFF2D55),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFE9E9EE),
            border = Color(0x14000000),
        )
    }
}

val LocalApplePalette = staticCompositionLocalOf { ApplePalette.Dark }

/**
 * CarPlay katmanlı koyu sistem belirteçleri (docs/design/carplay-ui-spec.md). Gece paleti ([ApplePalette.Dark])
 * ve [DiLinkColors] bu değerlerden beslenir; ekranlarda doğrudan HEX yazılmaz.
 */
object CarTokens {
    /** Ana zemin (2026-12 yenileme): OLED'e yakın derin siyah — gece düşük parlaklık, yansıma yok. Önce #0F1115. */
    val BackgroundPrimary = Color(0xFF0A0B0E)
    /** Kartlar ve dock zemini (cam katmanın opak karşılığı). Önce #181B22. */
    val SurfaceCard = Color(0xFF15171C)
    /** Aktif düğme, kapak/kontrol zemini, kısayol kutusu. Önce #222630. */
    val SurfaceElevated = Color(0xFF1F2229)
    /** 1dp yarı saydam kart/dock kenarı (%12 beyaz; cam kenar parıltısının tabanı). */
    val BorderSubtle = Color(0x1FFFFFFF)
    val TextPrimary = Color(0xFFF5F7FA)
    /** İkincil yazı: SurfaceCard üstünde ≈7.6:1 (sürüşte okunur). Önce #9CA3AF (≈6.9:1). */
    val TextSecondary = Color(0xFFA3AAB6)
    /** CarPlay mavisi: etkin navigasyon, birincil eylem, sayfa göstergesi. */
    val AccentPrimary = Color(0xFF0A84FF)
    /** Bağlı / şarj / hazır. */
    val AccentSuccess = Color(0xFF30D158)
    /** Düşük menzil, hız kamerası, dikkat isteyen telemetri. */
    val AccentWarning = Color(0xFFFF9F0A)
}

/** Araç içi asgari dokunma hedefi (eldivenli parmak) — birincil eylemler. */
val TouchTarget: Dp = 64.dp

/** İkincil eylemler (dock gezinmesi, medya ileri/geri, kısayollar) için alt sınır. */
val SecondaryTouchTarget: Dp = 56.dp

/** Etiketler için yazı alt sınırı (sürüşte okunurluk). */
val MinLabelSize: TextUnit = 14.sp

/**
 * Adaptif ölçüler (spec: yükseklik ≤ 520dp → kompakt). Tüm ana ekran kartları, dock ve medya kontrolleri
 * buradan beslenir; ekranlara tek tek boşluk/köşe sabiti serpiştirilmez.
 */
@Immutable
data class CarLayoutMetrics(
    val compact: Boolean,
    /** Kartlar arası ve dış boşluk. */
    val gutter: Dp,
    /** Kart iç boşluğu. */
    val cardPadding: Dp,
    /** Kart köşe yarıçapı. */
    val cardCorner: Dp,
    /** Kart içi düğme / kapak köşe yarıçapı. */
    val innerCorner: Dp,
    /** Kart başlığı (SemiBold). */
    val titleSize: TextUnit,
    /** İkincil bilgi: sanatçı, mesafe, durum (Medium). */
    val secondarySize: TextUnit,
    /** Düğme / kısayol etiketi (alt sınır 14sp). */
    val labelSize: TextUnit,
    /** Birincil eylem: Oynat/Duraklat, ana rota eylemi (64–72dp). */
    val primaryTarget: Dp,
    /** İkincil eylem: ileri/geri, dock, kısayol (≥56dp). */
    val secondaryTarget: Dp,
    /** Dock genişliği (yatay ekranda sol sabit dock). */
    val dockWidth: Dp,
    /** Dock dikey iç boşluğu. */
    val dockPadding: Dp,
    /** Yatay ekranda "Alt" dock seçiliyken yüzen alt çubuğun yüksekliği (standart 84, kompakt 72dp). */
    val floatingDockHeight: Dp = 84.dp,
) {
    companion object {
        val CompactBreakpoint: Dp = 520.dp

        fun fromHeight(maxHeight: Dp): CarLayoutMetrics {
            val c = maxHeight <= CompactBreakpoint
            return CarLayoutMetrics(
                compact = c,
                gutter = if (c) 10.dp else 16.dp,
                cardPadding = if (c) 12.dp else 20.dp,
                cardCorner = if (c) Radius.CardCompact else Radius.Card,
                innerCorner = Radius.Control,
                titleSize = if (c) 18.sp else 20.sp,
                secondarySize = if (c) 14.sp else 15.sp,
                labelSize = MinLabelSize,
                primaryTarget = if (c) 64.dp else 72.dp,
                secondaryTarget = SecondaryTouchTarget,
                dockWidth = 88.dp,
                dockPadding = if (c) 10.dp else 16.dp,
                floatingDockHeight = if (c) 72.dp else 84.dp,
            )
        }

        val Standard = fromHeight(720.dp)
    }
}

/**
 * Klasik dock'un yeri (Ayarlar → Görünüm → Dock konumu). [index] AppSettings'te saklanan değerdir (eski 0 Sol / 1 Alt
 * korunur; yeniler sona eklenir). Yatayda dört kenar da geçerli; dikeyde yalnız Üst ve Alt ([effective]).
 */
enum class DockPosition(val index: Int, val title: String) {
    Left(0, "Sol"), Bottom(1, "Alt"), Top(2, "Üst"), Right(3, "Sağ");

    /** Dikey yan şerit (88dp kabuk) mı, yatay yüzen çubuk mu. */
    val vertical: Boolean get() = this == Left || this == Right

    companion object {
        /** Seçicideki sıra: Sol / Sağ / Üst / Alt. */
        val PickerOrder: List<DockPosition> = listOf(Left, Right, Top, Bottom)

        fun fromIndex(i: Int): DockPosition = entries.firstOrNull { it.index == i } ?: Left

        /**
         * Ekrana uygulanan yer. Dikey (9:16) ekranda yan dock içeriği çok daraltır: Sol/Sağ → Alt; Üst korunur.
         * Saf (birim testli).
         */
        fun effective(selected: DockPosition, landscape: Boolean): DockPosition = when {
            landscape -> selected
            selected == Top -> Top
            else -> Bottom
        }
    }
}

/**
 * Dock'un içerik alanından aldığı pay (dp, saf hesap; birim testli). Her kenar: dock o kenardaysa dock payı, değilse
 * yalnız [gutter]. [presence] dört konumun yaydaki varlık oranları (0..1) → geçiş sırasında içerik payı yumuşak değişir.
 * [hidden] (0..1) tam ekran içerikte tüm paylar sıfıra iner.
 */
object DockInsets {
    data class Edges(val start: Float, val top: Float, val end: Float, val bottom: Float)

    fun landscape(
        presence: Map<DockPosition, Float>,
        gutter: Float,
        sideReserve: Float,
        barReserve: Float,
        hidden: Float = 0f,
    ): Edges {
        val h = hidden.coerceIn(0f, 1f)
        fun edge(pos: DockPosition, reserve: Float): Float {
            val p = (presence[pos] ?: 0f).coerceIn(0f, 1f)
            return (gutter + (reserve - gutter) * p) * (1f - h)
        }
        return Edges(
            start = edge(DockPosition.Left, sideReserve),
            top = edge(DockPosition.Top, barReserve),
            end = edge(DockPosition.Right, sideReserve),
            bottom = edge(DockPosition.Bottom, barReserve),
        )
    }
}

/** Dock: yan kabuk ve yüzen alt çubuk — Liquid Glass "kalın" cam, kenarlardan 12dp. */
object DockTokens {
    val FloatingMargin: Dp = 12.dp
    /** Yüzen alt çubuk köşesi (84dp yükseklikte neredeyse kapsül). */
    val FloatingCorner: Dp = Radius.Sheet
    /** Cam: SurfaceCard %92 (duvar kâğıdı hafifçe sezilir) + kenar parıltısı. */
    val FloatingSurface: Color = CarTokens.SurfaceCard.copy(alpha = 0.92f)
    /** Yan dock / dikey alt dock kabuğu: köşe ve dolgu. */
    val ShellCorner: Dp = Radius.Sheet
    val ShellSurface: Color = CarTokens.SurfaceCard.copy(alpha = 0.94f)
    /** Yan dock: öğeler arası boşluk ve etiket satırı yüksekliği (etiketler yalnız hepsi sığarsa gösterilir). */
    val SideGap: Dp = 12.dp
    val SideLabelHeight: Dp = 22.dp
    /** Etiketli simge genişliği ("Uygulamalar" sığsın). */
    val LabeledItemWidth: Dp = 84.dp
    /** Bu genişliğin altında (ya da kompakt yükseklikte) alt dock etiketleri gizlenir, yalnız simgeler kalır. */
    val LabelMinWidth: Dp = 1000.dp
}

/** Alt/Üst yüzen dock'un ekran kenarından kapladığı pay (kenar + çubuk + içerik boşluğu); üst katmanlar bu kadar içeride durur. */
val CarLayoutMetrics.floatingDockReserve: Dp get() = DockTokens.FloatingMargin + floatingDockHeight + gutter

/** Sol/Sağ yan dock'un kapladığı pay (kabuk + iki yanında boşluk). */
val CarLayoutMetrics.sideDockReserve: Dp get() = dockWidth + gutter * 2

/** Çağıranın verdiği ölçüler (ör. [AdaptiveDiLinkScaffold] pencere yüksekliğinden hesaplar). */
val LocalCarMetrics = staticCompositionLocalOf { CarLayoutMetrics.Standard }

/** Kart başlığı: 20/18sp SemiBold, tabular rakam. Tek satır + üç nokta ile kullanılır. */
fun CarLayoutMetrics.titleStyle(color: Color) = textStyle(titleSize, FontWeight.SemiBold, color)

/** İkincil bilgi: 15/14sp Medium, tabular rakam. */
fun CarLayoutMetrics.secondaryStyle(color: Color) = textStyle(secondarySize, FontWeight.Medium, color)

/** Düğme / kısayol etiketi: 14sp Medium, tabular rakam. */
fun CarLayoutMetrics.labelStyle(color: Color) = textStyle(labelSize, FontWeight.Medium, color)

/** CarPlay kartı: Liquid Glass "kalın" cam (SurfaceCard dolgu + kenar parıltısı + iç gölge), adaptif köşe. Dış gölge yok. */
fun Modifier.carCard(palette: ApplePalette, metrics: CarLayoutMetrics, elevated: Boolean = false): Modifier =
    glass(
        palette, metrics.cardCorner, GlassLevel.Thick,
        fill = if (elevated) palette.surfaceElevated else palette.surface,
    )

/**
 * Apple yay hareketi: kritik sönümlemeye yakın, ~250–350 ms'de oturur (sekme, Park→Sürüş, gece→gündüz).
 * Taşma/zıplama yok; sürüşte dikkat dağıtmaz. Bkz. [Motion].
 */
fun <T> appleSpring(): SpringSpec<T> = spring(dampingRatio = Motion.StandardDamping, stiffness = Spring.StiffnessMediumLow)

// =====================================================================================================================
// 2026-12 görsel yenileme ("Liquid Glass" çizgisi) — tek tasarım dili. Ayrıntı: docs/design/visual-refresh-2026-12.md
// Ekranlar bu ölçeklerden beslenir; yeni sabit serpiştirilmez.
// =====================================================================================================================

/** 8dp boşluk ızgarası (yarım adım [Half] yalnız simge–etiket arası gibi sıkı yerlerde). */
object Space {
    val Half: Dp = 4.dp
    val S1: Dp = 8.dp
    val S2: Dp = 16.dp
    val S3: Dp = 24.dp
    val S4: Dp = 32.dp
    val S5: Dp = 40.dp
    val S6: Dp = 48.dp
    val S8: Dp = 64.dp
    /** Ekran kenarı boşluğu (≥32dp). */
    val ScreenEdge: Dp = S4
}

/** Köşe yarıçapı ölçeği (kartlar 28–44dp sürekli köşe; kontroller 16dp; kapsül = yüksekliğin yarısı). */
object Radius {
    /** Küçük öğe: rozet kutusu, küçük resim. */
    val Small: Dp = 12.dp
    /** Kart içi düğme, dock öğesi, kontrol yüzeyi. */
    val Control: Dp = 16.dp
    /** Gruplu liste ve iç kart. */
    val Group: Dp = 28.dp
    /** Ana kart (standart) ve kompakt yükseklik karşılığı. */
    val Card: Dp = 28.dp
    val CardCompact: Dp = 24.dp
    /** Sayfa / sheet / büyük katman. */
    val Sheet: Dp = 36.dp
    /** Tam yükseklik panel ve dock kabuğu. */
    val Panel: Dp = 44.dp
}

/**
 * Tipografi ölçeği (Inter; rakamlar her yerde tabular). Bir ekranda en çok 3 kademe kullanılır:
 * dev değer ([Display]/[LargeTitle]) → küçük büyük-harf etiket ([Eyebrow]) → ikincil metin ([Callout]/[Footnote]).
 */
object TypeScale {
    val Display: TextUnit = 64.sp
    val LargeTitle: TextUnit = 34.sp
    val Title: TextUnit = 22.sp
    val Headline: TextUnit = 17.sp
    val Body: TextUnit = 17.sp
    val Callout: TextUnit = 16.sp
    val Footnote: TextUnit = MinLabelSize
    val Eyebrow: TextUnit = MinLabelSize

    fun largeTitle(color: Color) = displayNumber(LargeTitle, FontWeight.SemiBold, color).copy(letterSpacing = (-0.4).sp)
    fun title(color: Color) = textStyle(Title, FontWeight.SemiBold, color)
    fun headline(color: Color) = textStyle(Headline, FontWeight.SemiBold, color)
    fun body(color: Color) = textStyle(Body, FontWeight.Normal, color)
    fun callout(color: Color) = textStyle(Callout, FontWeight.Medium, color)
    fun footnote(color: Color) = textStyle(Footnote, FontWeight.Normal, color)
}

/** Simge boyutları (ince-orta çizgi, yuvarlak uç; `Icons.Rounded`). */
object IconSize {
    /** Metin içi / çip. */
    val Inline: Dp = 20.dp
    /** Liste satırı sağ/sol simgesi, dock simgesi. */
    val Row: Dp = 24.dp
    /** Düğme içi (≥56dp yüzeyde). */
    val Control: Dp = 28.dp
    /** Gruplu satırın renkli kare zemini ([IconTile]). */
    val TileRow: Dp = 36.dp
    /** Kart / hub kutusu. */
    val Tile: Dp = 48.dp
    /** Uygulama simgesi (ızgara). */
    val App: Dp = 72.dp
}

/**
 * Hareket: yaylar kısa ve sönümlü. Basma geri bildirimi [PressedScale] (0.96) — tüm tuş stilleri, kartlar, simgeler.
 * Sürüşte ([drive]) yay daha sert ve zıplamasız: durum değişir, göz takılmaz.
 */
object Motion {
    const val PressedScale = 0.96f
    const val ShortMs = 200
    const val MediumMs = 280
    const val LongMs = 350
    const val StandardDamping = 0.92f
    /** Basma yayı: ~200 ms, çok hafif canlılık (iOS dokunma). */
    fun <T> press(): SpringSpec<T> = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
    /** Sürüşte: zıplamasız, hızlı oturan yay. */
    fun <T> drive(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)
    fun <T> standard(reduce: Boolean = false): SpringSpec<T> = if (reduce) drive() else appleSpring()

    // ---- Tema geçişi (HMI Kit `transition`: 1200 ms, cubic-bezier(0.22, 1, 0.36, 1)) ----
    /** Duvar kâğıdı teması / gece↔gündüz renk geçişi süresi. */
    const val ThemeTransitionMs = 1200
    /** CSS cubic-bezier(0.22, 1, 0.36, 1) eşdeğeri ("easeOutQuint" benzeri: hızlı başlar, yumuşak oturur). */
    val ThemeEasing: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    fun <T> theme(): TweenSpec<T> = tween(ThemeTransitionMs, easing = ThemeEasing)

    // ---- Ekran geçişi yayı (HMI Kit spring-physics.js: response 0.42 s, damping 0.82) ----
    const val ScreenResponseSec = 0.42f
    const val ScreenDamping = 0.82f
    /** Giren ekran 0.94 → 1 ölçek + saydamlık (çıkan ekran Compose'da anında kalkar). Sürüşte yalnız kısa soluklaşma. */
    const val ScreenEnterScale = 0.94f

    /**
     * Yanıt süresinden (SwiftUI/CSS `response`, saniye) Compose yay sertliği: ω = 2π / response, k = ω² (birim kütle).
     * 0.42 s → ≈ 223.8.
     */
    fun stiffnessForResponse(responseSec: Float): Float {
        val omega = (2.0 * Math.PI / responseSec).toFloat()
        return omega * omega
    }

    /** Ekran (sekme / alt sayfa) giriş yayı; sürüşte [drive] (zıplamasız) kullanılır, bkz. `Modifier.screenEnter`. */
    fun <T> screen(): SpringSpec<T> = spring(dampingRatio = ScreenDamping, stiffness = stiffnessForResponse(ScreenResponseSec))
}

/**
 * Cam kalınlığı. [Clear] harita/kamera üstü çipler (içerik sezilir), [Regular] menü/sheet/gruplu liste,
 * [Thick] ana kartlar ve dock (sürüşte okunurluk). Bulanıklık kullanılmaz: yarı saydam katman + kenar parıltısı + iç gölge.
 */
enum class GlassLevel { Clear, Regular, Thick }

/** Liquid Glass çizim belirteçleri (saf; ekranlara serpiştirilmez). */
object GlassTokens {
    /** Kenar parıltısı kalınlığı (görünen). */
    val RimWidth: Dp = 1.dp
    /** İç gölge bandı (kenardan içe). */
    val InnerShadow: Dp = 10.dp

    /** Dolgu: palet yüzeyinden; [GlassLevel.Clear] daha saydam. */
    fun fill(p: ApplePalette, level: GlassLevel): Color = when (level) {
        GlassLevel.Thick -> p.surface
        GlassLevel.Regular -> p.material
        GlassLevel.Clear -> p.material.copy(alpha = p.material.alpha * (if (p.dark) 0.62f else 0.70f))
    }
    /** Üst kenar parıltısı (beyaz) yoğunluğu: üstte güçlü, altta söner. */
    fun rimTop(p: ApplePalette, level: GlassLevel): Float = when {
        !p.dark -> 0.95f
        level == GlassLevel.Clear -> 0.30f
        else -> 0.20f
    }
    fun rimBottom(p: ApplePalette): Float = if (p.dark) 0.04f else 0.35f
    /** Üst ışık süzmesi (yüzeyin üst %45'i). */
    fun sheen(p: ApplePalette): Float = if (p.dark) 0.045f else 0.30f
    /** İç gölge (alt kenar koyu bant): katman derinliği, dış gölge yerine. */
    fun innerShadow(p: ApplePalette): Float = if (p.dark) 0.22f else 0.05f
}

/**
 * Liquid Glass yüzeyi: yarı saydam katman + üst ışık süzmesi + iç gölge + üstten aydınlanan 1dp kenar parıltısı.
 * RenderEffect / bulanıklık yok (minSdk 29, sürüşte sabit kare süresi). Kırpma [RoundedCornerShape] ile (donanım
 * kenar yumuşatması); [tint] verilirse köşegen renk tonu (duvar kâğıdı/anlam rengi) eklenir.
 */
fun Modifier.glass(
    palette: ApplePalette,
    corner: Dp = Radius.Card,
    level: GlassLevel = GlassLevel.Regular,
    tint: Color? = null,
    fill: Color? = null,
): Modifier = glass(palette, RoundedCornerShape(corner), level, tint, fill)

fun Modifier.glass(
    palette: ApplePalette,
    shape: Shape,
    level: GlassLevel = GlassLevel.Regular,
    tint: Color? = null,
    fill: Color? = null,
): Modifier {
    val base = fill ?: GlassTokens.fill(palette, level)
    val rimTop = GlassTokens.rimTop(palette, level)
    val rimBottom = GlassTokens.rimBottom(palette)
    val sheenA = GlassTokens.sheen(palette)
    val innerA = GlassTokens.innerShadow(palette)
    val hairline = palette.border
    return this.clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply { addOutline(outline) }
        val rimPx = GlassTokens.RimWidth.toPx() * 2f // yarısı kırpılır → görünen 1dp
        val innerPx = GlassTokens.InnerShadow.toPx()
        val tintBrush = tint?.let {
            Brush.linearGradient(listOf(it.copy(alpha = it.alpha * 0.38f), Color.Transparent), Offset.Zero, Offset(size.width, size.height))
        }
        val sheen = Brush.verticalGradient(0f to Color.White.copy(alpha = sheenA), 0.45f to Color.Transparent, endY = size.height)
        val inner = Brush.verticalGradient(
            0f to Color.Transparent, 1f to Color.Black.copy(alpha = innerA),
            startY = (size.height - innerPx * 2f).coerceAtLeast(0f), endY = size.height,
        )
        val rim = Brush.verticalGradient(
            0f to Color.White.copy(alpha = rimTop), 0.5f to Color.White.copy(alpha = rimTop * 0.25f),
            1f to Color.White.copy(alpha = rimBottom), endY = size.height,
        )
        onDrawBehind {
            drawRect(base)
            tintBrush?.let { drawRect(it) }
            drawRect(sheen)
            if (innerA > 0f) drawRect(inner)
            drawPath(path, hairline, style = Stroke(rimPx))
            drawPath(path, rim, style = Stroke(rimPx))
        }
    }
}

/**
 * Statik arka plan bulanıklığı (ör. duvar kâğıdı): yalnız API 31+ (RenderEffect); altında hiçbir şey yapmaz —
 * çağıran önceden bulanıklaştırılmış bitmap kullanır. Canlı içerik (harita, kamera, video) üzerinde KULLANILMAZ.
 */
fun Modifier.staticBlur(radius: Dp): Modifier =
    if (android.os.Build.VERSION.SDK_INT >= 31) this.graphicsLayer {
        val r = radius.toPx()
        renderEffect = BlurEffect(r, r, TileMode.Clamp)
        clip = true
    } else this

/** Büyük, ince rakamlar (hız, menzil): Inter Display + tabular. */
fun displayNumber(size: TextUnit, weight: FontWeight = FontWeight.Light, color: Color = Color.Unspecified) = TextStyle(
    fontFamily = InterDisplay, fontWeight = weight, fontSize = size, color = color,
    fontFeatureSettings = "tnum", letterSpacing = (-0.035f * size.value).sp,
)

/** Metin stili (Inter + tabular rakamlar). */
fun textStyle(size: TextUnit, weight: FontWeight = FontWeight.Medium, color: Color = Color.Unspecified) = TextStyle(
    fontFamily = InterText, fontWeight = weight, fontSize = size, color = color, fontFeatureSettings = "tnum",
)

/** Küçük büyük harfli başlık (Apple "caption" + izleme). */
fun eyebrow(size: TextUnit, color: Color) = TextStyle(
    fontFamily = InterText, fontWeight = FontWeight.SemiBold, fontSize = size, color = color, letterSpacing = (size.value * 0.06f).sp,
)

/** Apple "material" katmanı → Liquid Glass "normal" cam ([glass]); [tint] köşegen renk tonu. Tüm sheet/menü/grup yüzeyleri. */
fun Modifier.appleMaterial(palette: ApplePalette, corner: Dp = Radius.Sheet, tint: Color? = null): Modifier =
    glass(palette, corner, GlassLevel.Regular, tint)

/** Gece/gündüz paleti seçer: 0 = otomatik (07–19 gündüz), 1 = gece, 2 = gündüz. */
fun paletteFor(mode: Int, hourOfDay: Int): ApplePalette = when (mode) {
    1 -> ApplePalette.Dark
    2 -> ApplePalette.Light
    else -> if (hourOfDay in 7..18) ApplePalette.Light else ApplePalette.Dark
}

@Composable
fun rememberHour(): Int {
    val clock = rememberClockText("HH")
    return clock.toIntOrNull() ?: 12
}

/**
 * Kokpit modları (Vale / Oto Yıkama / Mola) ve uyarı çipleri için belirteçler — ekranlara sabit serpiştirilmez.
 */
object ModeTokens {
    /** Mola modu: pencere parlaklığı (0..1; sistem ayarını yalnız bu pencere için geçersiz kılar). */
    const val RestWindowBrightness = 0.12f
    /** Mola modu: arayüzü karartan siyah örtünün opaklığı. */
    const val RestDimAlpha = 0.35f
    /** Oto Yıkama "Bitir": büyük, basılı tutulan düğme (su damlası/fırça yanlış dokunmasın). */
    val FinishButtonHeight: Dp = 112.dp
    /** PIN tuşu çapı (eldivenli parmak; ≥ [TouchTarget]). */
    val PinKey: Dp = 76.dp
    /** PIN noktası çapı. */
    val PinDot: Dp = 16.dp
    /** Mod kutucuğu yüksekliği (Aracım kartı 2×2 ızgara). */
    val ModeTile: Dp = 64.dp
    /** Mola modu saat rakamı. */
    val RestClockSize: TextUnit = 120.sp
}

/**
 * Uygulama Arşivi (iOS "App Library") belirteçleri — çekmece ekranları buradan beslenir, sabit serpiştirilmez.
 * Yazı boyutları: 3 kademe ([LargeText] arama/liste/başlık, [LabelText] kart ve simge etiketleri, [BadgeText] rozet).
 */
object AppLibraryTokens {
    /** Kategori kartı köşesi (sürekli köşe, ~28dp). */
    val CardCorner: Dp = 28.dp
    /** Kart iç boşluğu ve simgeler arası boşluk. */
    val CardPadding: Dp = 16.dp
    val CardIconGap: Dp = 14.dp
    /** Ekran kenarı boşluğu (≥32dp) ve kartlar arası boşluk. */
    val ScreenEdge: Dp = 32.dp
    val GridGap: Dp = 24.dp
    /** Yatayda kart en az bu genişlikte olursa 5 sütun, değilse 4. */
    val CardMinWidth: Dp = 208.dp
    const val LandscapeColumnsMax = 5
    const val LandscapeColumnsMin = 4
    const val PortraitColumns = 2
    /** Kart altı etiket mesafesi. */
    val CardLabelGap: Dp = 10.dp
    /** Arama kapsülü yüksekliği (≥64dp dokunma) ve en büyük genişliği. */
    val SearchHeight: Dp = TouchTarget
    val SearchMaxWidth: Dp = 880.dp
    /** Arama listesi: satır yüksekliği (≥64dp), simge. */
    val ListRowHeight: Dp = 72.dp
    val ListIcon: Dp = 48.dp
    val ListMaxWidth: Dp = 880.dp
    /** Klasör sayfası: simge ve hücre. */
    val FolderIcon: Dp = 80.dp
    val FolderCell: Dp = 144.dp
    val FolderMaxWidth: Dp = 1040.dp
    /** Uzun basma menüsü genişliği. */
    val MenuWidth: Dp = 420.dp
    /** Kırmızı bildirim rozeti. */
    val BadgeHeight: Dp = 26.dp
    val BadgeOffset: Dp = 8.dp
    /** Yazı kademeleri (en fazla 3; hepsi ≥14sp). */
    val LargeText: TextUnit = 20.sp
    val LabelText: TextUnit = 16.sp
    val BadgeText: TextUnit = MinLabelSize
    /** Simgeler bu boyut için bir kez çizilip önbelleğe alınır (küçükler ölçeklenir). */
    val IconRenderSize: Dp = 96.dp
    /** Basılıyken simge küçülmesi (iOS dokunma geri bildirimi). */
    const val PressedScale = Motion.PressedScale
    /** Açılış: dock düğmesinden ölçek + saydamlık. */
    const val OpenFromScale = 0.86f

    /** Cam kart dolgusu: gece %8 beyaz, gündüz yarı saydam beyaz malzeme. */
    fun glass(p: ApplePalette): Color = if (p.dark) p.fill else p.material
    /** Cam kart kenarı (1px). */
    fun glassEdge(p: ApplePalette): Color = if (p.dark) p.border else p.materialEdge
    /** Arşiv zemininin yumuşak renk lekeleri (bulanık arka plan hissi; paletten). */
    fun backdropGlows(p: ApplePalette): List<Color> {
        val a = if (p.dark) 0.20f else 0.14f
        return listOf(p.blue.copy(alpha = a), p.indigo.copy(alpha = a * 0.9f), p.teal.copy(alpha = a * 0.7f))
    }
    /** Klasör / menü arkasındaki karartma. */
    fun scrim(p: ApplePalette): Color = if (p.dark) Color.Black.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.22f)

    // ---- 5 tasarım (başlıktaki "⋯" ve Görünüm'den seçilir) ----
    /** Üst çubuk: arama kapsülü ortada, en çok bu genişlikte (boş cam şerit gibi uzamasın). */
    val HeaderSearchMaxWidth: Dp = 640.dp
    /** Izgara (A–Z): hücre en küçük genişliği ve simge. */
    val GridCell: Dp = 136.dp
    val GridIcon: Dp = 88.dp
    /** Liste: satır (≥64dp) ve en büyük genişlik; kategori/boyut sütunları. */
    val ListMetaWidth: Dp = 200.dp
    /** Dock Rafı (Launchpad): sayfa başına sütun × satır, simge, sayfa noktası. */
    const val ShelfColumns = 6
    const val ShelfRows = 4
    const val ShelfRowsPortrait = 6
    const val ShelfColumnsPortrait = 4
    val ShelfIcon: Dp = 96.dp
    val PageDot: Dp = 8.dp
    val PageDotTouch: Dp = 32.dp
    /** Kategori Sütunları (tvOS rafları): simge, raf boşluğu. */
    val RowIcon: Dp = 104.dp
    val RowGap: Dp = 28.dp
    /** Tasarım seçici satırı (≥64dp) ve seçici genişliği. */
    val PickerRowHeight: Dp = TouchTarget
    val PickerWidth: Dp = 460.dp
}

/**
 * Medya web ekranları (YouTube / YT Music) ve uygulama içi tarayıcı: ince üst çubuk + tam alan WebView.
 * Yazı kademeleri: [TitleText] (segment/adres), [LabelText] (durum), [MinLabelSize].
 */
object WebPageTokens {
    /** Üst çubuk yüksekliği = dokunma hedefi (eldivenli parmak); düğme yüzeyleri [ButtonSize]. */
    val BarHeight: Dp = TouchTarget
    val ButtonSize: Dp = TouchTarget
    val BarGap: Dp = 12.dp
    /** WebView kartının köşesi (tam ekranda 0). */
    val PageCorner: Dp = 28.dp
    /** Tam ekrandan çıkış düğmesi: köşede yüzen cam daire; dokunulmadan [ExitIdleAlpha]'ya söner. */
    val ExitButton: Dp = TouchTarget
    val ExitMargin: Dp = 24.dp
    const val ExitIdleAlpha = 0.55f
    const val ExitIdleMs = 3_000L
    /** Adres çubuğu en büyük genişliği (tarayıcı). */
    val AddressMaxWidth: Dp = 880.dp
    val TitleText: TextUnit = 17.sp
    val LabelText: TextUnit = 15.sp
}

/**
 * Uygulama içi tarayıcı (iOS Safari dili): sekme ızgarası, ⋯ menüsü, İndirilenler, sayfada bul, bildirim kapsülleri.
 * Yazı kademeleri (en fazla 3): [HeadlineText] başlık, [WebPageTokens.TitleText] satır/kart, [MinLabelSize] ikincil.
 */
object WebBrowserTokens {
    /** Izgara/sayfa kenarı (≥32dp) ve kartlar arası boşluk. */
    val ScreenEdge: Dp = 32.dp
    val GridGap: Dp = 24.dp
    /** Sekme kartı: en küçük genişlik, yükseklik, sürekli köşe; seçili kartın mavi halkası. */
    val TabCardMinWidth: Dp = 300.dp
    val TabCardHeight: Dp = 208.dp
    val TabCardCorner: Dp = 28.dp
    val SelectedRing: Dp = 3.dp
    /** Kartın ortasındaki alan adı monogramı. */
    val Monogram: Dp = 72.dp
    /** Sekme sayısı düğmesindeki çerçeveli kare (Safari). */
    val CountBox: Dp = 30.dp
    /** Katman (sekmeler / indirilenler) köşesi; ⋯ menüsü genişliği ve en büyük yüksekliği. */
    val SheetCorner: Dp = 36.dp
    val MenuWidth: Dp = 440.dp
    val MenuMaxHeight: Dp = 600.dp
    val MenuRowHeight: Dp = TouchTarget
    /** Bildirim kapsülü (indirme başladı / APK uyarısı) ve Google oturum kartı en büyük genişliği. */
    val NoticeMaxWidth: Dp = 760.dp
    const val NoticeMs = 4_000L
    const val ApkNoticeMs = 8_000L
    /** Liste en büyük genişliği (İndirilenler). */
    val ListMaxWidth: Dp = 980.dp
    val HeadlineText: TextUnit = 22.sp
}

/**
 * Kokpit içerik yuvaları (sol kart / sağ büyük alan) ve yuva seçici sayfası.
 * Yazı kademeleri: [HeadlineText] sayfa başlığı, [TitleText] seçenek/kart başlığı, [MinLabelSize] açıklama.
 */
object CockpitSlotTokens {
    /** Seçici sayfası: en büyük genişlik, köşe, kenar boşluğu. */
    val SheetMaxWidth: Dp = 1120.dp
    val SheetCorner: Dp = 36.dp
    val SheetPadding: Dp = 32.dp
    /** Seçenek kutucuğu (IconTile + ad), ≥64dp dokunma. */
    val OptionHeight: Dp = 88.dp
    val OptionMinWidth: Dp = 220.dp
    val OptionIcon: Dp = 48.dp
    val OptionGap: Dp = 16.dp
    /** Uygulama ızgarası hücresi ve simgesi. */
    val AppCell: Dp = 132.dp
    val AppIcon: Dp = 72.dp
    /** Kısayol kartındaki (yüklü uygulama / yer tutucu) büyük simge. */
    val CardIcon: Dp = 88.dp
    /** Basılı tutunca seçici açılır (ms). */
    const val LongPressMs = 550L
    val HeadlineText: TextUnit = 22.sp
    val TitleText: TextUnit = 17.sp
}

/** Dock'taki "Hızlı bellek temizliği" düğmesi ve sonucunu gösteren kapsül. */
object QuickCleanTokens {
    /** Sonuç kapsülünün ekranda kalma süresi. */
    const val PillMs = 2_600L
    val PillHeight: Dp = 48.dp
    val PillGap: Dp = 12.dp
    val PillText: TextUnit = 16.sp
    val Glyph: Dp = 28.dp
}

/**
 * "Kilitler kapalı" rozeti: içerik alanının sağ üst köşesinde, kart köşesinin kavsine oturan küçük turuncu kapsül
 * (üst ortadaki segment / bölünmüş ekran noktalarını örtmez).
 */
object TopBadgeTokens {
    val Height: Dp = 28.dp
    val Inset: Dp = 8.dp
    val Text: TextUnit = MinLabelSize
}

/**
 * Bölünmüş ekran (iPadOS Split View dili): bölme başlığı, ayırıcı tutamağı, seçici ve odak halkası.
 * Ekranlara sabit serpiştirilmez; `SplitScreenKit.kt` ve uygulama kökü buradan beslenir.
 */
object SplitTokens {
    /** Ayırıcının dokunma bandı (bölmeler arası boşluk da budur). */
    val DividerTouch: Dp = 24.dp
    /** Görünür tutamak: 6×64dp kapsül (üst-alt düzende 64×6). */
    val HandleThickness: Dp = 6.dp
    val HandleLength: Dp = 64.dp
    /** Bölme başlığı: cam çubuk; seçici/kapat düğmeleri ≥56dp. */
    val HeaderHeight: Dp = SecondaryTouchTarget
    val HeaderGap: Dp = 8.dp
    val HeaderCorner: Dp = 28.dp
    /** Bölme köşesi (sürekli köşe) ve odak halkası (mavi = etkileşim; ince). */
    val PaneCorner: Dp = 28.dp
    val FocusRing: Dp = 2.dp
    const val FocusRingAlpha = 0.70f
    /** Seçici: kutucuk ızgarası (IconTile + etiket), en çok 3 sütun. */
    val PickerTile: Dp = 76.dp
    val PickerTileWidth: Dp = 168.dp
    val PickerIcon: Dp = 40.dp
    val PickerPadding: Dp = 16.dp
    val PickerCorner: Dp = 32.dp
    const val PickerColumns = 3
    /** Yazı kademeleri (en fazla 3): başlık, etiket, küçük büyük-harf. */
    val TitleText: TextUnit = 17.sp
    val LabelText: TextUnit = 15.sp
    val EyebrowText: TextUnit = MinLabelSize
    /** Yer tutucu kart başlığı (kartta: başlık + gövde + küçük büyük-harf = 3 boyut). */
    val HeadlineText: TextUnit = 22.sp
    /** Çoklu görev noktaları (tek ekranda üst ortada): nokta çapı ve dokunma alanı. */
    val DotSize: Dp = 6.dp
    val DotGap: Dp = 5.dp
    val QuickControlWidth: Dp = 96.dp
    val QuickControlHeight: Dp = 48.dp
    /** Basılıyken tutamak kalınlaşır ve maviye döner. */
    val HandleThicknessActive: Dp = 8.dp
}

/**
 * Dar bölme belirteçleri (bölünmüş ekranın yarısı ~640–960dp, dikey ekran ~720dp). İçerik genişliği [CompactWidth]'ın
 * altındaysa ekranlar kompakt düzene geçer: yan yana → üst üste, segment → menü kapsülü, kısa metrik çubuğu.
 * Ekranlara sabit serpiştirilmez; dar düzen kararları buradan beslenir.
 */
object PaneTokens {
    val CompactWidth: Dp = 1100.dp
    /** 1/3 bölme (~440dp): ikincil denetimler (kamera değiştir/döndür, ikincil metrikler) de gizlenir. */
    val NarrowWidth: Dp = 560.dp
    /** Dar bölmede yüzen bilgi kartı (ör. AR manevra kartı) en çok bu oranda genişler; kalan şerit kontrollerindir. */
    const val CardMaxFraction = 0.60f
    /** Bilgi kartının hiçbir zaman altına inmediği genişlik. */
    val CardMinWidth: Dp = 200.dp
    /** Karşı köşedeki menü kapsülü için ayrılan genişlik (simge + en uzun etiket "3D Harita" + ok + iç boşluk ≈ 176dp). */
    val MenuButtonReserve: Dp = 184.dp
    /** Açılır menü (iOS bağlam menüsü): satır yüksekliği (≥56dp), en küçük genişlik, köşe, düğmeye uzaklık. */
    val MenuRowHeight: Dp = SecondaryTouchTarget
    val MenuMinWidth: Dp = 208.dp
    val MenuCorner: Dp = 28.dp
    val MenuGap: Dp = 8.dp
    /**
     * Üst orta boş bölge: tek ekranda çoklu görev noktaları ([SplitTokens.QuickControlWidth] × 48dp, içeriğin üst kenarına
     * biner) ve "Kilitler kapalı" rozeti burada durur. Köşe kartları bu genişliğe girmez; üst ortadaki bildirimler
     * [TopCenterTop] kadar aşağıdan başlar.
     */
    val TopCenterClearance: Dp = SplitTokens.QuickControlWidth + 16.dp
    val TopCenterTop: Dp = 48.dp
    /**
     * Dar medya düzeni: iki satırlı denetim kartının yüksekliği (8 + 72 satır + 9 ayraç + 64 satır + 8 ≈ 161dp) ve
     * listenin video altında satır içi gösterilmesi için gereken en az yükseklik (arama + çipler + ~2 satır); azsa liste
     * "Kanallar" alt sayfasına iner.
     */
    val CompactControlsHeight: Dp = 164.dp
    val InlineListMinHeight: Dp = 320.dp
    /** Yatay kaydırılan çip satırının kenar solması. */
    val FadeEdge: Dp = 32.dp
    /** Dar bölmede yer tutucu kart başlığı: tercih edilen ve en küçük boyut (≥ [MinLabelSize]). */
    val PlaceholderTitle: TextUnit = 18.sp
    val PlaceholderTitleMin: TextUnit = MinLabelSize
}

/** "Geliştiriciye Yaz" sohbeti (iMessage dili): balon, meta, yazma alanı ölçüleri. */
object ChatTokens {
    /** Balon köşesi; gönderen tarafındaki alt köşe [BubbleTailCorner] ile "kuyruk" hissi verir. */
    val BubbleCorner: Dp = 22.dp
    val BubbleTailCorner: Dp = 6.dp
    val BubblePadH: Dp = 18.dp
    val BubblePadV: Dp = 12.dp
    /** Balon en çok liste genişliğinin bu oranı ve [BubbleMaxWidth] kadar olur (1920 yatayda satır uzamaz). */
    const val BubbleMaxFraction: Float = 0.72f
    val BubbleMaxWidth: Dp = 760.dp
    /** Aynı göndericinin ardışık balonları arası / gönderici değişince. */
    val GroupGap: Dp = 4.dp
    val SenderGap: Dp = 16.dp
    /** Gövde ve meta yazı boyutları (ekranda en çok 3 boyut: başlık + bunlar). */
    val BodyText: TextUnit = 17.sp
    val MetaText: TextUnit = MinLabelSize
    /** Yazma alanı ve düğmeleri (eldivenli parmak). */
    val ComposerHeight: Dp = TouchTarget
    val ComposerCorner: Dp = 32.dp
    /** Ekran eki küçük resmi. */
    val ThumbWidth: Dp = 100.dp
    val ThumbHeight: Dp = SecondaryTouchTarget
    val ThumbCorner: Dp = 12.dp
    /** Ardışık mesajlarda zaman damgası en az bu aralıkla tekrar gösterilir. */
    const val MetaGapMs: Long = 5 * 60_000L
}

/**
 * Duvar kâğıtları (assets/wallpapers, `tools/wallpapers/generate.py`): okunurluk perdesi, Kokpit panel saydamlığı,
 * Uygulama Arşivi bulanıklığı ve seçici ölçüleri. Perde paletin zemin renginden yapılır (gece siyah, gündüz açık gri);
 * duvar kâğıdı arayüzle aynı tonda değilse (ör. gündüz arayüzünde koyu duvar kâğıdı) perde koyulaşır ki yazı kontrastı
 * korunsun. Sürüşte ek karartma: en önemli bilgi öne çıkar, zemin geri çekilir.
 */
object WallpaperTokens {
    /** Seçici küçük resmi (16:9) ve aralıkları. */
    val ThumbWidth: Dp = 200.dp
    val ThumbCorner: Dp = 24.dp
    val ThumbGap: Dp = 16.dp
    val ThumbLabelGap: Dp = 8.dp
    /** Seçili küçük resmin mavi halkası (etkileşim rengi) ve onay işareti. */
    val SelectedRing: Dp = 3.dp
    val CheckSize: Dp = 28.dp
    /** Küçük resim adı (alt sınır 14sp). */
    val LabelText: TextUnit = MinLabelSize
    /** Basılıyken küçülme (yay ile). */
    const val PressedScale = Motion.PressedScale
    /**
     * Duvar kâğıdı üstündeki kart / panel dolgusu (ana ekran kartları, Kokpit sol panel ve dock):
     * Park'ta duvar kâğıdı hafifçe sızar (cam hissi), sürüşte neredeyse opak. Bkz. [overWallpaper].
     */
    const val PanelAlpha = 0.84f
    const val PanelAlphaDrive = 0.94f
    /** Uygulama Arşivi bulanık zemini: küçük bitmap genişliği (px) ve kutu bulanıklığı yarıçapı (px, 3 geçiş ≈ Gauss). */
    const val BlurWidthPx = 256
    const val BlurRadiusPx = 9
    /** API 31+: bulanık bitmap üstüne ek yumuşatma ([staticBlur]); yalnız bu statik zeminde. */
    val LibrarySmoothBlur: Dp = 6.dp

    /** Duvar kâğıdı teması: kart/cam renk tonu en çok bu oranda karışır (anlam renkleri ve okunurluk korunur). */
    const val ThemeTintMax = 0.22f
    /** Tema kontrast ayarı aralığı (ikincil yazı saydamlığına eklenir). */
    const val ThemeContrastMin = -0.10f
    const val ThemeContrastMax = 0.20f
    /** Tema ince ayraç saydamlığı aralığı (`hairline`). */
    const val ThemeHairlineMin = 0.06f
    const val ThemeHairlineMax = 0.20f
    /** Gündüz temalarında kart ve cam en az bu kadar opak (güneşte okunurluk). */
    const val ThemeLightCardMinAlpha = 0.94f
    const val ThemeLightGlassMinAlpha = 0.86f
    /** Sürüşte yazı / kart kontrastı alt sınırı (WCAG AAA); bkz. [ThemeContrast]. */
    const val DriveTextContrast = 7f

    /** Duvar kâğıdının üstündeki okunurluk perdesi. */
    fun scrim(p: ApplePalette, wallpaperDark: Boolean, surface: WallpaperSurface, drive: Boolean): Color {
        val base = when (surface) {
            WallpaperSurface.Home -> if (p.dark) 0.30f else 0.22f
            WallpaperSurface.Cockpit -> if (p.dark) 0.40f else 0.30f
            WallpaperSurface.Library -> if (p.dark) 0.50f else 0.42f
        }
        val mismatch = if (wallpaperDark != p.dark) 0.36f else 0f
        val driveExtra = if (drive) 0.18f else 0f
        return p.background.copy(alpha = (base + mismatch + driveExtra).coerceAtMost(0.88f))
    }
}

/**
 * Tuş stili seçicisi ("Tuş stili", Ana ekranı düzenle) ve ana ekran medya alanı (Müzik / telefon yansıtma) ölçüleri.
 * Stillerin kendi dolgu/kenar/parlama belirteçleri `ButtonStyles.kt` → [buttonTokens].
 */
object ButtonStyleUiTokens {
    /** Seçici kartı (16:10 örnek tuş kümesi) ve aralıkları — duvar kâğıdı seçicisiyle aynı ritim. */
    val CardWidth: Dp = 208.dp
    val CardHeight: Dp = 130.dp
    val CardCorner: Dp = 24.dp
    val CardGap: Dp = 16.dp
    val LabelGap: Dp = 8.dp
    /** Örnek kümedeki minyatür tuşlar (dokunma hedefi değil; tüm kart dokunulur). */
    val SampleSmall: Dp = 38.dp
    val SampleLarge: Dp = 48.dp
    val SampleSegmentHeight: Dp = 30.dp
    /** Seçili kartın mavi halkası (etkileşim rengi). */
    val SelectedRing: Dp = 3.dp
    val LabelText: TextUnit = MinLabelSize
}

/** Yüzen "Şimdi Çalınıyor" şeridi (Kokpit, widget 2×1): kapak üst sınırı ve tam kontrol için en az genişlik. */
object NowPlayingTokens {
    val StripArtMax: Dp = 72.dp
    /** Bunun altında yalnız Oynat düğmesi kalır, "Erişim ver" kapsülü gizlenir (karta dokununca Medya açılır). */
    val StripFullMinWidth: Dp = 520.dp
}

/** Ana ekran medya alanı → telefon yansıtma kartı (CarPlay / Android Auto / DiPlay). */
object PhoneSlotTokens {
    /** Dikey liste satırı (≥64dp, eldivenli parmak) ve yatay kompakt kutu en küçük yüksekliği. */
    val RowHeight: Dp = 76.dp
    val CompactTileMinHeight: Dp = TouchTarget
    /** Bu yüksekliğin altında kart yatay kompakt düzene geçer (Stüdyo widget şeridi). */
    val CompactBelow: Dp = 220.dp
    /** Simge kutusu (glif) boyutları. */
    val Glyph: Dp = 44.dp
    val GlyphCompact: Dp = 32.dp
    val HeroGlyph: Dp = 88.dp
    /** Yazı kademeleri (en çok 3): başlık, satır adı, durum/eyebrow. */
    val TitleText: TextUnit = 22.sp
    val RowText: TextUnit = 17.sp
    val MetaText: TextUnit = MinLabelSize
    /** Uzun basma menüsü. */
    val MenuWidth: Dp = 300.dp
    val MenuCorner: Dp = 28.dp
    val MenuRowHeight: Dp = SecondaryTouchTarget
    /** Paket/USB durumunun yeniden okunma aralıkları (ms). */
    const val InstalledPollMs: Long = 15_000
    const val UsbPollMs: Long = 3_000
}

/**
 * Araç kontrol çubuğu (BYD alt çubuğunun yerine, uygulamanın dilinde) ve düzenleyicisi. Yerleşim sayıları saf modelde
 * ([CarBarLayout], [CarBarStyle]); burada yalnız görsel belirteçler. Çubuk dock gibi gece/gündüz hep katmanlı koyudur
 * (aracın çerçevesiyle bütünleşir); düzenleyici sayfası uygulamanın gece/gündüz paletini izler.
 */
object CarBarTokens {
    /** Çubuk zemini: üstte SurfaceCard, altta BackgroundPrimary (dock'tan bir katman koyu → dock üstünde "yüzer"). */
    val SurfaceTop: Color = CarTokens.SurfaceCard
    val SurfaceBottom: Color = CarTokens.BackgroundPrimary
    /** Üst kenardaki 1dp ince ayraç ve gruplar arası dikey ayraç (Cam Şerit). */
    val Hairline: Color = CarTokens.BorderSubtle
    const val SeparatorHeightFraction = 0.46f
    /** Öğe yüzeyi ve adacık köşeleri (sürekli köşe; adacık 28dp). */
    val ItemCorner: Dp = 16.dp
    val IslandCorner: Dp = 28.dp
    /** Dolu tuş yüzeyinin en büyük yüksekliği (dokunma hedefi yine tüm çubuk yüksekliği). */
    val FilledMaxHeight: Dp = 56.dp
    val GhostInset: Dp = 4.dp
    val FilledInsetH: Dp = 4.dp
    /** Yazı kademeleri (en çok 3): sıcaklık değeri, yalnız-yazı etiketi, eyebrow. */
    val TempText: TextUnit = 22.sp
    val LabelText: TextUnit = 16.sp
    val EyebrowText: TextUnit = MinLabelSize
    /** Klima öğesinde değer yoksa gösterilen simge. */
    val TempGlyph: Dp = 26.dp

    /** Düzenleyici sayfası. */
    val SheetCorner: Dp = 36.dp
    val SheetMaxWidth: Dp = 1120.dp
    val SheetPadding: Dp = 32.dp
    val SheetGap: Dp = 24.dp
    val SheetTitle: TextUnit = 28.sp
    val SheetBody: TextUnit = 16.sp
    val PreviewCorner: Dp = 28.dp
    /** Tasarım seçici kartı: grubun minyatür canlı önizlemesi. */
    val StyleCardWidth: Dp = 248.dp
    val StyleCardHeight: Dp = 88.dp
    val StyleCardCorner: Dp = 20.dp
    val StyleCardGap: Dp = 16.dp
    const val StylePreviewScale = 0.62f
    val SelectedRing: Dp = 3.dp

    fun sheetBackground(p: ApplePalette): Color = if (p.dark) CarTokens.SurfaceCard else p.background
}

/**
 * Widget ana ekranı (feature:launcher/widgets): ızgara, widget kartı, üst şerit, alt çubuk, düzenleme modu ve sayfalar.
 * Yazı kademeleri widget başına en çok 3: dev değer ([valueSize]) · küçük büyük-harf etiket · ikincil metin.
 */
object WidgetTokens {
    /** Izgara aralığı ve kart köşeleri (tek satırlık widget 28dp, iki satırlık 36dp; sürekli köşe). */
    val Gap: Dp = 16.dp
    val Corner: Dp = 28.dp
    val CornerLarge: Dp = 36.dp
    val Padding: Dp = 16.dp
    val PaddingLarge: Dp = 24.dp
    /** Dikeyde hücre yüksekliği / genişliği. */
    const val PortraitCellAspect = 0.9f
    /** Yazı kademeleri. */
    val EyebrowText: TextUnit = MinLabelSize
    val BodyText: TextUnit = 16.sp
    fun valueSize(w: Int, h: Int): TextUnit = when {
        h >= 2 && w >= 4 -> 88.sp
        h >= 2 -> 64.sp
        w >= 2 -> 44.sp
        else -> 34.sp
    }
    /** Değer bir sözcükse (ör. "İzliyor", "Nereye?") [valueSize] yerine bu kullanılır (tek kademe; taşmaz). */
    fun titleSize(w: Int, h: Int): TextUnit = when {
        h >= 2 -> 40.sp
        w >= 2 -> 30.sp
        else -> 24.sp
    }
    /** Üst şerit: tek satır, dokunma hedefi yüksekliğinde. */
    val StripHeight: Dp = TouchTarget
    val StripText: TextUnit = 17.sp
    val StripGap: Dp = 24.dp
    val StripGlyph: Dp = 20.dp
    /** Alt çubuk (kullanıcının kısayolları): yüzen cam kapsül, her öğe ≥64dp. */
    val BarItem: Dp = TouchTarget
    val BarIcon: Dp = 44.dp
    val BarCorner: Dp = 32.dp
    val BarPadding: Dp = 8.dp
    /** Düzenleme modu: iOS sallanması (sürüşte kapalı), "–" rozeti ve köşe boyutlandırma tutamağı. */
    const val JiggleDegrees = 1.1f
    const val JiggleMs = 260
    val RemoveBadge: Dp = 32.dp
    val ResizeHandle: Dp = 28.dp
    const val DragScale = 1.04f
    /** Galeri / ayarlar sayfası ve son kullanılanlar paneli. */
    val SheetMaxWidth: Dp = 1120.dp
    val SheetCorner: Dp = 36.dp
    val SheetPadding: Dp = 32.dp
    val GalleryTileWidth: Dp = 232.dp
    val GalleryTileHeight: Dp = 120.dp
    val RecentIcon: Dp = 64.dp
    val RecentCell: Dp = 112.dp
}
