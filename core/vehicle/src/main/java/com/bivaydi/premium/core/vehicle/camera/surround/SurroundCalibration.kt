package com.bivaydi.premium.core.vehicle.camera.surround

import android.content.Context
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bir kameranın kalibrasyonu. Konum araç koordinatlarında (m; +X ileri, +Y sol, +Z yukarı, orijin araç ortası zemin).
 * Yönelim: [yawDeg] kameranın baktığı yön (0 ileri, 90 sol, 180 geri, -90 sağ), [pitchDeg] aşağı eğim (+ aşağı).
 * İç model: OpenCV balıkgözü (eşuzaklık) θd = θ(1 + k1θ² + k2θ⁴ + k3θ⁶ + k4θ⁸).
 * [focal] = görüntü GENİŞLİĞİ oranı / radyan (piksel bağımsız); gerçek odak = focal / [strength].
 */
data class SurroundCameraCalib(
    val xM: Float,
    val yM: Float,
    val heightM: Float,
    val yawDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float = 0f,
    val focal: Float = DEFAULT_FOCAL,
    val cx: Float = 0.5f,
    val cy: Float = 0.5f,
    val k1: Float = 0f,
    val k2: Float = 0f,
    val k3: Float = 0f,
    val k4: Float = 0f,
    /** Balıkgözü gücü (kaydırıcı): büyük = daha geniş açı (görüntü daha çok sıkışık). */
    val strength: Float = 1f,
    /** Görüntü yatay aynalı mı (geri görüş kameraları çoğu zaman aynalı verir). */
    val flipX: Boolean = false,
    /** Bu açıdan (optik eksenden) büyük ışınlar geçersiz sayılır. */
    val maxThetaDeg: Float = 98f,
) {
    val effectiveFocal: Float get() = focal / strength.coerceIn(0.3f, 3f)

    companion object {
        /** 190° balıkgözünün görüntü dairesi genişliğe sığar: 0.5 / (95° rad). */
        const val DEFAULT_FOCAL = 0.30f
    }
}

/**
 * 360° kalibrasyonu. Varsayılanlar ~4,8 m SUV içindir (BYD Seal U: 4,785 × 1,890 m); gerçek montaj
 * değerleri DOĞRULANMAMIŞTIR, kullanıcı Kalibrasyon ekranında düzeltir.
 */
data class SurroundCalibration(
    val lengthM: Float = 4.785f,
    val widthM: Float = 1.89f,
    /** Kâsenin düz zemin yarıçapı (m). */
    val flatRadiusM: Float = 5.5f,
    val maxRadiusM: Float = 14f,
    val wallHeightM: Float = 4f,
    /** Kâse X yönünde bu oranla uzatılır (araç uzun). */
    val ellipseX: Float = 1.25f,
    /** Dikiş yumuşatma bandı (derece). */
    val featherDeg: Float = 14f,
    /** Sıra: [SurroundPosition.ordinal]. */
    val cameras: List<SurroundCameraCalib> = DEFAULT_CAMERAS,
) {
    fun camera(p: SurroundPosition): SurroundCameraCalib = cameras[p.ordinal]
    fun withCamera(p: SurroundPosition, c: SurroundCameraCalib): SurroundCalibration =
        copy(cameras = cameras.toMutableList().also { it[p.ordinal] = c })

    companion object {
        val DEFAULT_CAMERAS = listOf(
            // Ön: ızgara/logo altı, alçak, hafif aşağı
            SurroundCameraCalib(xM = 2.35f, yM = 0f, heightM = 0.65f, yawDeg = 0f, pitchDeg = 30f),
            // Arka: bagaj kapağı plaka üstü
            SurroundCameraCalib(xM = -2.35f, yM = 0f, heightM = 1.00f, yawDeg = 180f, pitchDeg = 35f),
            // Sol: dış ayna altı, çoğunlukla aşağı bakar
            SurroundCameraCalib(xM = 0.85f, yM = 1.02f, heightM = 1.05f, yawDeg = 90f, pitchDeg = 60f),
            // Sağ
            SurroundCameraCalib(xM = 0.85f, yM = -1.02f, heightM = 1.05f, yawDeg = -90f, pitchDeg = 60f),
        )
        fun defaults() = SurroundCalibration()
    }
}

