package com.bivaydi.premium.feature.media.sound

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Kabin ses paketleri. Hepsi bivaydi'ye özgü, gerçek zamanlı sentezlenir (APK'da ses dosyası yok).
 * Girdi: [speedNorm] 0..1 (0..[MAX_KMH] km/s) ve [load] -1..1 (+ hızlanma/güç, − yavaşlama/rejenerasyon).
 */
enum class CabinSoundPack(val id: String, val title: String, val blurb: String) {
    SCIFI("scifi", "Bilim kurgu uğultusu", "Hızla yükselen elektrikli uğultu; gaza basınca parlak titreşim"),
    V8("v8", "V8 benzeri gürleme", "Sanal 6 vitesli, düzensiz ateşlemeli derin gürleme"),
    JET("jet", "Jet türbini", "Gecikmeyle dolanan türbin ıslığı ve hava uğultusu"),
    CALM("calm", "Sakin yumuşak ton", "Hıza göre hafifçe yükselen yumuşak, nefes alan ton"),
    ;

    fun newVoice(sampleRate: Int): SoundVoice = when (this) {
        SCIFI -> SciFiVoice(sampleRate.toDouble())
        V8 -> V8Voice(sampleRate.toDouble())
        JET -> JetVoice(sampleRate.toDouble())
        CALM -> CalmVoice(sampleRate.toDouble())
    }

