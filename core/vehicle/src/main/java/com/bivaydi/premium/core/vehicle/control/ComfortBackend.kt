package com.bivaydi.premium.core.vehicle.control

/** Komut sonucu; günlüğe aynen yazılır. */
sealed interface ComfortResult {
    val ok: Boolean
    val kind: String
    val detail: String

    /**
     * Araç komutu kabul etti. [verified]: true = geri okumada hedef değer görüldü; false = araç değeri değiştirmedi;
     * null = geri okunamadı / hareket sürüyor.
     */
    data class Done(val verified: Boolean?, override val detail: String) : ComfortResult {
        override val ok: Boolean get() = verified != false
        override val kind: String get() = when (verified) { true -> "Doğrulandı"; false -> "Uygulanmadı"; null -> "Gönderildi" }
    }
    data class Denied(override val detail: String) : ComfortResult {
        override val ok: Boolean get() = false
        override val kind: String get() = "Reddedildi"
    }
    data class NoPermission(override val detail: String) : ComfortResult {
        override val ok: Boolean get() = false
        override val kind: String get() = "İzin yok"
    }
    data class Unsupported(override val detail: String) : ComfortResult {
        override val ok: Boolean get() = false
        override val kind: String get() = "Desteklenmiyor"
    }
    data class Failed(override val detail: String) : ComfortResult {
        override val ok: Boolean get() = false
        override val kind: String get() = "Hata"
    }
}

enum class SupportLevel(val label: String) {
    WRITABLE("Okunur + yazılır"),
    READ_ONLY("Yalnız okunur"),
    NO_PERMISSION("İzin yok"),
    UNSUPPORTED("Desteklenmiyor"),
}

data class FeatureSupport(
    val feature: ComfortFeature,
    val level: SupportLevel,
    val readable: Boolean,
    val detail: String,
)

/** Taranan her arka ucun tek satırlık özeti (tanılama: hangi yol neden seçildi / seçilmedi). */
data class ComfortBackendSummary(val name: String, val summary: String, val writable: Int, val selected: Boolean)

/** Arka uç tanılaması (Ayarlar → Araç konfor kontrolleri → Arka uç tanılama). */
data class ComfortDiagnostics(
    val backend: String,
    val summary: String,
    val features: List<FeatureSupport>,
    val probedAtMs: Long,
    /** Taranan tüm arka uçlar, öncelik sırasıyla (BYDAuto > CarProperty). */
    val backends: List<ComfortBackendSummary> = emptyList(),
) {
    fun level(f: ComfortFeature): SupportLevel = features.firstOrNull { it.feature == f }?.level ?: SupportLevel.UNSUPPORTED
    fun writable(f: ComfortFeature): Boolean = level(f) == SupportLevel.WRITABLE
    val anyWritable: Boolean get() = features.any { it.level == SupportLevel.WRITABLE }

    companion object {
        val NotProbed = ComfortDiagnostics("—", "Henüz taranmadı", emptyList(), 0L)
    }
}

/** Aracın bildirdiği güncel konfor durumu; okunamayan alan null (tahmin yok). */
data class ComfortReadState(
    val power: Boolean? = null,
    val setTempC: Float? = null,
    val tempRange: ClosedFloatingPointRange<Float>? = null,
    val cabinTempC: Float? = null,
    val ac: Boolean? = null,
    val fan: Int? = null,
    val fanRange: IntRange? = null,
    val defrostFront: Boolean? = null,
    val defrostRear: Boolean? = null,
    val seatHeat: Map<SeatPos, Int> = emptyMap(),
    val seatHeatRange: IntRange? = null,
    val seatVent: Map<SeatPos, Int> = emptyMap(),
    val seatVentRange: IntRange? = null,
    val locked: Boolean? = null,
    val interiorLight: Boolean? = null,
    val readAtMs: Long = 0L,
)

