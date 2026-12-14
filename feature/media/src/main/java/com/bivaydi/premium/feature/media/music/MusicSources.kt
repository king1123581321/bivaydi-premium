package com.bivaydi.premium.feature.media.music

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.feature.media.NowPlayingListenerService
import com.bivaydi.premium.feature.media.NowPlayingSource
import com.bivaydi.premium.feature.media.NowPlayingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** YouTube Music: resmî API yok → yüklü uygulama (açma/arama/denetim) ya da uygulama içi web sayfası. */
object YtMusic {
    const val PACKAGE = "com.google.android.apps.youtube.music"
    const val HOME_URL = "https://music.youtube.com/"

    fun searchUrl(q: String): String = "https://music.youtube.com/search?q=" + SpotifyLinks.enc(q.trim())

    fun installed(ctx: Context): Boolean =
        runCatching { ctx.packageManager.getLaunchIntentForPackage(PACKAGE) != null }.getOrDefault(false)

    fun open(ctx: Context): Boolean {
        val i = runCatching { ctx.packageManager.getLaunchIntentForPackage(PACKAGE) }.getOrNull() ?: return false
        return runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    /** Uygulamada arama (uygulama music.youtube.com bağlantılarını açar). Kurulu değilse false. */
    fun searchInApp(ctx: Context, q: String): Boolean {
        if (!installed(ctx)) return false
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl(q))).setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(i) }.isSuccess
    }
}

/**
 * Başka uygulamaların (Spotify, YT Music) medya oturumu — yalnız bildirim erişimi verildiyse (isteğe bağlı).
 * Erişim yoksa denetim, son çalan uygulamaya giden medya tuşlarıyla yapılır (NowPlaying) ve arayüz erişimi
 * zorunlu kılmadan "Tam kontrol için erişim ver" önerir.
 */
object AppSessions {
    fun controller(ctx: Context, pkg: String): MediaController? {
        if (!NowPlaying.hasAccess(ctx)) return null
        return runCatching {
            val msm = ctx.getSystemService(MediaSessionManager::class.java)
            msm.getActiveSessions(ComponentName(ctx, NowPlayingListenerService::class.java)).firstOrNull { it.packageName == pkg }
        }.getOrNull()
    }

    fun isPlaying(ctx: Context, pkg: String): Boolean = controller(ctx, pkg)?.playbackState?.state == PlaybackState.STATE_PLAYING

    /** Oynat/Duraklat: oturum varsa ona; yoksa uygulamayı açar. */
    fun playPause(ctx: Context, pkg: String): Boolean {
        val c = controller(ctx, pkg) ?: return false
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
        return true
    }

    fun next(ctx: Context, pkg: String): Boolean { val c = controller(ctx, pkg) ?: return false; c.transportControls.skipToNext(); return true }
    fun previous(ctx: Context, pkg: String): Boolean { val c = controller(ctx, pkg) ?: return false; c.transportControls.skipToPrevious(); return true }
}

/** Şimdi Çalınıyor kaynak rozeti (paket adından). */
fun sourceOf(s: NowPlayingState?): MusicSourceKind = when {
    s == null -> MusicSourceKind.OTHER
    s.source == NowPlayingSource.LOCAL -> MusicSourceKind.LOCAL
    s.source == NowPlayingSource.SPOTIFY_BROADCAST || s.packageName == SpotifyLinks.PACKAGE -> MusicSourceKind.SPOTIFY
    s.packageName == YtMusic.PACKAGE -> MusicSourceKind.YT_MUSIC
    else -> MusicSourceKind.OTHER
}

/** Senkron sözler: parçanın yanındaki .lrc (aynı ad). */
object MusicLyrics {
    sealed interface Result {
        data class Found(val lines: List<LyricLine>) : Result
        /** Bulunamadı; [needsAccess] → "Tüm dosyalara erişim" verilmeden .lrc görünmeyebilir. */
        data class Missing(val needsAccess: Boolean) : Result
    }

    suspend fun load(ctx: Context, uri: String): Result = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        @Suppress("DEPRECATION")
        val path = runCatching {
            app.contentResolver.query(Uri.parse(uri), arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        for (cand in MusicLogic.lrcCandidates(path)) {
            val f = File(cand)
            val text = runCatching { if (f.isFile && f.canRead() && f.length() < 512 * 1024) f.readText() else null }.getOrNull() ?: continue
            val lines = MusicLogic.parseLrc(text)
            if (lines.isNotEmpty()) return@withContext Result.Found(lines)
        }
        Result.Missing(needsAccess = !LocalLibrary.hasAllFilesAccess())
    }
}

/**
 * Sesli arama: uygulamanın sesli komutuyla aynı sistem konuşma tanıma kurulumu (tr-TR, çevrimdışı tercih, tek seferlik;
 * sürekli dinleme yok). Mikrofon izni açılışta istenir; yoksa hata metni döner.
 */
class MusicVoice(context: Context) {
    private val app = context.applicationContext
    private var recognizer: SpeechRecognizer? = null
    val available: Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(app) }.getOrDefault(false)

    fun listen(onText: (String) -> Unit, fail: (String) -> Unit, onDone: () -> Unit) {
        cancel()
        val r = runCatching { SpeechRecognizer.createSpeechRecognizer(app) }.getOrNull()
        if (r == null) { fail("Konuşma tanıma yok"); onDone(); return }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onError(error: Int) {
                fail(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Anlaşılamadı"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Ses duyulmadı"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon izni yok"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Ağ yok (çevrimdışı dil paketi kurulu değil)"
                        else -> "Dinlenemedi"
                    },
                )
                cancel(); onDone()
            }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() }
                if (t != null) onText(t) else fail("Anlaşılamadı")
                cancel(); onDone()
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
        }
        runCatching { r.startListening(intent) }.onFailure { fail("Dinlenemedi"); cancel(); onDone() }
    }

    fun cancel() {
        recognizer?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
    }
}
