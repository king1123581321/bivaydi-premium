package com.bivaydi.premium.feature.navigation.voice

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.KeyEvent
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.feature.navigation.NavigationController
import com.bivaydi.premium.feature.navigation.RouteRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VoiceUiState {
    data object Idle : VoiceUiState
    data object Listening : VoiceUiState
    data object Thinking : VoiceUiState
    data class Done(val feedback: VoiceFeedback) : VoiceUiState
    data class Error(val message: String) : VoiceUiState
}

/**
 * Bas-konuş sesli komut (deneysel). Yalnız [listenOnce] çağrılınca, tek bir söz için mikrofon açılır;
 * sürekli dinleme YOK. Android SpeechRecognizer, Türkçe + EXTRA_PREFER_OFFLINE (çevrimdışı dil paketi varsa
 * ağ kullanılmaz). Tanıyıcı her oturumda oluşturulup sonunda yok edilir. Ana iş parçacığında kullanılır.
 */
class VoiceCommandController(context: Context, private val actions: VoiceActions) {
    private val app = context.applicationContext
    private val executor = VoiceCommandExecutor(actions)
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var sessionStartMs = 0L

    /** Bu cihazda bir konuşma tanıma servisi var mı (yoksa düğme gizlenir). */
    val available: Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(app) }.getOrDefault(false)

    private val _state = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private val timeout = Runnable {
        if (_state.value == VoiceUiState.Listening || _state.value == VoiceUiState.Thinking) {
            finish(VoiceUiState.Error("Ses duyulmadı"))
        }
    }

    fun listenOnce() {
        if (!available) { _state.value = VoiceUiState.Error(UNAVAILABLE); return }
        if (_state.value == VoiceUiState.Listening) { cancel(); return }
        teardown()
        val r = runCatching { SpeechRecognizer.createSpeechRecognizer(app) }.getOrNull()
        if (r == null) { _state.value = VoiceUiState.Error(UNAVAILABLE); return }
        recognizer = r
        r.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
        }
        sessionStartMs = SystemClock.elapsedRealtime()
        _state.value = VoiceUiState.Listening
        runCatching { r.startListening(intent) }.onFailure {
            Log.w(TAG, "Dinleme başlatılamadı", it)
            finish(VoiceUiState.Error("Konuşma tanıma başlatılamadı"))
            return
        }
        main.postDelayed(timeout, SESSION_TIMEOUT_MS)
    }

    fun cancel() {
        runCatching { recognizer?.cancel() }
        finish(VoiceUiState.Idle)
    }

    /** Ekran kapanırken çağrılır (mikrofon/servis bağlantısı sızmasın). */
    fun destroy() {
        main.removeCallbacks(timeout)
        teardown()
        _state.value = VoiceUiState.Idle
    }

    fun clearFeedback() {
        if (_state.value is VoiceUiState.Done || _state.value is VoiceUiState.Error) _state.value = VoiceUiState.Idle
    }

    /** Dışarıdan hata göster (ör. mikrofon izni reddedildi). */
    fun reportError(message: String) = finish(VoiceUiState.Error(message))

    /** Doğrudan metin (test/adb için). */
    fun handleText(candidates: List<String>) {
        val cmd = CommandParser.parseBest(candidates)
        val heard = candidates.firstOrNull().orEmpty()
        val fb = runCatching { executor.execute(heard, cmd) }.getOrElse { VoiceFeedback(heard, "Komut uygulanamadı", false) }
        finish(VoiceUiState.Done(fb))
    }

    private fun finish(s: VoiceUiState) {
        main.removeCallbacks(timeout)
        teardown()
        _state.value = s
    }

    private fun teardown() {
        val r = recognizer ?: return
        recognizer = null
        runCatching { r.destroy() }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() { _state.value = VoiceUiState.Thinking }
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onError(error: Int) {
            Log.i(TAG, "Tanıma hatası $error (${SystemClock.elapsedRealtime() - sessionStartMs} ms)")
            finish(VoiceUiState.Error(errorText(error)))
        }

        override fun onResults(results: Bundle?) {
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
            if (list.isEmpty()) finish(VoiceUiState.Error("Anlaşılamadı")) else handleText(list)
        }
    }

    companion object {
        private const val TAG = "BivaydiVoice"
        private const val SESSION_TIMEOUT_MS = 12_000L
        const val UNAVAILABLE = "Bu cihazda konuşma tanıma servisi yok"

        fun errorText(error: Int): String = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH -> "Anlaşılamadı"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Ses duyulmadı"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "Çevrimdışı Türkçe tanıma yok (dil paketi indirilmeli)"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon izni yok"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Tanıyıcı meşgul, tekrar deneyin"
            SpeechRecognizer.ERROR_AUDIO -> "Mikrofon kullanılamıyor"
            12, 13 -> "Türkçe çevrimdışı dil paketi yok" // ERROR_LANGUAGE_NOT_SUPPORTED / _UNAVAILABLE (API 31)
            else -> "Konuşma tanıma hatası ($error)"
        }
    }
}

/**
 * Varsayılan eylemler: medya → [NowPlaying] oturumu, yoksa sistem medya tuşu (AudioManager); rota →
 * [NavigationController] (GPS yoksa hedef kaydedilir, ilk konumda kök rota ister); ekranlar → verilen geri
 * çağrılar (null = desteklenmiyor); klima → [openClimate] ya da ayardaki BYD klima paketini yalnız AÇAR.
 */
class DefaultVoiceActions(
    context: Context,
    private val settings: AppSettings,
    private val nav: NavigationController,
    private val gps: () -> GpsSample?,
    private val speakFn: (String) -> Unit,
    private val onOpenAr: (() -> Unit)? = null,
    private val onOpenMap: (() -> Unit)? = null,
    private val onOpenDial: (() -> Unit)? = null,
    private val openClimate: (() -> Boolean)? = null,
) : VoiceActions {
    private val app = context.applicationContext

    private fun mediaKey(code: Int): Boolean = runCatching {
        val am = app.getSystemService(AudioManager::class.java) ?: return false
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        true
    }.getOrDefault(false)

    override fun mediaPause() = NowPlaying.pause() || mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
    override fun mediaPlay() = NowPlaying.play() || mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
    override fun mediaNext(): Boolean =
        if (NowPlaying.hasSession) { NowPlaying.next(); true } else mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    override fun mediaPrevious(): Boolean =
        if (NowPlaying.hasSession) { NowPlaying.previous(); true } else mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    override fun savedPlace(kind: PlaceKind): SavedPlace? = SavedPlace.parse(
        when (kind) {
            PlaceKind.HOME -> settings.homePlace.value
            PlaceKind.WORK -> settings.workPlace.value
        },
    )

    override fun navigateTo(kind: PlaceKind, place: SavedPlace): Boolean {
        val req = RouteRequest(place.latitude, place.longitude, kind.label)
        val g = gps()
        if (g != null) {
            nav.requestRoute(g, req)
        } else {
            // Kök, ilk GPS örneğinde needsInitialRoute ile rotayı ister.
            nav.destination = req
            nav.status = "GPS bekleniyor…"
        }
        return true
    }

    override fun openAr() = onOpenAr?.let { it(); true } ?: false
    override fun openMap() = onOpenMap?.let { it(); true } ?: false
    override fun openDial() = onOpenDial?.let { it(); true } ?: false

    override fun openClimateApp(): Boolean {
        openClimate?.let { return it() }
        val pkg = settings.climatePackage.value.trim()
        if (pkg.isEmpty()) return false
        val intent = runCatching { app.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull() ?: return false
        return runCatching { app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }

    override fun speak(text: String) = speakFn(text)
}
