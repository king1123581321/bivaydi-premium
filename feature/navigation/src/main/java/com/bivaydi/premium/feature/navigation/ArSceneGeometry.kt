package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.TelemetryCalculator
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * AR sahnesi (araç-yerel koordinatlarda, metre): manevra noktası, yaklaşma yolu, dönüş açısı, şerit önerisi.
 * [ArRenderer] bunu yer düzlemine izdüşürerek çizer.
 */
data class ArScene(
    val maneuver: Maneuver,
    val distanceM: Double,
    /** Araçtan (ilk nokta ≈ 0,0) manevraya kadar rota (yerel). */
    val approach: List<LocalPoint>,
    val maneuverPoint: LocalPoint,
    /** Manevraya yaklaşma yönü (yerel; 0 = ileri, + = sağa, radyan). */
    val approachRad: Double,
    /** Dönüş açısı (+ sağ, derece): gelen ve çıkan rota parçalarının yön farkı. */
    val turnDeltaDeg: Double,
    val roundaboutExit: Int?,
    /** OSRM şeritlerine göre şerit değiştirme önerisi: −1 sola, +1 sağa, 0 yok. */
    val laneShift: Int,
    /** true: gerçek rota geometrisi + GPS; false: yalnız mesafe ve manevra türü (düz yol varsayımı). */
    val realGeometry: Boolean,
)

/** AR geometrisinin saf matematiği (Android'siz, birim testli). */
object ArSceneGeometry {
    const val APPROACH_PROBE_M = 15.0
    const val EXIT_PROBE_M = 15.0
    /** Dönüş oku bu mesafeden yakında çizilir (daha uzağı ufukta kaybolur). */
    const val TURN_ARROW_MAX_M = 320.0
    /** Yakın düzlem: bundan yakın noktalar kesilir (kaputun altı). */
    const val NEAR_M = 2.0

    fun dir(rad: Double) = LocalPoint(sin(rad), cos(rad))
    private fun LocalPoint.plus(o: LocalPoint, k: Double = 1.0) = LocalPoint(right + o.right * k, forward + o.forward * k)
    private fun dist(a: LocalPoint, b: LocalPoint) = hypot(a.right - b.right, a.forward - b.forward)

    fun wrap180(deg: Double): Double = BearingSmoother.wrap180(deg)

    /** Manevra türünden varsayılan dönüş açısı (+ sağ). Türkiye: U dönüşü sola. */
    fun fallbackTurnDeg(m: Maneuver): Double = when (m) {
        Maneuver.STRAIGHT, Maneuver.ARRIVE -> 0.0
        Maneuver.SLIGHT_RIGHT -> 40.0
        Maneuver.RIGHT -> 90.0
        Maneuver.SHARP_RIGHT -> 135.0
        Maneuver.SLIGHT_LEFT -> -40.0
        Maneuver.LEFT -> -90.0
        Maneuver.SHARP_LEFT -> -135.0
        Maneuver.UTURN -> -180.0
        Maneuver.ROUNDABOUT -> 90.0
    }

