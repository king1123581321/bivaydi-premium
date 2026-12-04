package com.bivaydi.premium.core.vehicle.sentry

import android.content.Context
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Nöbetçi modu durumu. Darbe algılanınca:
 *  - olay listesine eklenir ve `sentry/events.csv`'ye yazılır,
 *  - dashcam kaydı açıksa o anki segment döngüsel silmeden korunur.
 */
class SentryRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    val detector: SentryImpactDetector,
    private val dashcam: DashcamLoopController,
) {
    private val _events = MutableStateFlow<List<ImpactEvent>>(emptyList())
    val events: StateFlow<List<ImpactEvent>> = _events.asStateFlow()

    private val _sensitivity = MutableStateFlow(0.5f)
    val sensitivity: StateFlow<Float> = _sensitivity.asStateFlow()

    val armed: StateFlow<Boolean> get() = detector.running

    private val logFile: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "sentry/events.csv")

    init {
        scope.launch {
            detector.events.collect { e ->
                _events.update { (listOf(e) + it).take(50) }
                dashcam.protectCurrentSegment()
                appendLog(e)
            }
        }
    }

    fun arm(): Boolean = detector.start(_sensitivity.value)
    fun disarm() = detector.stop()

    fun setSensitivity(v: Float) {
        _sensitivity.value = v.coerceIn(0f, 1f)
        detector.algorithm.applySensitivity(_sensitivity.value)
    }

    fun clear() { _events.value = emptyList() }

    private fun appendLog(e: ImpactEvent) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val f = logFile
                f.parentFile?.mkdirs()
                if (!f.exists()) f.writeText("zaman,buyukluk_ms2,taban_ms2,baslangic_hizi_ms3,siddet\n")
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(e.wallClockMs))
                f.appendText("%s,%.3f,%.3f,%.1f,%.2f\n".format(Locale.US, ts, e.magnitude, e.floor, e.onsetRate, e.severity))
            }
        }
    }
}
