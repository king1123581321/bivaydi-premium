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
    data class Ready(val file: File, val source: ModelSource = ModelSource.DOWNLOADED) : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * EfficientDet-Lite0 int8 modelini yönetir: ilk kullanımda arka planda indirir, "TFL3" imzası ve boyutunu doğrular,
 * geçici dosya + yeniden adlandırma ile atomik yazar, haftada bir ETag / Last-Modified ile koşullu istek atıp
 * gerekirse kendini günceller.
 *
 * Çevrimdışı yedek (2026-12-07): CI modeli `assets/models/efficientdet_lite0.tflite` olarak APK'ya gömer
 * (indirilemezse adım atlanır, APK yine derlenir). Seçim [ModelSourceSelector]: indirilmiş > gömülü > yok.
 * Gömülü model, yorumlayıcı dosyadan bellek eşlemeli açabilsin diye bir kez filesDir'e kopyalanır.
 * Her hata [AiEventLog]'a nedeniyle yazılır (AI çipine dokununca görünür).
 */
class ModelStore private constructor(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "vision")
    val file = File(dir, FILE_NAME)
    /** Gömülü modelin filesDir kopyası. */
    private val bundledFile = File(dir, BUNDLED_FILE_NAME)
    private val events = AiEventLog.get(app)
    private val prefs = app.getSharedPreferences("bivaydi_vision_model", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = AtomicBoolean(false)
    @Volatile private var lastFailureMs = 0L
    /** APK'da gömülü model yok (CI indirememiş): her çağrıda asset yoklanmasın. */
    @Volatile private var bundledAbsent = false

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<ModelState> = _state.asStateFlow()

    /** Hızlandırıcı önbelleği anahtarı için model sürümü (kaynak + ETag + boyut); model değişince zincir yeniden denenir. */
    fun modelVersion(): String = when (val s = _state.value) {
        is ModelState.Ready -> if (s.source == ModelSource.BUNDLED) "bundled:${bundledFile.length()}"
            else "${prefs.getString(KEY_ETAG, null) ?: "-"}:${file.length()}"
        else -> "none"
    }

    private fun initialState(): ModelState =
        when (ModelSourceSelector.select(isValid(file), isValid(bundledFile))) {
            ModelSource.DOWNLOADED -> ModelState.Ready(file, ModelSource.DOWNLOADED)
            ModelSource.BUNDLED -> ModelState.Ready(bundledFile, ModelSource.BUNDLED)
            null -> ModelState.Missing
        }

    /** İndirilmiş model geçersiz/bozuksa siler (yorumlayıcı açılamadıysa motor çağırır); gömülüye düşer. */
    fun invalidateDownloaded(reason: String) {
        if (_state.value.let { it is ModelState.Ready && it.source == ModelSource.DOWNLOADED }) {
            events.add(AiEventKind.MODEL, "İndirilen model kullanılamadı ($reason); siliniyor, yedeğe geçiliyor")
            file.delete()
            prefs.edit().remove(KEY_ETAG).remove(KEY_LAST_MODIFIED).remove(KEY_LAST_CHECK).apply()
            _state.value = if (isValid(bundledFile)) ModelState.Ready(bundledFile, ModelSource.BUNDLED) else ModelState.Missing
            ensure()
        }
    }

    /**
     * APK'daki gömülü modeli (varsa) filesDir'e kopyalar; geçerliyse true. Arka plan iş parçacığında.
     * Asset yoksa (CI indirememiş) sessizce false.
     */
    private fun prepareBundled(): Boolean {
        if (isValid(bundledFile)) return true
        if (bundledAbsent) return false
        val assetLen = runCatching { app.assets.openFd(ASSET_PATH).use { it.length } }.getOrDefault(-1L)
        val exists = assetLen > 0 || runCatching { app.assets.open(ASSET_PATH).use { true } }.getOrDefault(false)
        if (!exists) { bundledAbsent = true; return false }
        return try {
            if (!dir.exists() && !dir.mkdirs()) throw IOException("Klasör oluşturulamadı: $dir")
            val tmp = File(dir, "$BUNDLED_FILE_NAME.part")
            app.assets.open(ASSET_PATH).use { input -> FileOutputStream(tmp).use { out -> input.copyTo(out, 64 * 1024); out.fd.sync() } }
            if (!isValid(tmp)) { tmp.delete(); throw IOException("Gömülü model geçersiz (TFL3 imzası/boyut)") }
            if (!tmp.renameTo(bundledFile)) { bundledFile.delete(); if (!tmp.renameTo(bundledFile)) throw IOException("Gömülü model yerleştirilemedi") }
            events.add(AiEventKind.INFO, "APK içi yedek model hazır (${bundledFile.length() / 1024} KB)")
            true
        } catch (t: Throwable) {
            events.add(AiEventKind.MODEL, "Gömülü model kopyalanamadı: ${AiEventLog.describe(t)}")
            false
        }
    }

    private fun readyFallback(): ModelState = when (ModelSourceSelector.select(isValid(file), isValid(bundledFile))) {
        ModelSource.DOWNLOADED -> ModelState.Ready(file, ModelSource.DOWNLOADED)
        ModelSource.BUNDLED -> ModelState.Ready(bundledFile, ModelSource.BUNDLED)
        null -> _state.value.takeIf { it is ModelState.Failed } ?: ModelState.Missing
    }

    /** "Yeniden dene": indirme kısıtlamasını kaldırıp hemen dener (model yoksa ya da yedekteyse). */
    fun retryNow() {
        lastFailureMs = 0L
        bundledAbsent = false
        ensure()
    }

    /** Model yoksa indirir; varsa ve son kontrolün üzerinden bir hafta geçtiyse güncelleme denetler. Engellemez. */
    fun ensure() {
        val now = System.currentTimeMillis()
        val have = isValid(file)
        val due = now - prefs.getLong(KEY_LAST_CHECK, 0L) > WEEK_MS
        if (have && !due) {
            val s = _state.value
            if (s !is ModelState.Ready || s.source != ModelSource.DOWNLOADED) _state.value = ModelState.Ready(file, ModelSource.DOWNLOADED)
            return
        }
        // Gömülü yedek kullanılırken indirme daha seyrek denenir (çevrimdışı araçta her dakika ağ yoklaması yok).
        val retry = if (_state.value is ModelState.Ready) RETRY_WITH_FALLBACK_MS else RETRY_MS
        val throttled = !have && now - lastFailureMs < retry
        if (throttled && _state.value is ModelState.Ready) return
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (!have && prepareBundled() && _state.value !is ModelState.Ready) {
                    _state.value = ModelState.Ready(bundledFile, ModelSource.BUNDLED)
                }
                if (throttled) return@launch
                fetch(conditional = have)
            } catch (t: Throwable) {
                lastFailureMs = System.currentTimeMillis()
                Log.w(TAG, "Model indirilemedi/güncellenemedi", t)
                val fb = readyFallback()
                events.add(
                    AiEventKind.MODEL,
                    "Model ${if (have) "güncellenemedi" else "indirilemedi"}: ${AiEventLog.describe(t)}" +
                        when { fb is ModelState.Ready && fb.source == ModelSource.BUNDLED -> " · APK içi yedek kullanılıyor"; fb is ModelState.Ready -> " · mevcut model kullanılıyor"; else -> "" },
                )
                _state.value = if (fb is ModelState.Ready) fb else ModelState.Failed(AiEventLog.describe(t))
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
                _state.value = ModelState.Ready(file, ModelSource.DOWNLOADED)
                return
            }
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val etag = conn.getHeaderField("ETag")
            val lastMod = conn.lastModified
            if (conditional && etag != null && etag == prefs.getString(KEY_ETAG, null)) {
                // Sunucu koşullu isteği yok saydı ama içerik aynı.
                prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
                _state.value = ModelState.Ready(file, ModelSource.DOWNLOADED)
                return
            }
            val total = conn.contentLengthLong
            if (total > MAX_BYTES) throw IOException("Model çok büyük: $total bayt")
            // Gömülü yedekle zaten çalışıyorsa ilerleme gösterilmez (AI kesilmesin).
            val showProgress = !conditional && _state.value !is ModelState.Ready
            if (showProgress) _state.value = ModelState.Downloading(if (total > 0) 0 else -1)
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
                        if (showProgress && total > 0) {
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
            events.add(AiEventKind.INFO, "Model ${if (conditional) "güncellendi" else "indirildi"} (${read / 1024} KB)")
            _state.value = ModelState.Ready(file, ModelSource.DOWNLOADED)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "BivaydiVision"
        const val MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/latest/efficientdet_lite0.tflite"
        private const val FILE_NAME = "efficientdet_lite0.tflite"
        private const val BUNDLED_FILE_NAME = "bundled_efficientdet_lite0.tflite"
        /** CI'ın gömdüğü yedek (build-apk.yml "YZ modelini göm" adımı). */
        const val ASSET_PATH = "models/efficientdet_lite0.tflite"
        private const val RETRY_WITH_FALLBACK_MS = 30 * 60_000L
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
