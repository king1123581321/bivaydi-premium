package com.bivaydi.premium.feature.navigation.vision

/**
 * Cihaz üstü YZ motorunun saf (Android'siz) durum modelleri. [LocalAiEngine] bunları üretir,
 * [VisionStatusChip] gösterir; birim testleri doğrudan bunları kullanır.
 */

/** Hızlandırıcı zinciri: NNAPI → GPU → CPU (XNNPACK). Sıra, [CHAIN] ile aynıdır. */
enum class Accelerator(val label: String) {
    NNAPI("NNAPI"),
    GPU("GPU"),
    CPU("CPU");

    /** Bir alt seviye; CPU'nun altı yoktur. */
    fun lower(): Accelerator? = when (this) {
        NNAPI -> GPU
        GPU -> CPU
        CPU -> null
    }

    companion object {
        val CHAIN: List<Accelerator> = listOf(NNAPI, GPU, CPU)
        fun parse(s: String?): Accelerator? = entries.firstOrNull { it.name == s }
    }
}

/** `PowerManager.THERMAL_STATUS_*` (0..6) karşılığı. */
enum class ThermalLevel {
    NONE, LIGHT, MODERATE, SEVERE, CRITICAL, EMERGENCY, SHUTDOWN;

    companion object {
        fun fromPowerManager(status: Int): ThermalLevel = when {
            status <= 0 -> NONE
            status >= SHUTDOWN.ordinal -> SHUTDOWN
            else -> entries[status]
        }
    }
}

/** `ComponentCallbacks2.onTrimMemory` düzeyine karşı yapılacak iş. */
enum class TrimAction {
    /** Hiçbir şey. */
    NONE,
    /** Uygulama arka planda/görünmez: yorumlayıcıyı kapat (sonraki karede yeniden açılır), duraklatma yok. */
    RELEASE,
    /** Bellek az: yorumlayıcıyı kapat ve bir süre duraklat. */
    PAUSE_AND_RELEASE;

    companion object {
        // ComponentCallbacks2 sabitleri (API 34'te kullanımdan kalktı; değerler sabit).
        // RUNNING_MODERATE = 5 → NONE, RUNNING_LOW = 10 / RUNNING_CRITICAL = 15 → PAUSE_AND_RELEASE
        private const val RUNNING_LOW = 10
        private const val UI_HIDDEN = 20
        private const val BACKGROUND = 40

        fun forTrimLevel(level: Int): TrimAction = when {
            level >= BACKGROUND -> PAUSE_AND_RELEASE
            level >= UI_HIDDEN -> RELEASE
            level >= RUNNING_LOW -> PAUSE_AND_RELEASE
            else -> NONE
        }
    }
}

enum class AiPhase {
    /** Kaynak yok / boşta: yorumlayıcı kapalı. */
    IDLE,
    /** Model indiriliyor ya da yok. */
    WAITING_MODEL,
    /** Yorumlayıcı açılıyor / hızlandırıcı deneniyor. */
    STARTING,
    RUNNING,
    PAUSED_THERMAL,
    PAUSED_MEMORY,
    /** Hata sonrası bekleme (geri çekilme) ve yeniden oluşturma. */
    RECOVERING,
    /** Bu oturumda kalıcı olarak kapalı (art arda hata). Arayüz çalışmaya devam eder. */
    DISABLED,
}

data class AiStatus(
    val phase: AiPhase = AiPhase.IDLE,
    val accelerator: Accelerator? = null,
    /** Etkin kare/sn tavanı (0 = duraklatıldı). */
    val fpsCap: Int = 0,
    val thermal: ThermalLevel = ThermalLevel.NONE,
    /** Isı nedeniyle normal hızın altında mı. */
    val thermalLimited: Boolean = false,
    val lastInferenceMs: Long = 0L,
    val consecutiveFailures: Int = 0,
    /** DISABLED iken planlı otomatik yeniden deneme zamanı (elapsedRealtime); 0 = yok. */
    val retryAtMs: Long = 0L,
    /** Son hata nedeni (tanılama sayfası; çipte gösterilmez). */
    val lastError: String? = null,
    /** Kurtarma modu: yalnız CPU ile çalışıyor. */
    val cpuOnly: Boolean = false,
)

/** Durum çipi metni (saf; birim test edilir). */
object AiStatusText {
    /** [nowMs]: elapsedRealtime; > 0 verilirse devre dışıyken kalan yeniden deneme süresi eklenir. */
    fun chip(model: ModelState, result: VisionResult, cameraLive: Boolean, status: AiStatus?, nowMs: Long = 0L): String = when (model) {
        is ModelState.Downloading -> if (model.progress >= 0) "AI: model indiriliyor %${model.progress}" else "AI: model indiriliyor…"
        ModelState.Missing, is ModelState.Failed -> "AI: kapalı (model yok)"
        is ModelState.Ready -> readyText(result, cameraLive, status, nowMs)
    }

    /**
     * Çipin altındaki tek satır: gerçek hata nedeni + yığın özeti (sürücü ekran fotoğrafıyla iletebilsin).
     * Yalnız sorun varken (devre dışı / yeniden başlatılıyor / model indirilemedi); aksi hâlde null.
     */
    fun reasonLine(model: ModelState, status: AiStatus?, maxLen: Int = 160): String? {
        val reason = when {
            model is ModelState.Failed -> model.message
            model !is ModelState.Ready -> null
            status == null -> null
            status.phase == AiPhase.DISABLED || status.phase == AiPhase.RECOVERING -> status.lastError ?: "neden kaydedilmedi"
            else -> null
        } ?: return null
        val line = "Neden: " + reason.replace('\n', ' ').trim()
        return if (line.length <= maxLen) line else line.take(maxLen - 1) + "…"
    }

    /** Devre dışıyken kalan süre: "2 dk sonra yeniden" (yukarı yuvarlanır); plan yoksa null. */
    fun retryText(s: AiStatus?, nowMs: Long): String? {
        if (s == null || s.phase != AiPhase.DISABLED || s.retryAtMs <= 0L || nowMs <= 0L) return null
        val left = s.retryAtMs - nowMs
        if (left <= 0L) return "yeniden deneniyor…"
        val mins = (left + 59_999) / 60_000
        return "$mins dk sonra yeniden"
    }

    private fun readyText(result: VisionResult, cameraLive: Boolean, s: AiStatus?, nowMs: Long): String {
        if (s?.phase == AiPhase.DISABLED) return "AI: devre dışı (hata)" + (retryText(s, nowMs)?.let { " · $it" } ?: "")
        if (!cameraLive) return "AI: beklemede (kamera yok)"
        return when (s?.phase) {
            AiPhase.PAUSED_THERMAL -> "AI: ısı koruması · duraklatıldı"
            AiPhase.PAUSED_MEMORY -> "AI: bellek az · duraklatıldı"
            AiPhase.RECOVERING -> "AI: yeniden başlatılıyor…"
            else -> when {
                !result.running -> "AI: başlatılıyor…"
                s != null && s.thermalLimited -> "AI: ısı koruması ${s.fpsCap} fps · ${result.detections.size} araç"
                else -> buildString {
                    append("AI: ${result.detections.size} araç · ${result.inferenceMs} ms")
                    s?.accelerator?.let { if (it != Accelerator.CPU) append(" · ${it.label}") }
                }
            }
        }
    }
}
