package com.bivaydi.premium.feature.navigation.vision

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

sealed interface ModelState {
    data object Missing : ModelState
    /** [progress] 0..100; içerik uzunluğu bilinmiyorsa -1. */
    data class Downloading(val progress: Int) : ModelState
    data class Ready(val file: File) : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * EfficientDet-Lite0 int8 modelini APK'ya gömmeden yönetir: ilk kullanımda arka planda indirir,
 * "TFL3" imzası ve boyutunu doğrular, geçici dosya + yeniden adlandırma ile atomik yazar,
 * haftada bir ETag / Last-Modified ile koşullu istek atıp gerekirse kendini günceller.
 */
class ModelStore private constructor(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "vision")
    val file = File(dir, FILE_NAME)
    private val prefs = app.getSharedPreferences("bivaydi_vision_model", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = AtomicBoolean(false)
    @Volatile private var lastFailureMs = 0L

    private val _state = MutableStateFlow<ModelState>(if (isValid(file)) ModelState.Ready(file) else ModelState.Missing)
    val state: StateFlow<ModelState> = _state.asStateFlow()

    /** Hızlandırıcı önbelleği anahtarı için model sürümü (ETag + boyut); model değişince zincir yeniden denenir. */
    fun modelVersion(): String = "${prefs.getString(KEY_ETAG, null) ?: "-"}:${file.length()}"

    /** Model yoksa indirir; varsa ve son kontrolün üzerinden bir hafta geçtiyse güncelleme denetler. Engellemez. */
    fun ensure() {
        val now = System.currentTimeMillis()
        val have = isValid(file)
        val due = now - prefs.getLong(KEY_LAST_CHECK, 0L) > WEEK_MS
        if (have && !due) {
            if (_state.value !is ModelState.Ready) _state.value = ModelState.Ready(file)
            return
        }
        if (!have && now - lastFailureMs < RETRY_MS) return
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                fetch(conditional = have)
            } catch (t: Throwable) {
                lastFailureMs = System.currentTimeMillis()
                Log.w(TAG, "Model indirilemedi/güncellenemedi", t)
                _state.value = if (isValid(file)) ModelState.Ready(file) else ModelState.Failed(t.message ?: t.javaClass.simpleName)
            } finally {
                busy.set(false)
            }
        }
    }

    private fun fetch(conditional: Boolean) {
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Klasör oluşturulamadı: $dir")
        val conn = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "bivaydi-premium")
            if (conditional) {
                prefs.getString(KEY_ETAG, null)?.let { setRequestProperty("If-None-Match", it) }
                val lm = prefs.getLong(KEY_LAST_MODIFIED, 0L)
                if (lm > 0L) ifModifiedSince = lm
            }
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && conditional) {
                Log.i(TAG, "Model güncel (304)")
                prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
                _state.value = ModelState.Ready(file)
                return
            }
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val etag = conn.getHeaderField("ETag")
            val lastMod = conn.lastModified
            if (conditional && etag != null && etag == prefs.getString(KEY_ETAG, null)) {
                // Sunucu koşullu isteği yok saydı ama içerik aynı.
                prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
                _state.value = ModelState.Ready(file)
                return
            }
            val total = conn.contentLengthLong
            if (total > MAX_BYTES) throw IOException("Model çok büyük: $total bayt")
            if (!conditional) _state.value = ModelState.Downloading(if (total > 0) 0 else -1)
            val tmp = File(dir, "$FILE_NAME.part")
            var read = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var lastPct = -1
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        read += r
                        if (read > MAX_BYTES) throw IOException("Model çok büyük")
                        if (!conditional && total > 0) {
                            val pct = ((read * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) { lastPct = pct; _state.value = ModelState.Downloading(pct) }
                        }
                    }
                    out.fd.sync()
                }
            }
            if (!isValid(tmp)) {
                tmp.delete()
                throw IOException("Geçersiz model dosyası (TFL3 imzası/boyut)")
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) { tmp.delete(); throw IOException("Model dosyası yerleştirilemedi") }
            }
            prefs.edit()
                .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                .putString(KEY_ETAG, etag)
                .putLong(KEY_LAST_MODIFIED, lastMod)
                .apply()
            Log.i(TAG, "Model ${if (conditional) "güncellendi" else "indirildi"}: $read bayt, etag=$etag")
            _state.value = ModelState.Ready(file)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "BivaydiVision"
        const val MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/latest/efficientdet_lite0.tflite"
        private const val FILE_NAME = "efficientdet_lite0.tflite"
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val KEY_ETAG = "etag"
        private const val KEY_LAST_MODIFIED = "last_modified"
        private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        private const val RETRY_MS = 60_000L
        private const val MIN_BYTES = 1L * 1024 * 1024
        private const val MAX_BYTES = 20L * 1024 * 1024

        @Volatile private var instance: ModelStore? = null

        fun get(context: Context): ModelStore =
            instance ?: synchronized(this) { instance ?: ModelStore(context).also { instance = it } }

        /** FlatBuffer dosya tanımlayıcısı (bayt 4..7) "TFL3" ve boyut 1–20 MB. */
        fun isValid(f: File): Boolean {
            if (!f.isFile) return false
            val len = f.length()
            if (len < MIN_BYTES || len > MAX_BYTES) return false
            return try {
                RandomAccessFile(f, "r").use { raf ->
                    val b = ByteArray(8)
                    raf.readFully(b)
                    b[4] == 'T'.code.toByte() && b[5] == 'F'.code.toByte() && b[6] == 'L'.code.toByte() && b[7] == '3'.code.toByte()
                }
            } catch (e: IOException) {
                false
            }
        }
    }
}
