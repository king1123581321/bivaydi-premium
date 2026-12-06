package com.bivaydi.premium.core.vehicle.camera.surround

import com.bivaydi.premium.core.vehicle.model.Gear
import kotlin.math.abs
import kotlin.math.exp

enum class SurroundPreset(val label: String) {
    BIRDS_EYE("Kuşbakışı"),
    REAR("Arka"),
    FRONT("Ön"),
    FREE("Serbest"),
}

/** Sanal kamera duruşu: hedef çevresinde yörünge. [yawDeg] gözün azimutu (0 = aracın önünde), [pitchDeg] yükseliş. */
data class OrbitPose(val yawDeg: Float, val pitchDeg: Float, val distanceM: Float, val targetX: Float) {
    companion object {
        /** Kuşbakışı: arkadan, neredeyse dik; ekranın üstü aracın önü. */
        val BIRDS_EYE = OrbitPose(180f, 88f, 9.5f, 0f)
        /** Geri manevra: önden-yukarıdan arkaya bakış. */
        val REAR = OrbitPose(0f, 38f, 7.5f, -2.4f)
        /** İleri manevra: arkadan-yukarıdan öne bakış. */
        val FRONT = OrbitPose(180f, 32f, 7.0f, 2.4f)

        fun of(p: SurroundPreset, current: OrbitPose): OrbitPose = when (p) {
            SurroundPreset.BIRDS_EYE -> BIRDS_EYE
            SurroundPreset.REAR -> REAR
            SurroundPreset.FRONT -> FRONT
            SurroundPreset.FREE -> current
        }
    }
}

/**
 * Kritik sönümlü yay (aşma yok, koşulsuz kararlı): kapalı form çözümü.
 * x(t) = g + (y0 + (v0 + ω·y0)·t)·e^(−ωt)
 */
class CriticallyDampedSpring(var value: Float, var omega: Float = 7f) {
    var velocity: Float = 0f
        private set

    fun step(goal: Float, dt: Float): Float {
        if (dt <= 0f) return value
        val y = value - goal
        val e = exp(-omega * dt)
        val tmp = velocity + omega * y
        value = goal + (y + tmp * dt) * e
        velocity = (velocity - omega * tmp * dt) * e
        return value
    }

    fun snap(v: Float) { value = v; velocity = 0f }
}

/**
 * Sanal kameranın yörüngesi: dokunma (sürükle / iki parmak yakınlaştır) + hazır ayarlar.
 * Yaylarla yumuşatılır; araç dururken (< 1 km/s) küçük farklar ölü bölgede sabitlenir — görüntü kıpırdamaz.
 * İş parçacığı güvenli: girişler UI'dan, [step] GL iş parçacığından.
 */
class OrbitCameraController(initial: OrbitPose = OrbitPose.BIRDS_EYE) {
    private val lock = Any()
    private var goal = initial
    private val yaw = CriticallyDampedSpring(initial.yawDeg)
    private val pitch = CriticallyDampedSpring(initial.pitchDeg)
    private val dist = CriticallyDampedSpring(initial.distanceM)
    private val tx = CriticallyDampedSpring(initial.targetX)

    @Volatile var preset: SurroundPreset = SurroundPreset.BIRDS_EYE
        private set

    fun setPreset(p: SurroundPreset) = synchronized(lock) {
        preset = p
        goal = OrbitPose.of(p, goal)
    }

    /** Sürükleme (piksel). Serbest moda geçer. */
    fun drag(dxPx: Float, dyPx: Float, degPerPx: Float = 0.25f) = synchronized(lock) {
        preset = SurroundPreset.FREE
        goal = goal.copy(
            yawDeg = goal.yawDeg - dxPx * degPerPx,
            pitchDeg = (goal.pitchDeg + dyPx * degPerPx).coerceIn(MIN_PITCH, MAX_PITCH),
        )
    }

    /** İki parmak: [scale] > 1 yaklaştırır. */
    fun zoom(scale: Float) = synchronized(lock) {
        if (scale <= 0f) return@synchronized
        preset = SurroundPreset.FREE
        goal = goal.copy(distanceM = (goal.distanceM / scale).coerceIn(MIN_DIST, MAX_DIST))
    }

    fun goalPose(): OrbitPose = synchronized(lock) { goal }

    /** Bir kare ilerletir; [speedKmh] < 1 ise ölü bölge uygulanır. */
    fun step(dt: Float, speedKmh: Float): OrbitPose = synchronized(lock) {
        val d = dt.coerceIn(0f, 0.1f)
        // Açı sarması: hedefi mevcut değere en yakın eşdeğere taşı.
        var gy = goal.yawDeg
        while (gy - yaw.value > 180f) gy -= 360f
        while (gy - yaw.value < -180f) gy += 360f
        yaw.step(gy, d); pitch.step(goal.pitchDeg, d); dist.step(goal.distanceM, d); tx.step(goal.targetX, d)
        if (speedKmh < 1f) {
            deadband(yaw, gy, 0.15f); deadband(pitch, goal.pitchDeg, 0.15f)
            deadband(dist, goal.distanceM, 0.01f); deadband(tx, goal.targetX, 0.01f)
        }
        // Yaw değerini sınırlı tut (yay sürekliliği bozulmadan).
        if (yaw.value > 540f || yaw.value < -540f) {
            val w = ((yaw.value % 360f) + 360f) % 360f
            goal = goal.copy(yawDeg = ((goal.yawDeg % 360f) + 360f) % 360f)
            yaw.snap(w)
        }
        OrbitPose(yaw.value, pitch.value.coerceIn(MIN_PITCH, MAX_PITCH), dist.value, tx.value)
    }

    private fun deadband(s: CriticallyDampedSpring, g: Float, eps: Float) {
        if (abs(s.value - g) < eps && abs(s.velocity) < eps * 4f) s.snap(g)
    }

    companion object {
        const val MIN_PITCH = 8f
        const val MAX_PITCH = 88f
        const val MIN_DIST = 3f
        const val MAX_DIST = 11f
    }
}

/**
 * Canlı 360° yalnız vites P ya da R iken (sahibinin kararı, 2026-12-06). Vites gerçek bir kaynaktan
 * (OverDrive / CarPropertyManager) gelmeli; demo vitesine güvenilmez. Hız eşiği yok.
 */
class SurroundSafetyGate {
    var allowed: Boolean = false
        private set

    @Suppress("UNUSED_PARAMETER")
    fun update(speedKmh: Float, gear: Gear, gearTrusted: Boolean): Boolean {
        allowed = com.bivaydi.premium.core.vehicle.SafetyOverride.allLocksOff || (gearTrusted && (gear == Gear.P || gear == Gear.R))
        return allowed
    }
}