/** Konfor komutlarının OEM arayüzüne giden yolu. Ham CAN ya da sürüş dinamiği arka ucu YOKTUR. */
interface ComfortBackend {
    val name: String
    suspend fun probe(): ComfortDiagnostics
    suspend fun execute(cmd: ComfortCommand): ComfortResult
    suspend fun readState(): ComfortReadState
}

/**
 * Arka uç seçimi (saf, testli): öncelik sırasındaki ilk, en az bir özelliği yazılabilir arka uç. Yoksa null
 * (→ [UnsupportedComfortBackend]). Sıra: BYDAuto > CarProperty > desteklenmiyor.
 */
object ComfortBackendSelection {
    fun choose(diags: List<ComfortDiagnostics>): Int? = diags.indexOfFirst { it.anyWritable }.takeIf { it >= 0 }

    /** Seçilenin tanılamasına tüm arka uçların özetini ekler; hiçbiri yazılabilir değilse birleşik "desteklenmiyor". */
    fun combine(diags: List<ComfortDiagnostics>, nowMs: Long): ComfortDiagnostics {
        val idx = choose(diags)
        val summaries = diags.mapIndexed { i, d ->
            ComfortBackendSummary(d.backend, d.summary, d.features.count { it.level == SupportLevel.WRITABLE }, i == idx)
        }
        if (idx != null) return diags[idx].copy(backends = summaries)
        val first = diags.firstOrNull()
        // Hiçbiri yazılabilir değil: özellik satırları öncelikli ilk arka uçtan (ör. BYDAuto "izin yok" ayrıntısı).
        return ComfortDiagnostics(
            "Desteklenmiyor",
            diags.joinToString(" · ") { "${it.backend}: ${it.summary}" }.ifBlank { "Arka uç yok" },
            first?.features ?: emptyList(),
            first?.probedAtMs ?: nowMs,
            summaries,
        )
    }
}

/** Hiçbir gerçek yol yoksa: her şey "desteklenmiyor"; UI özellikleri gizler, eski davranış (BYD ekranı) sürer. */
class UnsupportedComfortBackend(private val reason: String = "Bu araçta konfor komutu için doğrulanmış bir OEM yolu bulunamadı") : ComfortBackend {
    override val name: String = "Desteklenmiyor"
    override suspend fun probe(): ComfortDiagnostics = ComfortDiagnostics(
        name, reason,
        ComfortFeature.entries.map { FeatureSupport(it, SupportLevel.UNSUPPORTED, false, reason) },
        System.currentTimeMillis(),
    )
    override suspend fun execute(cmd: ComfortCommand): ComfortResult = ComfortResult.Unsupported(reason)
    override suspend fun readState(): ComfortReadState = ComfortReadState()
}

/** Komut günlüğü kaydı. */
data class ComfortLogEntry(
    val timeMs: Long,
    val origin: ComfortOrigin,
    val command: String,
    val kind: String,
    val ok: Boolean,
    val detail: String,
)

/** Günlük: en yeni başta, en çok [MAX] kayıt; satır başına sekmeyle ayrılmış basit biçim (saf, testli). */
object ComfortLog {
    const val MAX = 200

    fun append(list: List<ComfortLogEntry>, e: ComfortLogEntry): List<ComfortLogEntry> = (listOf(e) + list).take(MAX)

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    fun encode(list: List<ComfortLogEntry>): String = list.joinToString("\n") { e ->
        listOf(e.timeMs.toString(), e.origin.name, clean(e.command), clean(e.kind), if (e.ok) "1" else "0", clean(e.detail)).joinToString("\t")
    }

    fun decode(s: String?): List<ComfortLogEntry> {
        if (s.isNullOrBlank()) return emptyList()
        return s.split('\n').mapNotNull { line ->
            val p = line.split('\t')
            if (p.size != 6) return@mapNotNull null
            val t = p[0].toLongOrNull() ?: return@mapNotNull null
            val o = ComfortOrigin.entries.firstOrNull { it.name == p[1] } ?: return@mapNotNull null
            ComfortLogEntry(t, o, p[2], p[3], p[4] == "1", p[5])
        }.take(MAX)
    }
}