    companion object {
        const val MAX_KMH = 180f
        val DEFAULT = SCIFI
        fun byId(id: String?): CabinSoundPack = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** Bir paketin ses üreteci. Çıkış kabaca [-1, 1]; ana ses düzeyi ve yumuşak kırpma motorda uygulanır. */
interface SoundVoice {
    val pack: CabinSoundPack
    fun render(out: FloatArray, frames: Int, speedNorm: Float, load: Float)
}

// ---------------------------------------------------------------------------------------------------------------

/** İki hafif ayrık osilatör + FM; yük arttıkça modülasyon indeksi ve parlaklık artar. */
internal class SciFiVoice(private val sr: Double) : SoundVoice {
    override val pack = CabinSoundPack.SCIFI
    private val freq = Smoother(0.18, sr, 48.0)
    private val loadS = Smoother(0.12, sr)
    private val p1 = Phase()
    private val p2 = Phase()
    private val pm = Phase()
    private val shimmer = Phase()
    private val trem = Phase()
    private val lp = OnePoleLowpass(sr, 2000.0)
    private val dc = DcBlocker(sr)

    override fun render(out: FloatArray, frames: Int, speedNorm: Float, load: Float) {
        val s = speedNorm.toDouble().coerceIn(0.0, 1.0)
        val l = load.toDouble().coerceIn(-1.0, 1.0)
        val target = 48.0 + 260.0 * s.pow(0.8) + 35.0 * l
        lp.setCutoff(900.0 + 3500.0 * max(l, 0.0) + 1200.0 * s)
        val tremHz = 3.0 + 9.0 * s
        val shimmerMul = if (l < 0) 3.0 else 4.0
        for (i in 0 until frames) {
            val f = freq.next(target)
            val ld = loadS.next(l)
            val index = 0.6 + 2.2 * abs(ld)
            val m = sin(TAU * pm.step(f * 0.5, sr))
            val a = p1.step(f, sr)
            val b = p2.step(f * 1.007, sr)
            val c1 = sin(TAU * a + index * m) + 0.35 * sin(2.0 * TAU * a)
            val c2 = sin(TAU * b + 0.5 * index * m)
            val sh = 0.08 * s * sin(TAU * shimmer.step(f * shimmerMul, sr))
            val tr = 1.0 - 0.15 * (0.5 + 0.5 * sin(TAU * trem.step(tremHz, sr)))
            val level = 0.30 + 0.30 * abs(ld) + 0.15 * s
            out[i] = (dc.process(lp.process((c1 + c2) * 0.35 + sh)) * tr * level).toFloat()
        }
    }
}

/**
 * Sanal vites kutusu: hızdan devir (rpm) üretir. Yük arttıkça daha geç vites büyütür (spor hissi).
 * Saf mantık, birim testli.
 */
class VirtualGearbox(private val rpmPerKmh: DoubleArray = doubleArrayOf(110.0, 68.0, 47.0, 36.0, 29.0, 24.0)) {
    var gear = 0
        private set

    fun rpm(speedKmh: Double, load: Double): Double {
        val v = speedKmh.coerceAtLeast(0.0)
        val push = load.coerceIn(0.0, 1.0)
        val upshift = 2600.0 + 3200.0 * push
        while (gear < rpmPerKmh.lastIndex && v * rpmPerKmh[gear] > upshift) gear++
        while (gear > 0 && v * rpmPerKmh[gear] < DOWNSHIFT_RPM) gear--
        return (v * rpmPerKmh[gear]).coerceIn(IDLE_RPM, REDLINE_RPM)
    }

    companion object {
        const val IDLE_RPM = 800.0
        const val REDLINE_RPM = 6500.0
        const val DOWNSHIFT_RPM = 1500.0
    }
}

/** Düzensiz genlikli ateşleme darbeleri + yarım dereceli alt ton; yükle açılan süzgeç. */
internal class V8Voice(private val sr: Double) : SoundVoice {
    override val pack = CabinSoundPack.V8
    private val gearbox = VirtualGearbox()
    private val rpmS = Smoother(0.10, sr, VirtualGearbox.IDLE_RPM)
    private val loadS = Smoother(0.15, sr)
    private val firing = Phase()
    private val half = Phase()
    private val lp1 = OnePoleLowpass(sr, 400.0)
    private val lp2 = OnePoleLowpass(sr, 400.0)
    private val dc = DcBlocker(sr)
    private val noise = Noise(0x1F2E3D4C)
    private var event = 0

    override fun render(out: FloatArray, frames: Int, speedNorm: Float, load: Float) {
        val l = load.toDouble().coerceIn(-1.0, 1.0)
        val speedKmh = speedNorm.toDouble().coerceIn(0.0, 1.0) * CabinSoundPack.MAX_KMH
        val target = gearbox.rpm(speedKmh, l)
        val push = max(l, 0.0)
        val cutoff = 180.0 + 900.0 * push + target / 6000.0 * 600.0
        lp1.setCutoff(cutoff)
        lp2.setCutoff(cutoff * 1.6)
        for (i in 0 until frames) {
            val rpm = rpmS.next(target)
            val ld = loadS.next(l)
            val pushS = max(ld, 0.0)
            val ph = firing.step(rpm / 60.0 * 4.0, sr) // 8 silindir / 2 tur → turda 4 ateşleme
            if (firing.wrapped) event = (event + 1) and 7
            val env = exp(-ph * 6.0)
            val pulse = env * FIRING_AMPS[event] - 0.17
            val sub = 0.3 * sin(TAU * half.step(rpm / 60.0 * 2.0, sr))
            val hiss = noise.next() * env * (0.08 + 0.25 * pushS)
            val body = lp2.process(lp1.process(pulse + hiss)) * 2.2 + sub
            val level = 0.40 + 0.45 * pushS + 0.10 * (rpm / VirtualGearbox.REDLINE_RPM)
            out[i] = (dc.process(body) * level).toFloat()
        }
    }

    private companion object {
        /** Çapraz düzlemli krank hissi veren, eşit olmayan ateşleme genlikleri (özgün desen). */
        val FIRING_AMPS = doubleArrayOf(1.0, 0.72, 0.9, 0.6, 1.0, 0.82, 0.66, 0.94)
    }
}

/** Gecikmeli dolanan türbin (N1): ıslık + bant geçirilmiş hava gürültüsü + alçak gürleme. */
internal class JetVoice(private val sr: Double) : SoundVoice {
    override val pack = CabinSoundPack.JET
    private val upA = 1.0 - exp(-1.0 / (1.4 * sr))
    private val downA = 1.0 - exp(-1.0 / (2.6 * sr))
    private var spool = 0.2
    private val loadS = Smoother(0.2, sr)
    private val whine = Phase()
    private val whine2 = Phase()
    private val roar = Svf(sr)
    private val rumble = OnePoleLowpass(sr, 120.0)
    private val dc = DcBlocker(sr)
    private val noise = Noise(0x6A09E667)

    /** Son blok sonundaki dolanma oranı (0..1); test/arayüz için. */
    val spoolLevel: Double get() = spool

    override fun render(out: FloatArray, frames: Int, speedNorm: Float, load: Float) {
        val s = speedNorm.toDouble().coerceIn(0.0, 1.0)
        val l = load.toDouble().coerceIn(-1.0, 1.0)
        val target = (0.22 + 0.55 * s + 0.30 * max(l, 0.0) - 0.08 * max(-l, 0.0)).coerceIn(0.15, 1.0)
        roar.set(150.0 + 1800.0 * spool, 0.8)
        for (i in 0 until frames) {
            spool += (target - spool) * (if (target > spool) upA else downA)
            val ld = loadS.next(l)
            val fw = 500.0 + 2800.0 * spool
            val w = sin(TAU * whine.step(fw, sr)) * (0.10 + 0.22 * spool) +
                sin(TAU * whine2.step(fw * 1.98, sr)) * 0.06 * spool
            val n = noise.next()
            roar.process(n)
            val air = roar.band * (0.15 + 0.6 * spool) * (0.6 + 0.4 * max(ld, 0.0))
            val low = rumble.process(n) * 1.6 * spool
            out[i] = (dc.process(w + air + low)).toFloat()
        }
    }
}

/** Kök + beşli + oktav sinüsleri; yavaş nefes alan genlik, yumuşak süzgeç. Uzun yolda yorucu olmayan ses. */
internal class CalmVoice(private val sr: Double) : SoundVoice {
    override val pack = CabinSoundPack.CALM
    private val freq = Smoother(0.6, sr, 98.0)
    private val loadS = Smoother(0.5, sr)
    private val root = Phase()
    private val fifth = Phase()
    private val octave = Phase()
    private val breath = Phase()
    private val lp = OnePoleLowpass(sr, 1200.0)

    override fun render(out: FloatArray, frames: Int, speedNorm: Float, load: Float) {
        val s = speedNorm.toDouble().coerceIn(0.0, 1.0)
        val l = load.toDouble().coerceIn(-1.0, 1.0)
        val target = 98.0 * 2.0.pow(1.3 * s) + 6.0 * l
        for (i in 0 until frames) {
            val f = freq.next(target)
            val ld = loadS.next(l)
            val tone = sin(TAU * root.step(f, sr)) + 0.35 * sin(TAU * fifth.step(f * 1.5, sr)) +
                0.12 * sin(TAU * octave.step(f * 2.0, sr))
            val b = 0.85 + 0.15 * sin(TAU * breath.step(0.15, sr))
            val level = 0.22 + 0.20 * s + 0.15 * max(ld, 0.0)
            out[i] = (lp.process(tone) * 0.6 * b * level).toFloat()
        }
    }
}
