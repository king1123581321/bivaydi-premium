package com.bivaydi.premium.core.vehicle.camera.surround

/**
 * 360° görüşün dört kamerası. Sıra (ordinal) GL tarafındaki doku/uniform sırasıdır: 0 Ön, 1 Arka, 2 Sol, 3 Sağ.
 * Araç koordinatları: +X ileri, +Y sol, +Z yukarı; orijin aracın ortasının altındaki zemin.
 */
enum class SurroundPosition(val label: String, val key: String) {
    FRONT("Ön", "front"),
    REAR("Arka", "rear"),
    LEFT("Sol", "left"),
    RIGHT("Sağ", "right");

    companion object {
        /** Açma önceliği: geri manevrada en gerekli olan arka kamera önce açılır. */
        val OPEN_PRIORITY = listOf(REAR, FRONT, LEFT, RIGHT)
    }
}

/**
 * Bir konuma atanmış Camera2 kaynağı. [physicalId] doluysa mantıksal çoklu kameranın ([cameraId])
 * içindeki fiziksel alt kameradır (OutputConfiguration.setPhysicalCameraId ile akıtılır).
 */
data class CameraRef(val cameraId: String, val physicalId: String? = null) {
    fun encode(): String = if (physicalId.isNullOrBlank()) cameraId else "$cameraId/$physicalId"
    val label: String get() = if (physicalId.isNullOrBlank()) "#$cameraId" else "#$cameraId › $physicalId"

    companion object {
        fun parse(s: String?): CameraRef? {
            val t = s?.trim().orEmpty()
            if (t.isEmpty()) return null
            val i = t.indexOf('/')
            return if (i <= 0) CameraRef(t) else CameraRef(t.substring(0, i), t.substring(i + 1).ifBlank { null })
        }
    }
}

/** Camera2'nin bir kamera için bildirdikleri (tanılama ekranında gösterilir, sahibi araçta fotoğraflar). */
data class SurroundCameraDescriptor(
    val id: String,
    /** Bu kimlik bir mantıksal kameranın fiziksel alt kimliği olarak mı bulundu (cameraIdList'te yok). */
    val physicalOf: String? = null,
    val physicalIds: List<String> = emptyList(),
    val lensFacing: String = "?",
    val hardwareLevel: String = "?",
    val sensorOrientation: Int = 0,
    val pixelArray: String? = null,
    val physicalSizeMm: String? = null,
    val focalLengthsMm: List<Float> = emptyList(),
    /** İğne deliği yaklaşımıyla yatay görüş açısı (balıkgözünde gerçeği yansıtmaz; yalnız ipucu). */
    val approxHfovDeg: Float? = null,
    val maxPreviewSize: String? = null,
    val outputSizeCount: Int = 0,
    val timestampSource: String = "?",
    val lensIntrinsics: List<Float>? = null,
    val lensDistortion: List<Float>? = null,
    val capabilities: List<String> = emptyList(),
    val error: String? = null,
)

/** Bir kimliğin açılma denemesi (yalnız açar ve hemen kapatır; görüntü alınmaz). */
data class OpenAttempt(val ref: String, val ok: Boolean, val message: String, val millis: Long)

/**
 * Kamera keşif raporu. Hiçbir alan tahmin değildir: Camera2 ne bildirdiyse odur.
 * DiLink'te sistem kameraları (SYSTEM_CAMERA) üçüncü taraf uygulamalara listede hiç görünmeyebilir;
 * boş liste "araçta kamera yok" demek değildir.
 */
