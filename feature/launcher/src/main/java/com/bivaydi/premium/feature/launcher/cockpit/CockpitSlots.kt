package com.bivaydi.premium.feature.launcher.cockpit

/**
 * Kokpit içerik yuvaları — saf mantık (birim testli). İki yuva: sol kart (varsayılan Sürüş durumu) ve sağdaki büyük alan
 * (varsayılan Harita). Her yuvaya yerleşik bir içerik ya da yüklü bir uygulamanın kısayol kartı konabilir.
 * Kalıcı biçim: [Kind.id] ya da "app:<paket>" (AppSettings.cockpitLeftSlot / cockpitRightSlot).
 */
enum class CockpitSlotPosition { LEFT, RIGHT }

data class CockpitSlot(val kind: Kind, val packageName: String? = null) {
    enum class Kind(val id: String) {
        MAP("map"), DRIVE("drive"), DIPLAY("diplay"), IPTV("iptv"), BROWSER("browser"),
        MEDIA("media"), SCENE("scene"), CAMERA("camera"), APP("app"),
    }

    fun encode(): String = if (kind == Kind.APP) "app:${packageName.orEmpty()}" else kind.id

    /**
     * Tek örnekli içerik: aynı anda iki yuvada olamaz (paylaşılan TV oynatıcısı, tek kamera sahibi, DiPlay çözücüsü, tarayıcı
     * yuvası). Harita, Sürüş durumu, medya, sürüş sahnesi ve uygulama kartı iki yuvada da olabilir.
     */
    val exclusive: Boolean get() = kind == Kind.IPTV || kind == Kind.CAMERA || kind == Kind.DIPLAY || kind == Kind.BROWSER

    companion object {
        val MAP = CockpitSlot(Kind.MAP)
        val DRIVE = CockpitSlot(Kind.DRIVE)
        val DIPLAY = CockpitSlot(Kind.DIPLAY)
        val IPTV = CockpitSlot(Kind.IPTV)
        val BROWSER = CockpitSlot(Kind.BROWSER)
        val MEDIA = CockpitSlot(Kind.MEDIA)
        val SCENE = CockpitSlot(Kind.SCENE)
        val CAMERA = CockpitSlot(Kind.CAMERA)

        fun app(packageName: String) = CockpitSlot(Kind.APP, packageName)

        fun default(position: CockpitSlotPosition): CockpitSlot =
            if (position == CockpitSlotPosition.LEFT) DRIVE else MAP

        private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

        /** Bilinmeyen / bozuk değer → o yuvanın varsayılanı. */
        fun parse(raw: String?, position: CockpitSlotPosition): CockpitSlot {
            val v = raw?.trim().orEmpty()
            if (v.startsWith("app:")) {
                val pkg = v.removePrefix("app:")
                return if (PACKAGE.matches(pkg)) app(pkg) else default(position)
            }
            return Kind.entries.firstOrNull { it.id == v && it != Kind.APP }?.let { CockpitSlot(it) } ?: default(position)
        }

        /** Seçicideki yerleşik seçenekler (sıra = ekrandaki sıra). */
        val builtIns: List<CockpitSlot> = listOf(MAP, DRIVE, DIPLAY, IPTV, BROWSER, MEDIA, SCENE, CAMERA)
    }
}

object CockpitSlots {
    /**
     * [position] yuvasına [choice] konur. Tek örnekli içerik öbür yuvadaysa iki yuva yer değiştirir (iOS'taki gibi: içerik
     * kaybolmaz, ikisi aynı anda açılmaz). Dönüş: (sol, sağ).
     */
    fun assign(
        left: CockpitSlot,
        right: CockpitSlot,
        position: CockpitSlotPosition,
        choice: CockpitSlot,
    ): Pair<CockpitSlot, CockpitSlot> {
        val other = if (position == CockpitSlotPosition.LEFT) right else left
        val current = if (position == CockpitSlotPosition.LEFT) left else right
        val newOther = if (choice.exclusive && other == choice) current else other
        return if (position == CockpitSlotPosition.LEFT) choice to newOther else newOther to choice
    }

    /** Yuvanın kısa adı (seçici başlığı ve erişilebilirlik). */
    fun title(slot: CockpitSlot, appLabel: String? = null): String = when (slot.kind) {
        CockpitSlot.Kind.MAP -> "Harita"
        CockpitSlot.Kind.DRIVE -> "Sürüş durumu"
        CockpitSlot.Kind.DIPLAY -> "CarPlay (DiPlay)"
        CockpitSlot.Kind.IPTV -> "TV"
        CockpitSlot.Kind.BROWSER -> "Tarayıcı"
        CockpitSlot.Kind.MEDIA -> "Şimdi Çalınıyor"
        CockpitSlot.Kind.SCENE -> "Sürüş sahnesi"
        CockpitSlot.Kind.CAMERA -> "Kamera"
        CockpitSlot.Kind.APP -> appLabel ?: slot.packageName.orEmpty()
    }

    /** Sağ büyük alanda yüzen medya şeridi yalnız harita/sürüş görünümlerinde (etkileşimli içeriğin üstüne binmez). */
    fun showsMediaStrip(right: CockpitSlot): Boolean =
        right.kind == CockpitSlot.Kind.MAP || right.kind == CockpitSlot.Kind.DRIVE || right.kind == CockpitSlot.Kind.SCENE
}

/** Yuva seçicisini dışarıdan açma isteği (kısayol / ekran görüntüsü testleri). Kokpit açıkken okunur ve temizlenir. */
object CockpitSlotRequests {
    private val _pending = kotlinx.coroutines.flow.MutableStateFlow<CockpitSlotPosition?>(null)
    val pending: kotlinx.coroutines.flow.StateFlow<CockpitSlotPosition?> = _pending

    fun pick(position: CockpitSlotPosition) { _pending.value = position }
    fun consume() { _pending.value = null }
}