/**
 * Kalibrasyondan izdüşüm. Kâse parçacık gölgelendiricisi ([SurroundShaders]) bu matematiğin AYNISINI yapar;
 * Kotlin sürümü testler, pozlama örnek noktaları ve simülasyon görüntüsü üretimi içindir.
 */
object SurroundProjection {
    /** Kamera tabanı (araç koordinatlarında): r = görüntü sağı, d = görüntü aşağısı, f = optik eksen, c = merkez. */
    class Basis(val r: FloatArray, val d: FloatArray, val f: FloatArray, val c: FloatArray)

    fun basis(cal: SurroundCameraCalib): Basis {
        val yaw = Math.toRadians(cal.yawDeg.toDouble())
        val pitch = Math.toRadians(cal.pitchDeg.toDouble())
        val roll = Math.toRadians(cal.rollDeg.toDouble())
        val f = doubleArrayOf(cos(pitch) * cos(yaw), cos(pitch) * sin(yaw), -sin(pitch))
        val r0 = doubleArrayOf(sin(yaw), -cos(yaw), 0.0)
        // d0 = f × r0
        val d0 = doubleArrayOf(
            f[1] * r0[2] - f[2] * r0[1],
            f[2] * r0[0] - f[0] * r0[2],
            f[0] * r0[1] - f[1] * r0[0],
        )
        val cr = cos(roll); val sr = sin(roll)
        val r = FloatArray(3) { (r0[it] * cr + d0[it] * sr).toFloat() }
        val d = FloatArray(3) { (d0[it] * cr - r0[it] * sr).toFloat() }
        return Basis(r, d, FloatArray(3) { f[it].toFloat() }, floatArrayOf(cal.xM, cal.yM, cal.heightM))
    }

    /**
     * Araç noktası → görüntü (u sağa, v aşağı; 0..1). [aspect] = görüntü genişlik/yükseklik.
     * Kamera görmüyorsa null.
     */
    fun project(cal: SurroundCameraCalib, b: Basis, aspect: Float, px: Float, py: Float, pz: Float): FloatArray? {
        val qx = px - b.c[0]; val qy = py - b.c[1]; val qz = pz - b.c[2]
        val x = b.r[0] * qx + b.r[1] * qy + b.r[2] * qz
        val y = b.d[0] * qx + b.d[1] * qy + b.d[2] * qz
        val z = b.f[0] * qx + b.f[1] * qy + b.f[2] * qz
        val rr = sqrt(x * x + y * y)
        val th = atan2(rr, z)
        if (th > Math.toRadians(cal.maxThetaDeg.toDouble()).toFloat()) return null
        val t2 = th * th
        val thd = th * (1f + t2 * (cal.k1 + t2 * (cal.k2 + t2 * (cal.k3 + t2 * cal.k4))))
        val s = if (rr > 1e-6f) thd / rr else 0f
        val fo = cal.effectiveFocal
        var u = cal.cx + fo * x * s
        val v = cal.cy + fo * aspect * y * s
        if (cal.flipX) u = 1f - u
        if (u < 0f || u > 1f || v < 0f || v > 1f) return null
        return floatArrayOf(u, v)
    }

