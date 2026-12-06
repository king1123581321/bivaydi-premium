package com.bivaydi.premium.split

import com.bivaydi.premium.core.ui.SplitAxis
import com.bivaydi.premium.core.ui.SplitRatio

/*
 * Bölünmüş ekranın saf mantığı (Android/Compose bağımsız, birim testli):
 * kalıcı düzen ([SplitConfig]), anlık yönlendirme ([SplitSession] + [SplitRouting]) ve tek kamera hakemliği ([PaneCamera]).
 */

/** İlk bölme: yatayda sol, üst-alt düzende üst. */
enum class SplitPane {
    First, Second;

    val other: SplitPane get() = if (this == First) Second else First
}

/** Kalıcı düzen: son iki içerik, ekran yönüne göre oran ve diziliş. */
data class SplitConfig(
    val first: String = DEFAULT_FIRST,
    val second: String = DEFAULT_SECOND,
    val ratioLandscape: Float = SplitRatio.DEFAULT,
    val ratioPortrait: Float = SplitRatio.DEFAULT,
    /** Varsayılan: yatayda yan yana, dikeyde üst-alt (sahibi her yön için değiştirebilir). */
    val axisLandscape: SplitAxis = SplitAxis.SideBySide,
    val axisPortrait: SplitAxis = SplitAxis.Stacked,
) {
    fun ratio(landscape: Boolean): Float = if (landscape) ratioLandscape else ratioPortrait

    fun axis(landscape: Boolean): SplitAxis = if (landscape) axisLandscape else axisPortrait

    fun withRatio(landscape: Boolean, r: Float): SplitConfig =
        if (landscape) copy(ratioLandscape = SplitRatio.clamp(r)) else copy(ratioPortrait = SplitRatio.clamp(r))

    fun withAxis(landscape: Boolean, a: SplitAxis): SplitConfig =
        if (landscape) copy(axisLandscape = a) else copy(axisPortrait = a)

    fun encode(): String =
        listOf(VERSION, first, second, ratioLandscape, ratioPortrait, axisLandscape.name, axisPortrait.name).joinToString(SEP)

    companion object {
        const val DEFAULT_FIRST = "ar"
        const val DEFAULT_SECOND = "media"
        private const val VERSION = "v1"
        private const val SEP = ";"

        /** Bozuk / eski / boş kayıt → varsayılan; geçersiz içerik ve oranlar düzeltilir, iki bölme aynı olamaz. */
        fun decode(raw: String?): SplitConfig {
            val parts = raw?.split(SEP) ?: return SplitConfig()
            if (parts.size < 7 || parts[0] != VERSION) return SplitConfig()
            val first = parts[1].takeIf(SplitRouting::canPane) ?: DEFAULT_FIRST
            val second = parts[2].takeIf { SplitRouting.canPane(it) && it != first } ?: SplitRouting.fallbackOther(first)
            fun ratio(s: String) = s.toFloatOrNull()?.let(SplitRatio::clamp) ?: SplitRatio.DEFAULT
            fun axis(s: String, def: SplitAxis) = SplitAxis.entries.firstOrNull { it.name == s } ?: def
            return SplitConfig(
                first, second, ratio(parts[3]), ratio(parts[4]),
                axis(parts[5], SplitAxis.SideBySide), axis(parts[6], SplitAxis.Stacked),
            )
        }
    }
}

/**
 * Anlık bölünmüş ekran durumu. [focus] = dock'un vurguladığı ve dock dokunuşunun içeriğini değiştirdiği bölme.
 * [cameraPane] = paylaşılan tek kameranın sahibi bölme (ikisi de isterse); bkz. [PaneCamera].
 */
data class SplitSession(
    val active: Boolean = false,
    val first: String = SplitConfig.DEFAULT_FIRST,
    val second: String = SplitConfig.DEFAULT_SECOND,
    val focus: SplitPane = SplitPane.Second,
    val cameraPane: SplitPane? = null,
) {
    fun content(p: SplitPane): String = if (p == SplitPane.First) first else second

    val focused: String get() = content(focus)

    fun paneOf(id: String): SplitPane? = when (id) {
        first -> SplitPane.First
        second -> SplitPane.Second
        else -> null
    }

    internal fun withContent(p: SplitPane, id: String): SplitSession = if (p == SplitPane.First) copy(first = id) else copy(second = id)
}

object SplitRouting {
    /** Bölmeye konamayanlar: Ana ekran (Kokpit dahil, tam ekran), Uygulama Arşivi (genel katman), düzenleyici. */
    private val NOT_PANEABLE = setOf("home", "apps", "wallpaper")

    /** İkinci bölme için sıralı yedekler (son düzen kullanılamazsa). */
    val FALLBACKS = listOf("media", "navigation", "cluster", "vehicle", "carplay")

    fun canPane(id: String): Boolean = id.isNotBlank() && id !in NOT_PANEABLE

    fun fallbackOther(taken: String): String = FALLBACKS.first { it != taken }

