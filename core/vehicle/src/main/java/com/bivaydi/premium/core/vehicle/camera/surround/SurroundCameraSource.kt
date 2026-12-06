package com.bivaydi.premium.core.vehicle.camera.surround

import android.graphics.SurfaceTexture
import kotlinx.coroutines.flow.StateFlow

enum class SurroundSourceKind { CAMERA2, SIMULATION }

/**
 * 360° görüntü kaynağı. Çizici her konum için bir [SurfaceTexture] (GL_TEXTURE_EXTERNAL_OES) üretir ve
 * [start] ile verir; kaynak bu yüzeylere kare yazar. Yalnız OKUMA: araca hiçbir komut gönderilmez.
 *
 * Bilerek KULLANILMAYANLAR: V4L2 / NDK doğrudan aygıt erişimi ve android.car CarEvsManager
 * (sistem imzası/ayrıcalığı ister, üçüncü taraf uygulamaya açık değildir).
 */
interface SurroundCameraSource {
    val kind: SurroundSourceKind
    val feeds: StateFlow<Map<SurroundPosition, FeedStatus>>

    /** Zaman damgaları kameralar arası karşılaştırılabilir mi (değilse çizici varış saatini kullanır). */
    val timestampsComparable: Boolean

    /** Eşzamansız; çağıran iş parçacığını bloklamaz. Önceki akışlar kapatılır. */
    fun start(targets: Map<SurroundPosition, SurfaceTexture>)

    /** Kameraları bırakır (eşzamansız). Tekrar [start] edilebilir. */
    fun stop()

    /** Kalıcı kapanış: iş parçacıkları biter; sonrasında [start] etkisizdir. */
    fun release()
}

/**
 * Hangi kimlikler açılacak (saf mantık, birim testli).
 * - Bildirilen bir eşzamanlı küme tüm kimlikleri içeriyorsa hepsi açılır ve garanti vardır.
 * - Aksi hâlde en fazla [maxOpen] kimlik, öncelik sırasıyla, TEK TEK denenir; ilk "sınır doldu"
 *   hatasında durulur (sistem reddeder, uygulama çökmez).
 */
object OpenPlanner {
    data class Plan(val ids: List<String>, val guaranteed: Boolean, val skipped: List<String>)

    fun plan(idsInPriority: List<String>, concurrentSets: List<Set<String>>, maxOpen: Int): Plan {
        val ids = idsInPriority.distinct()
        val take = ids.take(maxOpen.coerceAtLeast(1))
        val guaranteed = take.size <= 1 || concurrentSets.any { it.containsAll(take) }
        return Plan(take, guaranteed, ids - take.toSet())
    }
}
