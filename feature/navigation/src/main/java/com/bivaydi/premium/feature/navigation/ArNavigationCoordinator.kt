package com.bivaydi.premium.feature.navigation

/**
 * MINI / MBUX tarzı "manevraya yaklaşınca AR" kararının saf (Android'siz, birim testli) durum makinesi.
 *
 *  - Normalde HARİTA. Sıradaki manevraya ≤ [Config.enterDistanceM] (150 m) kala YA DA hıza göre manevraya
 *    ≤ [Config.enterEtaS] (12 sn) kala → AR (canlı kamera + AR katmanı).
 *  - Dönüşten sonra (adım ilerledi, kısa "dönüş tutma" süresi/mesafesi bitti) sıradaki manevra
 *    > [Config.exitDistanceM] (250 m) ise → HARİTA. 150 ↔ 250 m arası histerezis bandıdır.
 *  - Otomatik geçişler arasında en az [Config.minDwellMs] (4 sn) beklenir (titreşim/flapping yok).
 *  - Elle "AR" düğmesi otomatiği sıradaki manevra geçene kadar ezer (elle kapatma da saygı görür);
 *    aynı yöne ikinci basış otomatiğe döner.
 *  - Kamera yok / koptu / kare donuk / çok karanlık → AR istense bile HARİTA + büyük dönüş kartı (asla donmaz).
 *
 * Saat dışarıdan verilir ([ArInput.nowMs]); bu sınıf hiçbir şey çizmez, hiçbir şey açmaz.
 */
class ArNavigationCoordinator(val config: Config = Config()) {

    data class Config(
        val enterDistanceM: Double = 150.0,
        val enterEtaS: Double = 12.0,
        /** ETA tetiği bu hızın altında anlamsız (durunca sonsuz). */
        val etaMinSpeedMps: Double = 2.0,
        /** ETA tetiği en fazla bu mesafeye kadar (otoyolda 12 sn ≈ 430 m; daha uzağı AR'a değmez). */
        val etaMaxDistanceM: Double = 600.0,
        val exitDistanceM: Double = 250.0,
        val minDwellMs: Long = 4_000L,
        /** Adım ilerledikten sonra (denetleyici manevraya 30 m kala ilerletir) AR'ı tutma süresi… */
        val postTurnHoldMs: Long = 3_000L,
        /** …ve kat edilmesi gereken yol (ikisi de dolunca bırakılır). */
        val postTurnHoldM: Double = 35.0,
        /** Araç dönüşten sonra durup kalırsa tutma en çok bu kadar sürer. */
        val postTurnHoldMaxMs: Long = 20_000L,
        /** Aynı manevraya kilitliyken giriş mesafesinden bu kadar uzaklaşırsak (yanlış yol) bırak. */
        val retreatMarginM: Double = 60.0,
        /** Kamerayı önceden ısıt (açılış ~0,5–1 sn): bu mesafe / süre içinde. */
        val warmDistanceM: Double = 300.0,
        val warmEtaS: Double = 20.0,
    )

    private var autoAr = false
    private var lastAutoChangeMs: Long? = null
    private var latchedKey: Long? = null
    private var latchedEntryM = 0.0
    private var lastKey: Long? = null
    private var keySeen = false
    private var lastNowMs: Long? = null
    private var turnPassedAtMs: Long? = null
    private var sinceTurnM = 0.0
    private var manual = ArManual.NONE
    private var manualKey: Long? = null

    /** Son karar (ilk [update]'ten önce: harita). */
    var decision: ArDecision = ArDecision.INITIAL
        private set

    /** Hıza göre manevraya kalan süre (sn); hız çok düşükse ya da mesafe yoksa null. */
    fun etaSeconds(distanceM: Double?, speedMps: Double): Double? {
        if (distanceM == null || distanceM < 0.0 || speedMps < config.etaMinSpeedMps) return null
        return distanceM / speedMps
    }

    /** Giriş tetiği: mesafe ≤ 150 m ya da ETA ≤ 12 sn (ETA tetiği ≤ 600 m ile sınırlı). */
    fun isTriggered(distanceM: Double?, speedMps: Double): Boolean {
        if (distanceM == null || distanceM < 0.0) return false
        if (distanceM <= config.enterDistanceM) return true
        val eta = etaSeconds(distanceM, speedMps) ?: return false
        return eta <= config.enterEtaS && distanceM <= config.etaMaxDistanceM
    }

    private fun isWarm(distanceM: Double?, speedMps: Double): Boolean {
        if (distanceM == null || distanceM < 0.0) return false
        if (distanceM <= config.warmDistanceM) return true
        val eta = etaSeconds(distanceM, speedMps) ?: return false
        return eta <= config.warmEtaS && distanceM <= config.etaMaxDistanceM
    }