    /** Görüntü noktası → araç koordinatlarında birim ışın yönü (simülasyon görüntüsü üretmek için). */
    fun unproject(cal: SurroundCameraCalib, b: Basis, aspect: Float, u0: Float, v: Float): FloatArray {
        val u = if (cal.flipX) 1f - u0 else u0
        val fo = cal.effectiveFocal
        val xd = (u - cal.cx) / fo
        val yd = (v - cal.cy) / (fo * aspect)
        val thd = sqrt(xd * xd + yd * yd)
        // θd(θ) çözümü: Newton (k = 0 ise tek adımda θ = θd)
        var th = thd
        repeat(6) {
            val t2 = th * th
            val g = th * (1f + t2 * (cal.k1 + t2 * (cal.k2 + t2 * (cal.k3 + t2 * cal.k4)))) - thd
            val dg = 1f + t2 * (3f * cal.k1 + t2 * (5f * cal.k2 + t2 * (7f * cal.k3 + t2 * 9f * cal.k4)))
            if (abs(dg) > 1e-6f) th -= g / dg
        }
        val sinT = sin(th); val cosT = cos(th)
        val cx = if (thd > 1e-7f) xd / thd else 0f
        val cy = if (thd > 1e-7f) yd / thd else 0f
        val lx = sinT * cx; val ly = sinT * cy; val lz = cosT
        return FloatArray(3) { b.r[it] * lx + b.d[it] * ly + b.f[it] * lz }
    }

    /** Ön köşe açısı: araç ortasından ön-sol köşeye azimut (rad). Dikişler bu açılardan geçer. */
    fun cornerAngle(cal: SurroundCalibration): Float = atan2(cal.widthM / 2f, cal.lengthM / 2f)

    /** Kamera başına bölge (merkez açı, yarı genişlik) — rad. Sıra: ön, arka, sol, sağ. */
    fun sectors(cal: SurroundCalibration): Array<FloatArray> {
        val c = cornerAngle(cal)
        val side = (PI / 2).toFloat() - c
        return arrayOf(
            floatArrayOf(0f, c),
            floatArrayOf(PI.toFloat(), c),
            floatArrayOf((PI / 2).toFloat(), side),
            floatArrayOf((-PI / 2).toFloat(), side),
        )
    }

    fun wrapAngle(a: Float): Float {
        val twoPi = (2 * PI).toFloat()
        return a - twoPi * floor((a + PI.toFloat()) / twoPi)
    }

    /** Bölge ağırlıkları (doğrusal rampa; komşu iki rampanın toplamı 1). Gölgelendiricinin aynısı. */
    fun sectorWeights(cal: SurroundCalibration, px: Float, py: Float): FloatArray {
        val phi = atan2(py, px)
        val feather = Math.toRadians(cal.featherDeg.toDouble()).toFloat().coerceAtLeast(1e-3f)
        return FloatArray(4) { i ->
            val s = sectors(cal)[i]
            val d = abs(wrapAngle(phi - s[0]))
            ((s[1] - d) / feather + 0.5f).coerceIn(0f, 1f)
        }
    }

    /** Komşu çiftler (pozlama eşitleme ve dikiş örnekleri): (a, b, dikiş azimutu). */
    fun seams(cal: SurroundCalibration): List<Triple<Int, Int, Float>> {
        val c = cornerAngle(cal)
        val p = PI.toFloat()
        return listOf(
            Triple(SurroundPosition.FRONT.ordinal, SurroundPosition.LEFT.ordinal, c),
            Triple(SurroundPosition.FRONT.ordinal, SurroundPosition.RIGHT.ordinal, -c),
            Triple(SurroundPosition.REAR.ordinal, SurroundPosition.LEFT.ordinal, p - c),
            Triple(SurroundPosition.REAR.ordinal, SurroundPosition.RIGHT.ordinal, -(p - c)),
        )
    }

    /** Dikiş yakınındaki zemin örnek noktaları (x, y). */
    fun seamSamplePoints(seamAngle: Float): List<FloatArray> = buildList {
        for (r in floatArrayOf(3.0f, 3.8f, 4.6f)) for (da in floatArrayOf(-4f, 0f, 4f)) {
            val a = seamAngle + Math.toRadians(da.toDouble()).toFloat()
            add(floatArrayOf(r * cos(a), r * sin(a)))
        }
    }
}