    /**
     * Bölünmüş ekranı açar. [with] yoksa: tek ekrandaki içerik son düzende varsa düzen aynen geri gelir (odak öbür bölmede),
     * yoksa tek ekrandaki içerik ilk bölmede kalır, ikinci bölme son düzenden gelir. [with] varsa (dock'ta uzun basma
     * "Yan yana aç") o içerik ikinci bölmede açılır. Odak her zaman yeni gelen bölmededir (dock onu doldurur).
     */
    fun open(single: String, config: SplitConfig, with: String? = null): SplitSession {
        val w = with?.takeIf { canPane(it) }
        val s = if (w == null) {
            when {
                single == config.first -> SplitSession(true, config.first, config.second, SplitPane.Second)
                single == config.second -> SplitSession(true, config.first, config.second, SplitPane.First)
                !canPane(single) -> SplitSession(true, config.first, config.second, SplitPane.Second)
                else -> SplitSession(true, single, listOf(config.second, config.first).first { it != single }, SplitPane.Second)
            }
        } else {
            val first = if (canPane(single) && single != w) single
            else listOf(config.first, config.second).firstOrNull { it != w } ?: fallbackOther(w)
            SplitSession(true, first, w, SplitPane.Second)
        }
        return settle(s)
    }

    /**
     * Odaklı bölmede [id] aç (dock, sekme isteği, uygulama içi bağlantı). Öbür bölme zaten onu gösteriyorsa
     * kopya açılmaz, odak oraya geçer (iki AR / iki TV aynı kamerayı / oynatıcıyı paylaşamaz).
     */
    fun navigate(s: SplitSession, id: String): SplitSession {
        if (!s.active || !canPane(id)) return s
        if (s.content(s.focus.other) == id) return s.copy(focus = s.focus.other)
        return settle(s.withContent(s.focus, id))
    }

    /** Bölmenin kendi içinden gezinme (ör. Araç → Nöbetçi): önce o bölme odaklanır. */
    fun navigateFrom(s: SplitSession, pane: SplitPane, id: String): SplitSession = navigate(s.copy(focus = pane), id)

    /** Bölme başlığındaki seçici: öbür bölmenin içeriği seçilirse iki bölme yer değiştirir. */
    fun pick(s: SplitSession, pane: SplitPane, id: String): SplitSession {
        if (!s.active || !canPane(id)) return s
        if (s.content(pane) == id) return s.copy(focus = pane)
        if (s.content(pane.other) == id) {
            val swapped = swap(s)
            return swapped.copy(focus = pane)
        }
        return settle(s.withContent(pane, id).copy(focus = pane))
    }

    /** Yer değiştir: içerikler (ve onlarla birlikte odak ve kamera sahipliği) öbür bölmeye geçer. */
    fun swap(s: SplitSession): SplitSession =
        s.copy(first = s.second, second = s.first, focus = s.focus.other, cameraPane = s.cameraPane?.other)

    /** Bölmeyi kapatır: tek ekranda kalacak içerik (öbür bölme). */
    fun survivorOnClose(s: SplitSession, pane: SplitPane): String = s.content(pane.other)

    /** "Buraya al": kamerayı bu bölmeye devreder (öbür bölme sakin karta geçer). */
    fun takeCamera(s: SplitSession, pane: SplitPane): SplitSession =
        if (PaneCamera.wants(s.content(pane))) s.copy(cameraPane = pane, focus = pane) else s

    /** Kamera sahibini içeriklere göre düzeltir (her geçişten sonra). */
    fun settle(s: SplitSession): SplitSession = s.copy(cameraPane = PaneCamera.resolve(s.first, s.second, s.cameraPane))
}

/**
 * Tek kamera hakemliği: araçta aynı anda tek Camera2 oturumu (DashcamLoopController) açılabilir.
 * Kamerayı isteyen bölme içerikleri: AR Nav (3D harita kipinde de kamera ısınık kalır) ve Nöbetçi önizlemesi.
 * İkisi de isterse mevcut sahip ([current]) korunur — yoksa ilk bölme; diğeri "Kamera diğer bölmede" kartı gösterir.
 * Kör nokta balonu ve CarLink tek karesi bölmelerin dışında, kendi kurallarıyla (kamera meşgulse açılmaz) çalışır.
 */
object PaneCamera {
    val CAMERA_CONTENT: Set<String> = setOf("ar", "sentry")

    fun wants(id: String): Boolean = id in CAMERA_CONTENT

    fun resolve(first: String, second: String, current: SplitPane?): SplitPane? {
        val a = wants(first)
        val b = wants(second)
        return when {
            a && b -> current ?: SplitPane.First
            a -> SplitPane.First
            b -> SplitPane.Second
            else -> null
        }
    }

    /** Bu bölme kamerayı istiyor ama sahibi değil → bekleme kartı. */
    fun blocked(s: SplitSession, pane: SplitPane): Boolean =
        s.active && wants(s.content(pane)) && resolve(s.first, s.second, s.cameraPane) != pane
}