    private fun inPostTurnHold(now: Long): Boolean {
        val at = turnPassedAtMs ?: return false
        val elapsed = now - at
        if (elapsed >= config.postTurnHoldMaxMs) return false
        return elapsed < config.postTurnHoldMs || sinceTurnM < config.postTurnHoldM
    }

    fun update(input: ArInput): ArDecision {
        val now = input.nowMs
        val v = input.speedMps.coerceAtLeast(0.0).takeIf { it.isFinite() } ?: 0.0
        val d = input.distanceM?.takeIf { it.isFinite() }
        val key = if (d == null) null else input.maneuverKey
        val dtMs = lastNowMs?.let { (now - it).coerceIn(0L, 2_000L) } ?: 0L
        lastNowMs = now

        // 1) Manevra geçti mi? (anahtar değişti: adım ilerledi ya da yeniden rota)
        if (keySeen && key != lastKey) {
            val wasShowingAr = decision.wantsAr
            if (wasShowingAr && key != null) {
                turnPassedAtMs = now
                sinceTurnM = 0.0
            }
            // Rota yokken yapılan elle seçim, ilk görünen manevraya bağlanır.
            if (manual != ArManual.NONE && manualKey == null) {
                manualKey = key
            } else if (manual != ArManual.NONE) {
                // Elle seçim yalnız o manevra geçene kadar geçerli.
                val released = manual
                manual = ArManual.NONE
                manualKey = null
                if (released == ArManual.FORCE_AR) {
                    // Görüntü AR'da kalsın; otomatik devralır ve dönüş tutmasından sonra haritaya döner.
                    autoAr = true
                    lastAutoChangeMs = now
                    latchedKey = null
                } else {
                    // Elle kapatma bitti: sıradaki manevra yakınsa beklemeden AR'a geçebilsin.
                    autoAr = false
                    lastAutoChangeMs = null
                }
            }
        }
        keySeen = true
        lastKey = key
        if (turnPassedAtMs != null) sinceTurnM += v * dtMs / 1000.0

        // 2) Otomatiğin isteği (histerezisli)
        val triggered = isTriggered(d, v)
        val desired: Boolean = if (!autoAr) {
            triggered
        } else when {
            d == null || key == null -> false // rota bitti / silindi
            triggered -> true
            inPostTurnHold(now) -> true
            latchedKey == key -> !(d > config.exitDistanceM && d > latchedEntryM + config.retreatMarginM)
            else -> d <= config.exitDistanceM // dönüşten sonraki yeni manevra: 150–250 m bandı
        }

        if (desired != autoAr) {
            val last = lastAutoChangeMs
            // Rota silindiyse çizilecek bir şey yok: bekleme süresi uygulanmaz.
            if (last == null || now - last >= config.minDwellMs || d == null) {
                autoAr = desired
                lastAutoChangeMs = now
                if (!desired) {
                    latchedKey = null
                    turnPassedAtMs = null
                }
            }
        }
        if (autoAr && key != null && d != null && latchedKey != key && (triggered || d <= config.exitDistanceM)) {
            latchedKey = key
            latchedEntryM = d
        }
        if (!autoAr && turnPassedAtMs != null && !inPostTurnHold(now)) turnPassedAtMs = null

        // 3) Elle seçim + kamera durumu
        val wantsAr = when (manual) {
            ArManual.FORCE_AR -> true
            ArManual.FORCE_MAP -> false
            ArManual.NONE -> autoAr
        }
        val fallback = if (wantsAr) input.feed.takeIf { it.isFailure } else null
        val view = if (wantsAr && input.feed == CameraFeed.LIVE) ArView.AR else ArView.MAP
        val out = ArDecision(
            view = view,
            autoWantsAr = autoAr,
            wantsAr = wantsAr,
            manual = manual,
            keepCameraWarm = wantsAr || autoAr || isWarm(d, v),
            fallback = fallback,
            bigTurnCard = view == ArView.MAP && (fallback != null || d != null),
        )
        decision = out
        return out
    }

    /**
     * Elle AR düğmesi: şu an görünenin tersini ister. Ters, otomatiğin zaten istediğiyse elle seçim
     * kalkar (iki basış = otomatiğe dönüş). Seçim, sıradaki manevra geçene kadar geçerlidir.
     */
    fun toggleManual(currentKey: Long?): ArManual {
        val target = !decision.wantsAr
        if (target == autoAr) {
            manual = ArManual.NONE
            manualKey = null
        } else {
            manual = if (target) ArManual.FORCE_AR else ArManual.FORCE_MAP
            manualKey = currentKey
        }
        decision = decision.copy(manual = manual, wantsAr = target)
        return manual
    }

    companion object {
        /** Rota kimliği + adım indeksi → manevra anahtarı (adım ilerleyince ya da yeniden rotada değişir). */
        fun maneuverKey(routeIdentity: Int, stepIndex: Int): Long =
            (routeIdentity.toLong() shl 20) xor stepIndex.toLong()
    }
}

