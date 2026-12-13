package com.bivaydi.premium.core.vehicle.camera

import android.media.Image
import java.io.File
import java.io.FileDescriptor

/**
 * [DashcamLoopController] kayıt hedefi. Verilmezse eski davranış (uygulamanın kendi klasörü, sabit segment sayısı).
 * Dashcam koordinatörü bunu MediaStore `Movies/bivaydi` ile uygular (BYD dosya yöneticisi görür).
 * Tüm çağrılar dashcam iş parçacığındadır; uzun iş yapılmamalı.
 */
interface ClipSink {
    /** Yeni klip hedefi; null → kayıt başlatılamaz (ör. depolama yok). */
    fun open(cameraId: String): ClipTarget?

    /** Klip kapandı (son kare yazıldı ya da hiç başlamadı → [started] false). Bekleyen MediaStore öğesi yayınlanır/silinir. */
    fun closed(target: ClipTarget, started: Boolean)

    /** Yeni klip yazılmaya başladı: döngüsel temizlik burada yapılır ([current] silinmez). */
    fun segmentStarted(current: ClipTarget)

    /** "Darbe/olay anındaki klibi koru" (SentryRepository vb.). */
    fun protect(target: ClipTarget)
}

/** Tek klip: [file] ya da [fd] (MediaStore) doludur. [close] tanıtıcıyı kapatır. */
class ClipTarget(
    val id: String,
    val name: String,
    val cameraId: String,
    val startedMs: Long,
    val file: File? = null,
    val fd: FileDescriptor? = null,
    private val onClose: () -> Unit = {},
) {
    @Volatile private var closed = false
    fun close() { if (!closed) { closed = true; runCatching { onClose() } } }
}

/**
 * Başsız (ekransız) oturumda YUV analiz karesi alıcısı (nöbetçi algılayıcısı). Ayrı bir iş parçacığında çağrılır;
 * [onImage] dönmeden önce görüntüyü KAPATMAMALI (denetleyici kapatır); yavaşsa kareyi atlamalı.
 */
interface FrameAnalyzer {
    /** Analiz görüntüsünün en büyük genişliği (YUV listesinden bunun altındaki en büyük boyut seçilir). */
    val maxWidth: Int get() = 960
    fun onImage(image: Image, cameraId: String)
}
