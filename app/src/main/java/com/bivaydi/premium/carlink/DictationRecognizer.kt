package com.bivaydi.premium.carlink

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.bivaydi.premium.feature.navigation.voice.VoiceCommandController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bas-konuş dikte (Geliştiriciye Yaz). Sesli komutla aynı SpeechRecognizer kurulumu (tr-TR, EXTRA_PREFER_OFFLINE);
 * yalnız [start] çağrılınca tek söz için mikrofon açılır, sürekli dinleme YOK. Tanıyıcı her oturumda oluşturulup
 * sonunda yok edilir. Ana iş parçacığında kullanılır. Sonuç [onText] ile verilir (komut olarak YORUMLANMAZ).
 */
class DictationRecognizer(context: Context, private val onText: (String) -> Unit) {

    sealed interface State {
        data object Idle : State
        data class Listening(val partial: String = "") : State
        data class Error(val message: String) : State
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    val available: Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(app) }.getOrDefault(false)

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val timeout = Runnable { if (_state.value is State.Listening) finish(State.Error("Ses duyulmadı")) }

    /** Dinliyorsa iptal eder; değilse tek söz için dinlemeye başlar. */
    fun toggle() {
        if (_state.value is State.Listening) { cancel(); return }
        if (!available) { _state.value = State.Error(VoiceCommandController.UNAVAILABLE); return }
        teardown()
        val r = runCatching { SpeechRecognizer.createSpeechRecognizer(app) }.getOrNull()
            ?: run { _state.value = State.Error(VoiceCommandController.UNAVAILABLE); return }
        recognizer = r
        r.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
        }
        _state.value = State.Listening()
        runCatching { r.startListening(intent) }.onFailure {
            Log.w(TAG, "Dikte başlatılamadı", it)
            finish(State.Error("Konuşma tanıma başlatılamadı"))
            return
        }
        main.postDelayed(timeout, SESSION_TIMEOUT_MS)
    }

    fun cancel() {
        runCatching { recognizer?.cancel() }
        finish(State.Idle)
    }

    fun reportError(message: String) = finish(State.Error(message))

    fun clearError() { if (_state.value is State.Error) _state.value = State.Idle }

    /** Ekran kapanırken (mikrofon/servis bağlantısı sızmasın). */
    fun destroy() {
        main.removeCallbacks(timeout)
        teardown()
        _state.value = State.Idle
    }

    private fun finish(s: State) {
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
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (t.isNotBlank() && _state.value is State.Listening) _state.value = State.Listening(t)
        }

        override fun onError(error: Int) = finish(State.Error(VoiceCommandController.errorText(error)))

        override fun onResults(results: Bundle?) {
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() }
            if (t == null) { finish(State.Error("Anlaşılamadı")); return }
            finish(State.Idle)
            onText(t)
        }
    }

    private companion object {
        const val TAG = "BivaydiDictation"
        const val SESSION_TIMEOUT_MS = 20_000L
    }
}