enum class ArView { MAP, AR }

enum class ArManual { NONE, FORCE_AR, FORCE_MAP }

/** Kamera beslemesinin durumu (AR için kullanılabilir mi). */
enum class CameraFeed {
    LIVE,
    /** Açılıyor (ilk kare bekleniyor): harita gösterilir, kart/uyarı yok. */
    STARTING,
    UNAVAILABLE,
    /** Kareler kesildi (donmuş görüntü). */
    LOST,
    DARK;

    val isFailure: Boolean get() = this == UNAVAILABLE || this == LOST || this == DARK
}

data class ArInput(
    val nowMs: Long,
    /** Sıradaki manevrayı tanımlar ([ArNavigationCoordinator.maneuverKey]); rota yoksa null. */
    val maneuverKey: Long?,
    /** Sıradaki manevraya kalan mesafe (m); rota/talimat yoksa null. */
    val distanceM: Double?,
    val speedMps: Double,
    val feed: CameraFeed,
)

data class ArDecision(
    /** Ekranda gösterilecek: harita mı, kamera + AR katmanı mı. */
    val view: ArView,
    /** Otomatiğin (histerezisli) isteği. */
    val autoWantsAr: Boolean,
    /** Elle seçim uygulandıktan sonraki istek (kamera durumundan bağımsız). */
    val wantsAr: Boolean,
    val manual: ArManual,
    /** Kamera açık tutulmalı/ısıtılmalı mı (Kokpit gibi kamerayı yalnız gerektiğinde açan yerler için). */
    val keepCameraWarm: Boolean,
    /** AR istenip kamera kullanılamıyorsa nedeni. */
    val fallback: CameraFeed?,
    /** Harita gösterilirken büyük dönüş kartı gösterilsin mi. */
    val bigTurnCard: Boolean,
) {
    companion object {
        val INITIAL = ArDecision(ArView.MAP, false, false, ArManual.NONE, false, null, false)
    }
}

/**
 * Kamera beslemesi çözümleyici (saf): kamera var mı, hata, açılış zamanı, son kare zamanı ve karanlık
 * bilgisinden [CameraFeed] üretir. Açılış [startTimeoutMs] içinde ilk kareyi vermezse UNAVAILABLE;
 * son kare [frameTimeoutMs]'den eskiyse LOST (donmuş görüntü asla AR'da gösterilmez).
 */
object CameraFeedResolver {
    fun resolve(
        hasCamera: Boolean,
        error: Boolean,
        startedAtMs: Long?,
        lastFrameMs: Long?,
        nowMs: Long,
        dark: Boolean,
        startTimeoutMs: Long = 4_000L,
        frameTimeoutMs: Long = 1_500L,
    ): CameraFeed = when {
        !hasCamera || error -> CameraFeed.UNAVAILABLE
        lastFrameMs == null || (startedAtMs != null && lastFrameMs < startedAtMs) ->
            if (startedAtMs != null && nowMs - startedAtMs > startTimeoutMs) CameraFeed.UNAVAILABLE else CameraFeed.STARTING
        nowMs - lastFrameMs > frameTimeoutMs -> CameraFeed.LOST
        dark -> CameraFeed.DARK
        else -> CameraFeed.LIVE
    }
}

/**
 * "Görüntü çok karanlık" algılayıcı (saf): kameradan alınan küçük karenin ortalama parlaklığı (0..255).
 * Histerezis + süre: [enterLuma] altında [holdMs] boyunca kalırsa karanlık; [exitLuma] üstünde [holdMs]
 * boyunca kalırsa aydınlık. Gece farlarla aydınlanan yol (~30–60) karanlık sayılmaz.
 */
class DarknessDetector(
    private val enterLuma: Double = 16.0,
    private val exitLuma: Double = 26.0,
    private val holdMs: Long = 2_000L,
) {
    var dark: Boolean = false
        private set
    private var candidateSinceMs: Long? = null

    fun reset() {
        dark = false
        candidateSinceMs = null
    }

    fun update(meanLuma: Double, nowMs: Long): Boolean {
        val crossing = if (dark) meanLuma > exitLuma else meanLuma < enterLuma
        if (!crossing) {
            candidateSinceMs = null
            return dark
        }
        val since = candidateSinceMs ?: nowMs.also { candidateSinceMs = it }
        if (nowMs - since >= holdMs) {
            dark = !dark
            candidateSinceMs = null
        }
        return dark
    }

    companion object {
        /** ARGB piksellerin ortalama parlaklığı (Rec.601 yaklaşık, 0..255); boşsa 0. */
        fun meanLuma(argb: IntArray, count: Int = argb.size): Double {
            val n = count.coerceIn(0, argb.size)
            if (n == 0) return 0.0
            var sum = 0L
            for (i in 0 until n) {
                val p = argb[i]
                sum += (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
            }
            return sum.toDouble() / n
        }
    }
}
