package com.bivaydi.premium.feature.media.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import com.bivaydi.premium.feature.media.NowPlaying

/**
 * Diğer çıkışların durumunu okur (yalnız okuma; başka uygulamanın sesine dokunmaz).
 * - Görüşme: AudioManager modu (arama, VoIP, zil).
 * - Medya: Şimdi Çalınıyor "çalıyor" (bildirim erişimi ya da Spotify yayını; ikisi de isteğe bağlı) VEYA etkin
 *   çalma yapılandırmalarında bizim dışımızda medya/oyun kullanımı + AudioManager.isMusicActive.
 * - Anons: navigasyon yönlendirmesi / asistan / sesli iletişim kullanımı.
 * Bildirim erişimi yoksa medya algısı yalnız sistemin çalma yapılandırmalarına dayanır (daha kaba ama çalışır).
 */
internal class AudioEnvironmentProbe(context: Context) {
    private val am = context.applicationContext.getSystemService(AudioManager::class.java)

    fun read(): AudioEnvironment {
        val m = am ?: return AudioEnvironment(mediaPlaying = NowPlaying.state.value?.playing == true)
        val call = when (m.mode) {
            AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE -> true
            else -> false
        }
        var otherMedia = false
        var prompt = false
        runCatching {
            for (c in m.activePlaybackConfigurations) {
                val a = c.audioAttributes
                when (a.usage) {
                    AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME ->
                        if (!isOurs(a)) otherMedia = true
                    AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                    AudioAttributes.USAGE_ASSISTANT,
                    AudioAttributes.USAGE_VOICE_COMMUNICATION -> prompt = true
                }
            }
        }
        val media = NowPlaying.state.value?.playing == true || (otherMedia && m.isMusicActive)
        return AudioEnvironment(mediaPlaying = media, callActive = call, promptActive = prompt)
    }

    /** Kendi track'imiz: USAGE_MEDIA + CONTENT_TYPE_SONIFICATION (medya oynatıcılar bunu kullanmaz). */
    private fun isOurs(a: AudioAttributes): Boolean =
        a.usage == AudioAttributes.USAGE_MEDIA && a.contentType == AudioAttributes.CONTENT_TYPE_SONIFICATION
}
