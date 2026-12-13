package com.bivaydi.premium.core.vehicle.dashcam

/*
 * Dashcam + Nöbetçi saf (Android'siz) veri modelleri. Birim testleri doğrudan bunları kullanır.
 * Hiçbiri araca yazmaz; yalnız bu uygulamanın kendi kayıtlarını ve olay günlüğünü tanımlar.
 */

/** Dashcam ne zaman kayıt yapsın. */
enum class RecordMode(val key: String, val label: String) {
    DRIVING("driving", "Sürüşte"),
    PARKED("parked", "Parkta"),
    ALWAYS("always", "Her zaman");

    companion object {
        fun fromKey(k: String?): RecordMode = entries.firstOrNull { it.key == k } ?: DRIVING
    }
}

/** Döngüsel klip uzunluğu (varsayılan 15 sn). Bölme dosya boyutuyla yapıldığı için süre ≈'dir. */
enum class ClipLength(val key: String, val seconds: Int, val label: String) {
    S15("15s", 15, "15 sn"),
    M1("1m", 60, "1 dk"),
    M5("5m", 300, "5 dk");

    companion object {
        fun fromKey(k: String?): ClipLength = entries.firstOrNull { it.key == k } ?: S15
    }
}

/** Nöbetçi etiketleri (cihaz üstü EfficientDet-Lite0 COCO sınıflarından toplanır). */
enum class SentryLabel(val key: String, val label: String) {
    PERSON("person", "Kişi"),
    ANIMAL("animal", "Hayvan"),
    VEHICLE("vehicle", "Araç");

    companion object {
        fun fromKey(k: String?): SentryLabel? = entries.firstOrNull { it.key == k }
    }
}

/** Olay türü (zaman çizelgesi). */
enum class DashEventKind(val key: String, val label: String) {
    SENTRY("sentry", "Nöbetçi"),
    HARD_BRAKE("brake", "Sert fren"),
    MANUAL("manual", "İşaretlendi"),
    IMPACT("impact", "Darbe");

    companion object {
        fun fromKey(k: String?): DashEventKind? = entries.firstOrNull { it.key == k }
    }
}

/** Normalize kutu (0..1, y aşağı). Görüntü YZ'sinden bağımsız tutulur (core modülü vision'a bağlı değil). */
data class NormBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun iou(o: NormBox): Float {
        val l = maxOf(left, o.left)
        val t = maxOf(top, o.top)
        val r = minOf(right, o.right)
        val b = minOf(bottom, o.bottom)
        val inter = (r - l).coerceAtLeast(0f) * (b - t).coerceAtLeast(0f)
        val union = area + o.area - inter
        return if (union <= 0f) 0f else inter / union
    }
}

/** Nöbetçi için tek tespit (etiket + güven + kutu). */
data class SentryDetection(val label: SentryLabel, val score: Float, val box: NormBox)

/** Kaydedilmiş bir klip (MediaStore URI'si ya da dosya yolu [id]). */
data class ClipMeta(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val startedMs: Long,
    val protected: Boolean,
)

/**
 * Olay listesindeki kayıt. [clipIds] korunan kliplerin kimlikleri, [snapshot] anlık görüntünün kimliği (URI/yol).
 * [note] serbest metin (sekme/satır sonu içermez; codec temizler).
 */
data class DashEvent(
    val id: String,
    val timeMs: Long,
    val kind: DashEventKind,
    val labels: Set<SentryLabel> = emptySet(),
    val cameraId: String? = null,
    val clipIds: List<String> = emptyList(),
    val snapshot: String? = null,
    val score: Float? = null,
    val note: String = "",
)