data class SurroundProbe(
    val atWallMs: Long,
    val sdkInt: Int,
    val device: String,
    val permissionGranted: Boolean,
    val managerAvailable: Boolean,
    val listError: String?,
    val cameras: List<SurroundCameraDescriptor>,
    /** getConcurrentCameraIds API'si var mı (API 30+). */
    val concurrentApi: Boolean,
    val concurrentSets: List<List<String>>,
    val openAttempts: List<OpenAttempt>,
    val notes: List<String>,
) {
    /** Kullanıcıya atanabilecek kaynaklar: listedeki kimlikler + mantıksal kameraların fiziksel alt kimlikleri. */
    fun assignableRefs(): List<CameraRef> = buildList {
        cameras.filter { it.physicalOf == null }.forEach { c ->
            add(CameraRef(c.id))
            c.physicalIds.forEach { add(CameraRef(c.id, it)) }
        }
    }.distinct()

    /** Ekranda (ve fotoğrafta) okunacak düz metin satırları. */
    fun reportLines(): List<String> = buildList {
        add("Android API $sdkInt · $device")
        add("Kamera izni: ${if (permissionGranted) "var" else "YOK"} · CameraManager: ${if (managerAvailable) "var" else "YOK"}")
        listError?.let { add("Liste hatası: $it") }
        val listed = cameras.count { it.physicalOf == null }
        add("cameraIdList: $listed kimlik" + if (listed > 0) " → " + cameras.filter { it.physicalOf == null }.joinToString { it.id } else "")
        cameras.forEach { c ->
            val head = if (c.physicalOf != null) "  ↳ fiziksel ${c.id} (mantıksal ${c.physicalOf})" else "#${c.id}"
            add("$head · ${c.lensFacing} · ${c.hardwareLevel} · yön ${c.sensorOrientation}° · zaman ${c.timestampSource}")
            val geo = listOfNotNull(
                c.pixelArray?.let { "sensör $it px" },
                c.physicalSizeMm?.let { "$it mm" },
                c.focalLengthsMm.takeIf { it.isNotEmpty() }?.let { f -> "odak " + f.joinToString("/") { "%.2f".format(it) } + " mm" },
                c.approxHfovDeg?.let { "≈%.0f° yatay".format(it) },
                c.maxPreviewSize?.let { "önizleme ≤ $it" },
            )
            if (geo.isNotEmpty()) add("    " + geo.joinToString(" · "))
            if (c.physicalIds.isNotEmpty()) add("    fiziksel alt kameralar: ${c.physicalIds.joinToString()}")
            c.lensIntrinsics?.let { add("    iç parametre (fx,fy,cx,cy,s): " + it.joinToString { v -> "%.1f".format(v) }) }
            c.lensDistortion?.let { add("    bozulma: " + it.joinToString { v -> "%.4f".format(v) }) }
            if (c.capabilities.isNotEmpty()) add("    yetenekler: ${c.capabilities.joinToString()}")
            c.error?.let { add("    hata: $it") }
        }
        add(
            if (!concurrentApi) "Eşzamanlı kamera API'si yok (API < 30)"
            else if (concurrentSets.isEmpty()) "Eşzamanlı küme bildirilmedi (aynı anda açma garanti değil)"
            else "Eşzamanlı kümeler: " + concurrentSets.joinToString(" | ") { it.joinToString("+") },
        )
        if (openAttempts.isEmpty()) add("Açma testi yapılmadı")
        openAttempts.forEach { a -> add("Aç ${a.ref}: ${if (a.ok) "TAMAM" else "HATA"} · ${a.message} · ${a.millis} ms") }
        notes.forEach { add("Not: $it") }
    }
}

/** Bir konumdaki kamera akışının durumu (kaynağın bildirdiği; kare canlılığı ayrıca [SurroundRenderStats]'ta). */
enum class FeedHealth { NOT_ASSIGNED, OPENING, STREAMING, FAILED }

data class FeedStatus(
    val health: FeedHealth,
    val message: String = "",
    val width: Int = 0,
    val height: Int = 0,
) {
    val aspect: Float get() = if (width > 0 && height > 0) width.toFloat() / height else 0f
}

/** Çizicinin yaklaşık 2 Hz'de yayınladığı ölçümler. */
data class SurroundRenderStats(
    val glVersion: Int = 0,
    val error: String? = null,
    val cameraFps: List<Float> = List(4) { 0f },
    val alive: List<Boolean> = List(4) { false },
    val synced: Boolean = false,
    val spreadMs: Float = 0f,
    val gains: List<Float> = List(4) { 1f },
    val renderFps: Float = 0f,
    val sensorTimestamps: Boolean = false,
) {
    val anyAlive: Boolean get() = alive.any { it }
}
