package com.bivaydi.premium.feature.media.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * Düşük gecikmeli prosedürel sentez motoru: TEK ses iş parçacığı, tek mono float [AudioTrack] (cihazın yerel
 * çıkış hızı, yoksa 48 kHz). Ses yalnız uygulamanın medya çıkışından (USAGE_MEDIA) araç içinde çalar; araca hiçbir
 * komut gönderilmez, dış yaya uyarı sesi (AVAS) değişmez.
 *
 * Ses odağı: kalıcı odak İSTENMEZ (müziği durdurmaz); medya/anons/görüşme durumuna göre düzeyi
 * [CabinSoundController] ayarlar. Hedef düzey 0'a inince yumuşakça kısılır, track DURAKLATILIR ve iş parçacığı
 * beklemeye geçer (CPU ≈ 0); [IDLE_EXIT_MS] boyunca sessiz kalırsa track serbest bırakılıp iş parçacığı biter.
 */
class CabinSoundEngine(context: Context) {
    private val app = context.applicationContext
    private val lock = Object()
    @Volatile private var thread: Thread? = null

    @Volatile private var pack: CabinSoundPack = CabinSoundPack.DEFAULT
    @Volatile private var speedNorm = 0f
    @Volatile private var load = 0f
    @Volatile private var targetGain = 0f

    /** Kontrolcünün ~20 Hz çağırdığı güncelleme. [gain] 0..1 (genlik). */
    fun update(pack: CabinSoundPack, speedNorm: Float, load: Float, gain: Float) {
        this.pack = pack
        this.speedNorm = speedNorm.coerceIn(0f, 1f)
        this.load = load.coerceIn(-1f, 1f)
        this.targetGain = gain.coerceIn(0f, 1f)
        if (gain > 0f) ensureThread()
        synchronized(lock) { lock.notifyAll() }
    }

    /** Sesi kapatır ve iş parçacığını bitirir (özellik kapanınca). */
    fun shutdown() {
        targetGain = 0f
        val t: Thread?
        synchronized(this) {
            t = thread
            thread = null
        }
        synchronized(lock) { lock.notifyAll() }
        t?.join(300)
    }

    @Synchronized
    private fun ensureThread() {
        if (thread?.isAlive == true) return
        val t = Thread(::loop, "bivaydi-cabin-sound")
        thread = t // önce ata, sonra başlat: döngü `thread === me` ile kendini tanır
        t.start()
    }

    private fun loop() {
        val me = Thread.currentThread()
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
        val am = app.getSystemService(AudioManager::class.java)
        val sr = am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.takeIf { it in 22_050..96_000 } ?: 48_000
        val fpb = am?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()?.takeIf { it in 32..4096 } ?: 256
        val block = blockFrames(sr, fpb)
        val track = buildTrack(sr, block) ?: run { synchronized(this) { if (thread === me) thread = null }; return }
        val buf = FloatArray(block)
        var voice = pack.newVoice(sr)
        var gain = 0f
        var playing = false
        var idleSince = SystemClock.elapsedRealtime()
        val maxStep = block / (sr * FADE_S)
        try {
            while (thread === me) {
                val want = pack
                val swapping = want != voice.pack
                val goal = if (swapping) 0f else targetGain
                if (goal <= 0f && gain <= 0f) {
                    if (swapping) { voice = want.newVoice(sr); continue }
                    if (playing) {
                        track.pause(); track.flush(); playing = false
                        idleSince = SystemClock.elapsedRealtime()
                    }
                    if (SystemClock.elapsedRealtime() - idleSince > IDLE_EXIT_MS) break
                    synchronized(lock) { if (thread === me && targetGain <= 0f) lock.wait(1_000) }
                    continue
                }
                if (!playing) { track.play(); playing = true }
                val g0 = gain
                val g1 = moveTowards(g0, goal, maxStep)
                voice.render(buf, block, speedNorm, load)
                val inv = 1f / block
                for (i in 0 until block) {
                    val g = g0 + (g1 - g0) * (i * inv)
                    buf[i] = softClip((buf[i] * g).toDouble()).toFloat()
                }
                gain = g1
                if (track.write(buf, 0, block, AudioTrack.WRITE_BLOCKING) < 0) break
            }
        } catch (t: Throwable) {
            Log.w(TAG, "sentez durdu: ${t.javaClass.simpleName}")
        } finally {
            runCatching { track.pause(); track.flush() }
            track.release()
            synchronized(this) { if (thread === me) thread = null }
        }
    }

    private fun buildTrack(sr: Int, block: Int): AudioTrack? = runCatching {
        val min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val bytes = maxOf(min, block * 4 * 3)
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    // Kendi çıkışımızı medya algısından ayırmak için işaret (bkz. AudioEnvironmentProbe).
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
            .takeIf { it.state == AudioTrack.STATE_INITIALIZED }
    }.getOrNull()

    companion object {
        private const val TAG = "CabinSound"
        const val FADE_S = 0.08f
        const val IDLE_EXIT_MS = 30_000L

        /** Blok: cihazın tampon boyunun katı, en az ~5 ms. */
        fun blockFrames(sampleRate: Int, framesPerBuffer: Int): Int {
            val minFrames = sampleRate / 200
            val n = (minFrames + framesPerBuffer - 1) / framesPerBuffer
            return framesPerBuffer * n.coerceAtLeast(1)
        }

        fun moveTowards(from: Float, to: Float, maxStep: Float): Float =
            if (to > from) minOf(to, from + maxStep) else maxOf(to, from - maxStep)
    }
}