/** Kalıcı kalibrasyon + kamera eşlemesi (kendi SharedPreferences dosyası: "bivaydi_surround"). */
class SurroundStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_surround", Context.MODE_PRIVATE)

    fun loadCalibration(): SurroundCalibration {
        val d = SurroundCalibration.defaults()
        val cams = SurroundPosition.entries.map { p ->
            val c = d.camera(p)
            val k = p.key
            c.copy(
                xM = prefs.getFloat("${k}_x", c.xM),
                yM = prefs.getFloat("${k}_y", c.yM),
                heightM = prefs.getFloat("${k}_h", c.heightM),
                yawDeg = prefs.getFloat("${k}_yaw", c.yawDeg),
                pitchDeg = prefs.getFloat("${k}_pitch", c.pitchDeg),
                rollDeg = prefs.getFloat("${k}_roll", c.rollDeg),
                focal = prefs.getFloat("${k}_focal", c.focal),
                cx = prefs.getFloat("${k}_cx", c.cx),
                cy = prefs.getFloat("${k}_cy", c.cy),
                k1 = prefs.getFloat("${k}_k1", c.k1),
                k2 = prefs.getFloat("${k}_k2", c.k2),
                k3 = prefs.getFloat("${k}_k3", c.k3),
                k4 = prefs.getFloat("${k}_k4", c.k4),
                strength = prefs.getFloat("${k}_strength", c.strength),
                flipX = prefs.getBoolean("${k}_flip", c.flipX),
            )
        }
        return d.copy(featherDeg = prefs.getFloat("feather", d.featherDeg), cameras = cams)
    }

    fun saveCalibration(cal: SurroundCalibration) {
        val e = prefs.edit()
        SurroundPosition.entries.forEach { p ->
            val c = cal.camera(p); val k = p.key
            e.putFloat("${k}_x", c.xM).putFloat("${k}_y", c.yM).putFloat("${k}_h", c.heightM)
                .putFloat("${k}_yaw", c.yawDeg).putFloat("${k}_pitch", c.pitchDeg).putFloat("${k}_roll", c.rollDeg)
                .putFloat("${k}_focal", c.focal).putFloat("${k}_cx", c.cx).putFloat("${k}_cy", c.cy)
                .putFloat("${k}_k1", c.k1).putFloat("${k}_k2", c.k2).putFloat("${k}_k3", c.k3).putFloat("${k}_k4", c.k4)
                .putFloat("${k}_strength", c.strength).putBoolean("${k}_flip", c.flipX)
        }
        e.putFloat("feather", cal.featherDeg).apply()
    }

    fun resetCalibration() {
        val e = prefs.edit()
        prefs.all.keys.filter { key -> SurroundPosition.entries.any { key.startsWith(it.key + "_") } || key == "feather" }
            .forEach { e.remove(it) }
        e.apply()
    }

    /** Kamera eşlemesi; varsayılan BOŞ: hangi kimliğin hangi kamera olduğu doğrulanmadığı için kullanıcı seçer. */
    fun loadAssignment(): Map<SurroundPosition, CameraRef> =
        SurroundPosition.entries.mapNotNull { p -> CameraRef.parse(prefs.getString("assign_${p.key}", null))?.let { p to it } }.toMap()

    fun saveAssignment(p: SurroundPosition, ref: CameraRef?) {
        prefs.edit().putString("assign_${p.key}", ref?.encode() ?: "").apply()
    }

    var gyroStabilization: Boolean
        get() = prefs.getBoolean("gyro", false)
        set(v) { prefs.edit().putBoolean("gyro", v).apply() }

    var forceSimulation: Boolean
        get() = prefs.getBoolean("force_sim", false)
        set(v) { prefs.edit().putBoolean("force_sim", v).apply() }
}
