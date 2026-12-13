package com.bivaydi.premium.feature.launcher

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import kotlin.math.sqrt

/**
 * Gösterge navigasyonunun saf kuralları (Android'siz; birim testli): araçla dönen harita açısı, "ardından"
 * kartı, varış hücreleri ve hız sınırı durumu. Çizim ClusterNavCards.kt'de.
 */
object ClusterNavModel {
    /** Araç bu hızın altındayken GPS yönü gürültülüdür: harita son açıda kalır. */
    const val HEADING_MIN_SPEED_KMH = 5f

    /** "Ardından" kartı: ilk dönüşten sonraki dönüş bu mesafeden yakınsa vurgulanır (yakında). */
    const val THEN_SOON_M = 300

    /**
     * Haritanın döndürme açısı (derece, saat yönü artı). Kuzey-yukarıda 0. Araç-yukarıda harita, gidiş yönü
     * yukarı bakacak şekilde −yön kadar döner. [prev] önceki (kesintisiz) açıdır: 359° → 1° geçişinde harita
     * ters yönde tam tur atmasın diye en kısa yoldan devam edilir. Yavaşken ya da yön yokken [prev] korunur.
     */
    fun rotation(headingUp: Boolean, headingDeg: Float?, speedKmh: Float, prev: Float): Float {
        if (!headingUp) return 0f
        if (headingDeg == null || headingDeg.isNaN() || speedKmh < HEADING_MIN_SPEED_KMH) return prev
        val target = -headingDeg
        return prev + shortestDelta(prev, target)
    }

    /** [from] → [to] en kısa açı farkı (−180, 180]. */
    fun shortestDelta(from: Float, to: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d <= -180f) d += 360f
        return d
    }

    /** Döndürülen harita köşelerde boşluk bırakmasın: kare kenarı = pencere köşegeni. */
    fun rotatedSide(w: Float, h: Float): Float = sqrt(w * w + h * h)

    /** "Ardından" gösterilsin mi? Varış manevrasından sonra ya da aynı noktaya düşen ikinci adım gösterilmez. */
    fun showThen(next: HudInstruction?, then: HudInstruction?): Boolean =
        next != null && then != null && next.maneuver != Maneuver.ARRIVE && then.distanceMeters in 1..50_000

    fun thenSoon(then: HudInstruction?): Boolean = then != null && then.distanceMeters <= THEN_SOON_M

    /** Varış kartı hücreleri (etiket, değer); boş değerli hücre çıkmaz. */
    fun etaCells(eta: String?, remainingKm: Double?, remainingMin: Int?): List<Pair<String, String>> = listOfNotNull(
        eta?.takeIf { it.isNotBlank() }?.let { "VARIŞ" to it },
        remainingKm?.takeIf { it >= 0.0 }?.let { "KALAN" to kmText(it) },
        remainingMin?.takeIf { it >= 0 }?.let { "SÜRE" to minText(it) },
    )

    fun kmText(km: Double): String =
        if (km < 10.0) "%.1f km".format(java.util.Locale.US, km).replace('.', ',') else "${km.toInt()} km"

    fun minText(min: Int): String = if (min >= 60) "${min / 60} sa ${min % 60} dk" else "$min dk"

    /** Hız sınırı rozeti: 0 = yok, 1 = normal, 2 = aşıldı (%5 pay). */
    fun limitState(limit: Int?, speedKmh: Float?): Int = when {
        limit == null || limit <= 0 -> 0
        speedKmh != null && speedKmh > limit * 1.05f -> 2
        else -> 1
    }

    /** Dönel kavşak çıkış etiketi ("3. çıkış") ya da null. */
    fun exitLabel(i: HudInstruction): String? =
        i.roundaboutExit?.takeIf { i.maneuver == Maneuver.ROUNDABOUT && it in 1..10 }?.let { "$it. çıkış" }
}
