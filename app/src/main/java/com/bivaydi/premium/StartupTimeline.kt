package com.bivaydi.premium

import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Açılış ölçümü ve kademeli başlatma (yalnız uygulama içi; araca komut yok).
 *
 * Ölçüm: her bölüm `Trace` (systrace/Perfetto'da "bivaydi.*") + logcat `BivaydiStartup` satırı; süreler süreç
 * başlangıcından (Process.getStartElapsedRealtime) itibaren ms. İlk kare MainActivity'den [firstFrame] ile işaretlenir.
 * Araçta: `adb logcat -s BivaydiStartup` (bkz. docs/performance.md).
 *
 * Kademeli başlatma: ilk karede gerekmeyen servisler [scheduleDeferred] ile ana iş parçacığı boşalınca (ilk kare
 * çizildikten sonra) ya da en geç [FALLBACK_MS]'de, her biri ayrı mesajda [STEP_GAP_MS] arayla başlatılır —
 * böylece hiçbiri ilk kareyi ya da birbirini geciktirmez.
 */
object StartupTimeline {
    private const val TAG = "BivaydiStartup"
    private const val FALLBACK_MS = 2_500L
    private const val STEP_GAP_MS = 120L

    private val processStart: Long = runCatching { Process.getStartElapsedRealtime() }.getOrDefault(SystemClock.elapsedRealtime())
    private val main = Handler(Looper.getMainLooper())
    private val deferredStarted = AtomicBoolean(false)
    private val firstFrameLogged = AtomicBoolean(false)
    private val lines = ArrayList<String>()

    /** Süreç başlangıcından beri ms. */
    fun sinceStartMs(): Long = SystemClock.elapsedRealtime() - processStart

    /** Bölümü ölç: Trace + süre. İstisnalar yutulmaz (çağıran runCatching ile sarar). */
    inline fun <T> section(name: String, block: () -> T): T {
        val t0 = SystemClock.elapsedRealtimeNanos()
        Trace.beginSection(("bivaydi." + name).take(127))
        try {
            return block()
        } finally {
            Trace.endSection()
            record(name, (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000.0)
        }
    }

    fun record(name: String, durationMs: Double) {
        val line = "%-26s %7.1f ms  (süreç +%d ms)".format(name, durationMs, sinceStartMs())
        synchronized(lines) { if (lines.size < 80) lines += line }
        Log.i(TAG, line)
    }

    /** MainActivity'nin ilk karesi çizildiğinde. */
    fun firstFrame() {
        if (!firstFrameLogged.compareAndSet(false, true)) return
        val line = "İLK KARE: süreç +${sinceStartMs()} ms"
        synchronized(lines) { lines += line }
        Log.i(TAG, line)
    }

    /** Tanılama için (ör. Uzaktan Tanılama raporu): şimdiye kadarki satırlar. */
    fun report(): String = synchronized(lines) { lines.joinToString("\n") }

    /**
     * [steps] sırayla, ana iş parçacığı ilk kez boşalınca (ya da en geç [FALLBACK_MS]) başlatılır. Bir kez çalışır.
     * Her adım kendi mesajında: arada kare çizilebilir.
     */
    fun scheduleDeferred(steps: List<Pair<String, () -> Unit>>) {
        val kick = Runnable { runSteps(steps) }
        main.postDelayed(kick, FALLBACK_MS)
        Looper.getMainLooper().queue.addIdleHandler {
            main.removeCallbacks(kick)
            // Boşta tetikleyici: ilk kare çizimini kesinlikle geçmek için bir kare daha bekle.
            main.postDelayed(kick, 16L)
            false
        }
    }

    private fun runSteps(steps: List<Pair<String, () -> Unit>>) {
        if (!deferredStarted.compareAndSet(false, true)) return
        steps.forEachIndexed { i, (name, block) ->
            main.postDelayed({
                runCatching { section("deferred.$name", block) }.onFailure { Log.w(TAG, "Ertelenen başlatma hatası: $name", it) }
            }, i * STEP_GAP_MS)
        }
    }
}

/** Ertelenmiş başlatma adımı (lambda açıkça `() -> Unit`: dönüş değeri yok sayılır). */
fun startupStep(name: String, block: () -> Unit): Pair<String, () -> Unit> = name to block
