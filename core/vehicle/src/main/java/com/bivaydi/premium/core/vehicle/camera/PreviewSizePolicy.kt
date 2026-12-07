package com.bivaydi.premium.core.vehicle.camera

/** Android'siz piksel boyutu (birim testlerde `android.util.Size` çalışmaz). */
data class PxSize(val width: Int, val height: Int) {
    val area: Long get() = width.toLong() * height
    val is16x9: Boolean get() = width > 0 && height > 0 && width * 9 == height * 16
    override fun toString(): String = "${width}x$height"

    companion object {
        val HD = PxSize(1280, 720)
        val FHD = PxSize(1920, 1080)
        fun parse(s: String?): PxSize? {
            val p = s?.trim()?.split('x', 'X')?.takeIf { it.size == 2 } ?: return null
            val w = p[0].toIntOrNull() ?: return null
            val h = p[1].toIntOrNull() ?: return null
            return if (w > 0 && h > 0) PxSize(w, h) else null
        }
    }
}

/** Ayarlar → "Kamera çözünürlüğü". */
enum class PreviewResolutionMode(val label: String) {
    /** 1280×720 (en uyumlu); 1920×1080 yalnız listelenmiş VE bu kamerada daha önce temiz çalıştığı doğrulanmışsa. */
    AUTO("Otomatik"),
    P720("720p"),
    /** Kullanıcı açıkça istedi: listelenmişse doğrulanmamış olsa da denenir; bozulma görülürse 720p'ye düşülür. */
    P1080("1080p");

    companion object {
        fun fromOrdinal(i: Int): PreviewResolutionMode = entries.getOrElse(i) { AUTO }
    }
}

/**
 * Kamera önizleme boyutu seçimi (saf, birim testli).
 *
 * DiLink kamera HAL'i her listelenen boyutu düzgün işlemeyebilir: 1920×1080'de satır adımı (stride) 1088'e hizalı
 * tamponlarda görüntü gökkuşağı şeritli/kaymış gelir. Bu yüzden:
 *  - YALNIZ `StreamConfigurationMap.getOutputSizes(SurfaceTexture::class.java)` listesindeki boyutlar kullanılır
 *    (kayıt açıksa MediaRecorder listesiyle kesişim tercih edilir),
 *  - varsayılan 1280×720 (her iki kenarı 16'nın katı, en geniş HAL uyumu),
 *  - 1920×1080 Otomatik'te yalnız kalıcı "doğrulandı" işaretiyle,
 *  - "bozuk" işaretli boyutlar atlanır (hepsi bozuk işaretliyse işaretler yok sayılır; kamera asla açılmamazlık etmez).
 */
object PreviewSizePolicy {
    /** Önizleme genişliği üst sınırı (daha büyüğü önizleme için gereksiz ve HAL'de riskli). */
    const val MAX_WIDTH = 1920

    fun choose(
        textureSizes: List<PxSize>,
        recorderSizes: List<PxSize>?,
        mode: PreviewResolutionMode,
        verified: Set<PxSize> = emptySet(),
        bad: Set<PxSize> = emptySet(),
    ): PxSize? {
        val all = candidates(textureSizes, recorderSizes)
        if (all.isEmpty()) return null
        val usable = all.filter { it !in bad }.ifEmpty { all }
        if (mode == PreviewResolutionMode.P1080 || (mode == PreviewResolutionMode.AUTO && PxSize.FHD in verified)) {
            if (PxSize.FHD in usable) return PxSize.FHD
        }
        return preferHd(usable) ?: all.minBy { it.area }
    }

    /**
     * Bozulma görülen [current]'tan sonra denenecek, daha küçük listelenmiş boyut. Önce 1280×720 (daha küçükse),
     * sonra aynı en-boy oranında en büyük küçük boyut, sonra herhangi bir küçük boyut. Yoksa null (en küçükteyiz).
     */
    fun nextLower(
        current: PxSize,
        textureSizes: List<PxSize>,
        recorderSizes: List<PxSize>?,
        bad: Set<PxSize> = emptySet(),
    ): PxSize? {
        val smaller = candidates(textureSizes, recorderSizes).filter { it.area < current.area && it !in bad }
        if (smaller.isEmpty()) return null
        if (PxSize.HD in smaller) return PxSize.HD
        val sameAspect = smaller.filter { it.width.toLong() * current.height == it.height.toLong() * current.width }
        return (sameAspect.ifEmpty { smaller }).maxBy { it.area }
    }

    /** SurfaceTexture boyutları (≤ 1920 geniş); kayıt boyutlarıyla kesişim boş değilse o. Tekrarsız, büyükten küçüğe. */
    fun candidates(textureSizes: List<PxSize>, recorderSizes: List<PxSize>?): List<PxSize> {
        val tex = textureSizes.filter { it.width in 1..MAX_WIDTH && it.height > 0 }.distinct()
        val rec = recorderSizes?.toSet().orEmpty()
        val both = if (rec.isEmpty()) tex else tex.filter { it in rec }.ifEmpty { tex }
        return both.sortedByDescending { it.area }
    }

    /** 1280×720; yoksa genişliği ≤ 1280 en büyük 16:9; yoksa genişliği ≤ 1280 en büyük. */
    private fun preferHd(list: List<PxSize>): PxSize? {
        if (PxSize.HD in list) return PxSize.HD
        val small = list.filter { it.width <= PxSize.HD.width }
        return small.filter { it.is16x9 }.maxByOrNull { it.area } ?: small.maxByOrNull { it.area }
    }
}