    /** [fromIndex] çevresinde (ileriye doğru) [lat],[lon]'a en yakın rota noktası. */
    fun indexNear(coords: List<Pair<Double, Double>>, fromIndex: Int, lat: Double, lon: Double, window: Int = 800): Int {
        if (coords.isEmpty()) return 0
        val from = (fromIndex - 5).coerceIn(0, coords.lastIndex)
        val to = (fromIndex + window).coerceIn(0, coords.lastIndex)
        var best = from
        var bestD = Double.MAX_VALUE
        for (i in from..to) {
            val d = TelemetryCalculator.haversineMeters(lat, lon, coords[i].first, coords[i].second)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /** Rota boyunca [index] noktasından [meters] ileri (+) ya da geri (−) gidilince varılan nokta. */
    fun pointAlong(coords: List<Pair<Double, Double>>, index: Int, meters: Double): Pair<Double, Double> {
        if (coords.isEmpty()) return 0.0 to 0.0
        var i = index.coerceIn(0, coords.lastIndex)
        var left = abs(meters)
        val step = if (meters >= 0) 1 else -1
        while (left > 0.0) {
            val j = i + step
            if (j < 0 || j > coords.lastIndex) return coords[i]
            val a = coords[i]
            val b = coords[j]
            val seg = TelemetryCalculator.haversineMeters(a.first, a.second, b.first, b.second)
            if (seg >= left && seg > 1e-6) {
                val t = left / seg
                return (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
            }
            left -= seg
            i = j
        }
        return coords[i]
    }

    /** Ölü hesap: son GPS örneğinden bu yana [dtS] saniyede hız/yön ile gidilen tahmini konum (≤ 1,2 sn). */
    fun predict(lat: Double, lon: Double, speedMps: Double, bearingDeg: Double, dtS: Double): Pair<Double, Double> {
        val t = dtS.coerceIn(0.0, 1.2)
        if (speedMps <= 0.0 || t <= 0.0 || !bearingDeg.isFinite()) return lat to lon
        val dist = speedMps * t
        val b = Math.toRadians(bearingDeg)
        val dLat = dist * cos(b) / 111_320.0
        val dLon = dist * sin(b) / (111_320.0 * cos(Math.toRadians(lat)).coerceAtLeast(1e-6))
        return (lat + dLat) to (lon + dLon)
    }

    /** OSRM şeritleri: geçerli şeritler hep sağ kenardaysa +1, sol kenardaysa −1; belirsizse 0. */
    fun laneShiftSide(lanes: List<Lane>): Int {
        val n = lanes.size
        if (n < 2) return 0
        val ok = lanes.indices.filter { lanes[it].valid }
        if (ok.isEmpty() || ok.size == n) return 0
        val contiguous = ok.last() - ok.first() + 1 == ok.size
        if (!contiguous) return 0
        return when {
            ok.last() == n - 1 && ok.first() > 0 -> 1
            ok.first() == 0 && ok.last() < n - 1 -> -1
            else -> 0
        }
    }

    /**
     * Sahneyi kurar. Gerçek geometri: araç konumu/yönü + rota + adım noktası varsa manevra noktası
     * [ArProjector.toLocal] ile, dönüş açısı rota üzerinde manevranın 15 m öncesi/sonrası yön farkıyla bulunur.
     * Aksi hâlde (GPS zayıf, yön yok, demo dışı sentetik): manevra tam ileride [HudInstruction.distanceMeters]
     * kadar uzakta, açı manevra türünden.
     */
    fun build(
        ins: HudInstruction?,
        lanes: List<Lane>,
        coords: List<Pair<Double, Double>>?,
        nearestIndex: Int,
        stepLat: Double?,
        stepLon: Double?,
        carLat: Double?,
        carLon: Double?,
        headingDeg: Double?,
    ): ArScene? {
        if (ins == null) return null
        val d = ins.distanceMeters.toDouble().coerceAtLeast(0.0)
        val laneShift = if (ins.maneuver == Maneuver.ARRIVE) 0 else laneShiftSide(lanes)
        if (coords != null && coords.size >= 2 && stepLat != null && stepLon != null &&
            carLat != null && carLon != null && headingDeg != null && headingDeg.isFinite()
        ) {
            val m = ArProjector.toLocal(carLat, carLon, headingDeg, stepLat, stepLon)
            // Akıl sağlığı: manevra arkada kaldıysa / yanlamasına çok uzaksa sentetiğe düş.
            if (m.forward > -3.0 && abs(m.right) <= max(40.0, d * 0.9)) {
                val mIdx = indexNear(coords, nearestIndex, stepLat, stepLon)
                val (bLat, bLon) = pointAlong(coords, mIdx, -APPROACH_PROBE_M)
                val (eLat, eLon) = pointAlong(coords, mIdx, EXIT_PROBE_M)
                val b = ArProjector.toLocal(carLat, carLon, headingDeg, bLat, bLon)
                val e = ArProjector.toLocal(carLat, carLon, headingDeg, eLat, eLon)
                val approachRad = when {
                    dist(b, m) > 2.0 -> atan2(m.right - b.right, m.forward - b.forward)
                    m.forward > 1.0 -> atan2(m.right, m.forward)
                    else -> 0.0
                }
                val delta = if (ins.maneuver == Maneuver.ARRIVE || dist(e, m) <= 2.0) {
                    fallbackTurnDeg(ins.maneuver)
                } else {
                    val exitRad = atan2(e.right - m.right, e.forward - m.forward)
                    sanitizeDelta(Math.toDegrees(exitRad - approachRad), ins.maneuver)
                }
                val approach = ArProjector.pathAhead(
                    coords, nearestIndex, carLat, carLon, headingDeg, maxMeters = min(d, 400.0) + 1.0, stepM = 5.0,
                )
                return ArScene(
                    ins.maneuver, d, approach.ifEmpty { straight(m.forward.coerceAtLeast(0.0)) }, m, approachRad, delta,
                    ins.roundaboutExit, laneShift, realGeometry = true,
                )
            }
        }
        val m = LocalPoint(0.0, d)
        return ArScene(
            ins.maneuver, d, straight(d), m, 0.0, fallbackTurnDeg(ins.maneuver), ins.roundaboutExit, laneShift,
            realGeometry = false,
        )
    }

    /** Geri bakış mesafesi: önceki manevra noktası bu kadar önümüzdeyse oku hâlâ o gösterir. */
    const val LOOKBACK_M = 40.0

    /**
     * [build] + geri bakış: denetleyici adımı manevraya 30 m kala ilerletir; dönüş sürerken (önceki manevra
     * noktası hâlâ 2–40 m önümüzde) ok önceki manevrayı göstermeye devam eder, araç geçince bırakır.
     * Yalnız gerçek geometride (konum + yön + rota) uygulanır.
     */
    fun buildWithLookback(
        ins: HudInstruction?,
        lanes: List<Lane>,
        coords: List<Pair<Double, Double>>?,
        nearestIndex: Int,
        stepLat: Double?,
        stepLon: Double?,
        carLat: Double?,
        carLon: Double?,
        headingDeg: Double?,
        previous: RouteStep?,
    ): ArScene? {
        if (previous != null && coords != null && carLat != null && carLon != null && headingDeg != null &&
            previous.maneuver != Maneuver.STRAIGHT && previous.maneuver != Maneuver.ARRIVE
        ) {
            val pm = ArProjector.toLocal(carLat, carLon, headingDeg, previous.latitude, previous.longitude)
            if (pm.forward in 2.0..LOOKBACK_M && abs(pm.right) < LOOKBACK_M) {
                val pIns = HudInstruction(previous.maneuver, hypot(pm.right, pm.forward).toInt(), previous.street, previous.roundaboutExit)
                build(pIns, emptyList(), coords, nearestIndex, previous.latitude, previous.longitude, carLat, carLon, headingDeg)
                    ?.let { return it }
            }
        }
        return build(ins, lanes, coords, nearestIndex, stepLat, stepLon, carLat, carLon, headingDeg)
    }

    /** Geometriden gelen açı manevra türüyle çelişiyorsa (yön ters ya da neredeyse düz) türün açısını kullan. */
    fun sanitizeDelta(rawDeg: Double, m: Maneuver): Double {
        val delta = wrap180(rawDeg)
        val expected = fallbackTurnDeg(m)
        return when (m) {
            Maneuver.STRAIGHT, Maneuver.ROUNDABOUT, Maneuver.ARRIVE -> delta
            Maneuver.UTURN -> if (abs(delta) < 120.0) expected else delta
            else -> if (abs(delta) < 12.0 || delta * expected < 0) expected else delta
        }
    }

    private fun straight(lengthM: Double, stepM: Double = 5.0): List<LocalPoint> {
        val out = ArrayList<LocalPoint>()
        var f = 0.0
        while (f < lengthM) { out += LocalPoint(0.0, f); f += stepM }
        out += LocalPoint(0.0, lengthM)
        return out
    }

    /**
     * Dönüş okunun yer düzlemindeki merkez çizgisi: manevradan [approachLen] önce başlar, [radiusM] yarıçaplı
     * yayla [deltaDeg] kadar döner (köşe tam manevra noktasında), [exitLen] kadar çıkış yönünde uzar.
     * |açı| > 150° (U dönüşü) ise yay manevra noktasından başlar.
     */
    fun turnArrowCenterline(
        m: LocalPoint,
        approachRad: Double,
        deltaDeg: Double,
        approachLen: Double = 16.0,
        exitLen: Double = 14.0,
        radiusM: Double = 6.0,
        sampleM: Double = 1.5,
    ): List<LocalPoint> {
        val dl = Math.toRadians(deltaDeg.coerceIn(-180.0, 180.0))
        val absd = abs(dl)
        val uTurn = absd > Math.toRadians(150.0)
        val r = if (uTurn) 3.5 else radiusM
        val t = if (uTurn || absd < 1e-3) 0.0 else min(r * tan(absd / 2.0), approachLen * 0.8)
        val a = dir(approachRad)
        val p0 = m.plus(a, -approachLen)
        val p1 = m.plus(a, -t)
        val out = ArrayList<LocalPoint>()
        line(out, p0, p1, sampleM)
        if (absd < 1e-3) {
            line(out, p1, m.plus(a, exitLen), sampleM, skipFirst = true)
            return out
        }
        val s = if (dl > 0) 1.0 else -1.0
        val c = p1.plus(dir(approachRad + s * PI / 2), r)
        val n = max(4, (r * absd / sampleM).toInt())
        for (k in 1..n) {
            val phi = dl * k / n
            out += c.plus(dir(approachRad - s * PI / 2 + phi), r)
        }
        val end = out.last()
        line(out, end, end.plus(dir(approachRad + dl), exitLen), sampleM, skipFirst = true)
        return out
    }

    /** Dönel kavşakta çıkış konum açısı (yaklaşma yönüne göre derece; 180 = giriş, azalarak sağdan dolaşılır). */
    fun roundaboutExitThetaDeg(exit: Int?, deltaDeg: Double?): Double {
        val theta = if (deltaDeg != null) {
            val t = wrap180(deltaDeg)
            if (t > 150.0) t - 360.0 else t
        } else {
            90.0 - ((exit ?: 1).coerceIn(1, 4) - 1) * 90.0
        }
        return theta.coerceIn(-210.0, 150.0)
    }

    /** Dönel kavşak merkezi: girişten (manevra noktası) [ringR] ileride. */
    fun roundaboutCenter(m: LocalPoint, approachRad: Double, ringR: Double = 9.0): LocalPoint = m.plus(dir(approachRad), ringR)

    /** Dönel kavşak oku: giriş öncesi kısa düz + saat yönünün tersine (sağdan) yay + çıkış kolu. */
    fun roundaboutPath(
        m: LocalPoint,
        approachRad: Double,
        exitThetaDeg: Double,
        ringR: Double = 9.0,
        approachLen: Double = 10.0,
        exitLen: Double = 12.0,
        stepDeg: Double = 8.0,
    ): List<LocalPoint> {
        val c = roundaboutCenter(m, approachRad, ringR)
        val out = ArrayList<LocalPoint>()
        line(out, m.plus(dir(approachRad), -approachLen), m, 1.5)
        var th = 180.0 - stepDeg
        while (th > exitThetaDeg) {
            out += c.plus(dir(approachRad + Math.toRadians(th)), ringR)
            th -= stepDeg
        }
        val exitPt = c.plus(dir(approachRad + Math.toRadians(exitThetaDeg)), ringR)
        out += exitPt
        line(out, exitPt, exitPt.plus(dir(approachRad + Math.toRadians(exitThetaDeg)), exitLen), 1.5, skipFirst = true)
        return out
    }

    /** Yer düzleminde çember (çokgen). */
    fun ring(center: LocalPoint, radius: Double, segments: Int = 40): List<LocalPoint> =
        (0..segments).map { k -> center.plus(dir(2 * PI * k / segments), radius) }

    /** Şerit değiştirme oku (S eğrisi): aracın [startM]–[endM] önünde [side] yönünde ~bir şerit (3,3 m). */
    fun laneShiftPath(side: Int, startM: Double = 9.0, endM: Double = 30.0, laneWidthM: Double = 3.3): List<LocalPoint> {
        if (side == 0) return emptyList()
        return (0..14).map { k ->
            val t = k / 14.0
            val smooth = t * t * (3 - 2 * t)
            LocalPoint(side * laneWidthM * smooth, startM + (endM - startM) * t)
        }
    }

    /** Okun yer genişliği: uzakta biraz daha geniş (150 m'de okunur), yakında 2,2 m. */
    fun arrowWidthM(distanceM: Double): Double = 2.2 + 1.2 * ((distanceM - 40.0) / 160.0).coerceIn(0.0, 1.0)

    /** Yolun [minForward]'dan yakın kısmını keser (kesişme noktası enterpole edilir); ilk görünür parça. */
    fun clipNear(points: List<LocalPoint>, minForward: Double = NEAR_M): List<LocalPoint> {
        val out = ArrayList<LocalPoint>()
        for (i in points.indices) {
            val p = points[i]
            val visible = p.forward >= minForward
            val prev = points.getOrNull(i - 1)
            if (visible) {
                if (out.isEmpty() && prev != null && prev.forward < minForward) out += cut(prev, p, minForward)
                out += p
            } else if (out.isNotEmpty()) {
                if (prev != null) out += cut(prev, p, minForward)
                break
            }
        }
        return out
    }

    private fun cut(a: LocalPoint, b: LocalPoint, f: Double): LocalPoint {
        val t = ((f - a.forward) / (b.forward - a.forward)).coerceIn(0.0, 1.0)
        return LocalPoint(a.right + (b.right - a.right) * t, f)
    }

    /** Merkez çizgiden ok çokgeni: gövde ±genişlik/2 + uçta ok başı (yerel koordinatlar). */
    fun arrowPolygon(center: List<LocalPoint>, widthM: Double, headLenM: Double = widthM * 1.3, headWidthM: Double = widthM * 2.1): List<LocalPoint> {
        if (center.size < 2) return emptyList()
        val half = widthM / 2.0
        val left = ArrayList<LocalPoint>(center.size)
        val right = ArrayList<LocalPoint>(center.size)
        for (i in center.indices) {
            val a = center[(i - 1).coerceAtLeast(0)]
            val b = center[(i + 1).coerceAtMost(center.lastIndex)]
            val th = atan2(b.right - a.right, b.forward - a.forward)
            val perp = dir(th + PI / 2)
            left += center[i].plus(perp, -half)
            right += center[i].plus(perp, half)
        }
        val endA = center[center.lastIndex - 1]
        val end = center.last()
        val th = atan2(end.right - endA.right, end.forward - endA.forward)
        val perp = dir(th + PI / 2)
        val tip = end.plus(dir(th), headLenM)
        val hl = end.plus(perp, -headWidthM / 2)
        val hr = end.plus(perp, headWidthM / 2)
        return left + listOf(hl, tip, hr) + right.asReversed()
    }

    /** İleri akan ok başı (chevron) çokgeni; [p] merkez, [th] yön, [scale] boyut. */
    fun chevronPolygon(p: LocalPoint, th: Double, scale: Double = 1.0): List<LocalPoint> {
        val f = dir(th)
        val r = dir(th + PI / 2)
        fun at(along: Double, side: Double) = p.plus(f, along * scale).plus(r, side * scale)
        return listOf(at(-0.5, -0.95), at(0.55, 0.0), at(-0.5, 0.95), at(-1.05, 0.95), at(0.0, 0.0), at(-1.05, -0.95))
    }

    /** Yol üzerinde [s] metredeki konum ve yön (radyan). */
    fun pointAtStation(path: List<LocalPoint>, s: Double): Pair<LocalPoint, Double>? {
        if (path.size < 2) return null
        var acc = 0.0
        for (i in 1 until path.size) {
            val a = path[i - 1]
            val b = path[i]
            val seg = dist(a, b)
            if (seg < 1e-9) continue
            if (acc + seg >= s) {
                val t = ((s - acc) / seg).coerceIn(0.0, 1.0)
                return LocalPoint(a.right + (b.right - a.right) * t, a.forward + (b.forward - a.forward) * t) to
                    atan2(b.right - a.right, b.forward - a.forward)
            }
            acc += seg
        }
        return null
    }

    fun pathLength(path: List<LocalPoint>): Double {
        var acc = 0.0
        for (i in 1 until path.size) acc += dist(path[i - 1], path[i])
        return acc
    }

    /** Akan chevron istasyonları: [startM]'den itibaren [spacingM] aralık, faz (0..1) ile ileri kayar. */
    fun chevronStations(lengthM: Double, spacingM: Double, phase: Double, startM: Double = 5.0, maxM: Double = 120.0): List<Double> {
        val out = ArrayList<Double>()
        if (spacingM <= 0.0) return out
        val end = min(lengthM, maxM)
        var s = startM + (phase - kotlin.math.floor(phase)) * spacingM
        while (s < end) { out += s; s += spacingM }
        return out
    }

    /** Yer düzlemi izdüşümü ([ArProjector.project] ile aynı pinhole; yakın düzlem 0,5 m). */
    fun project(p: LocalPoint, width: Float, height: Float, cam: ArCamera): ScreenPoint? {
        if (p.forward < 0.5 || width <= 0f || height <= 0f) return null
        val focal = (width / 2.0) / tan(Math.toRadians(cam.horizontalFovDeg / 2.0))
        val x = width / 2.0 + focal * (p.right - cam.lateralOffsetM) / p.forward
        val y = height * cam.horizonFraction + focal * cam.heightM / p.forward
        return ScreenPoint(x.toFloat(), y.toFloat())
    }

    private fun line(out: MutableList<LocalPoint>, a: LocalPoint, b: LocalPoint, sampleM: Double, skipFirst: Boolean = false) {
        val len = dist(a, b)
        val n = max(1, (len / sampleM).toInt())
        for (k in (if (skipFirst) 1 else 0)..n) {
            val t = k.toDouble() / n
            out += LocalPoint(a.right + (b.right - a.right) * t, a.forward + (b.forward - a.forward) * t)
        }
    }
}

/** AR üst hapı için kısa Türkçe metin: "45 m • Sağa dönün" (sesli yönlendirmenin cümlesiyle aynı eylem). */
object ArText {
    private val tr = Locale("tr", "TR")

    fun distance(m: Int): String = when {
        m >= 1000 -> String.format(tr, "%.1f km", m / 1000f)
        m >= 100 -> "${(m + 5) / 10 * 10} m"
        else -> "${maxOf(5, (m + 2) / 5 * 5)} m"
    }

    fun pill(ins: HudInstruction, announcer: VoiceAnnouncer = VoiceAnnouncer(turkish = true)): String {
        val action = announcer.action(ins).replaceFirstChar { if (it.isLowerCase()) it.titlecase(tr) else it.toString() }
        return "${distance(ins.distanceMeters)} • $action"
    }
}
