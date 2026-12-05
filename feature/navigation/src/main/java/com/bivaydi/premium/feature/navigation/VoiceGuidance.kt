package com.bivaydi.premium.feature.navigation

import android.content.Context
import android.speech.tts.TextToSpeech
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import java.util.Locale

/**
 * Ne zaman ne söyleneceğine karar veren saf mantık (Android'siz, birim testli).
 * Her adım için 3 bant: uzak (≤800 m), yakın (≤300 m), şimdi (≤60 m). Bir bant ancak
 * o adımda daha önce söylenenden daha yakın bir bantsa söylenir (GPS titremesine dayanıklı).
 */
class VoiceAnnouncer(var turkish: Boolean = true) {
    private val spokenLevel = HashMap<Int, Int>()
    private var lastSpeedWarnMs = 0L

    fun reset() {
        spokenLevel.clear()
        lastSpeedWarnMs = 0L
    }

    fun phraseFor(stepIndex: Int, ins: HudInstruction): String? {
        val d = ins.distanceMeters
        val level = when {
            d <= 60 -> 2
            d <= 300 -> 1
            d <= 800 -> 0
            else -> return null
        }
        val prev = spokenLevel[stepIndex] ?: -1
        if (level <= prev) return null
        spokenLevel[stepIndex] = level
        return build(ins, level == 2)
    }

    // Rota sıfırlansa da korunur: aynı kamera bir sürüşte bir kez söylenir.
    private val warnedCameras = LinkedHashSet<Long>()

    /** Önümüzdeki hız kamerası; her kamera için bir kez. */
    fun cameraWarning(a: CameraAhead): String? {
        if (!warnedCameras.add(a.camera.id)) return null
        if (warnedCameras.size > 300) warnedCameras.remove(warnedCameras.first())
        val d = ((a.distanceM + 25) / 50).coerceAtLeast(1) * 50
        val lim = a.camera.maxSpeedKmh?.let { if (turkish) ", sınır $it" else ", limit $it" } ?: ""
        return if (turkish) "$d metre sonra hız kamerası$lim" else "Speed camera in $d meters$lim"
    }

    /** Hız sınırı aşımı (≥%10) uyarısı; en fazla 30 sn'de bir. */
    fun speedWarning(speedKmh: Float, limitKmh: Int?, nowMs: Long): String? {
        val limit = limitKmh ?: return null
        if (speedKmh < limit * 1.10f || nowMs - lastSpeedWarnMs < 30_000L) return null
        lastSpeedWarnMs = nowMs
        return if (turkish) "Hız sınırı $limit" else "Speed limit $limit"
    }

    fun chargeWarning(advice: ChargePlanner.Advice): String = when (advice) {
        ChargePlanner.Advice.CHARGE_NEEDED ->
            if (turkish) "Menzil hedefe yetmiyor, yol üzerinde şarj planlayın." else "Range is not enough, plan a charging stop."
        ChargePlanner.Advice.TIGHT ->
            if (turkish) "Menzil sınırda, şarj istasyonlarını kontrol edin." else "Range is tight, check charging stations."
        ChargePlanner.Advice.OK -> if (turkish) "Menzil yeterli." else "Range is sufficient."
    }

    fun build(ins: HudInstruction, now: Boolean): String {
        val action = action(ins)
        val street = ins.street.takeIf { it.isNotBlank() }
        return if (turkish) {
            val lead = if (now) "Şimdi" else "${distanceText(ins.distanceMeters)} sonra"
            buildString {
                append(lead).append(' ').append(action)
                if (street != null && ins.maneuver != Maneuver.ARRIVE) append(", ").append(street)
            }
        } else {
            val lead = if (now) "Now" else "In ${distanceText(ins.distanceMeters)}"
            buildString {
                append(lead).append(", ").append(action)
                if (street != null && ins.maneuver != Maneuver.ARRIVE) append(" onto ").append(street)
            }
        }
    }

    fun distanceText(m: Int): String = if (turkish) {
        when {
            m >= 1000 -> {
                val km = Math.round(m / 100f) / 10f
                if (km % 1f == 0f) "${km.toInt()} kilometre" else "${km.toString().replace('.', ',')} kilometre"
            }
            m >= 100 -> "${(m + 50) / 100 * 100} metre"
            else -> "${maxOf(10, (m + 5) / 10 * 10)} metre"
        }
    } else {
        when {
            m >= 1000 -> "${Math.round(m / 100f) / 10f} kilometers"
            m >= 100 -> "${(m + 50) / 100 * 100} meters"
            else -> "${maxOf(10, (m + 5) / 10 * 10)} meters"
        }
    }

    private fun action(ins: HudInstruction): String = if (turkish) {
        when (ins.maneuver) {
            Maneuver.STRAIGHT -> "düz devam edin"
            Maneuver.LEFT -> "sola dönün"
            Maneuver.RIGHT -> "sağa dönün"
            Maneuver.SLIGHT_LEFT -> "hafif sola dönün"
            Maneuver.SLIGHT_RIGHT -> "hafif sağa dönün"
            Maneuver.SHARP_LEFT -> "keskin sola dönün"
            Maneuver.SHARP_RIGHT -> "keskin sağa dönün"
            Maneuver.UTURN -> "U dönüşü yapın"
            Maneuver.ROUNDABOUT -> ins.roundaboutExit?.let { "dönel kavşaktan $it. çıkışa girin" } ?: "dönel kavşağa girin"
            Maneuver.ARRIVE -> "hedefinize ulaşacaksınız"
        }
    } else {
        when (ins.maneuver) {
            Maneuver.STRAIGHT -> "continue straight"
            Maneuver.LEFT -> "turn left"
            Maneuver.RIGHT -> "turn right"
            Maneuver.SLIGHT_LEFT -> "bear left"
            Maneuver.SLIGHT_RIGHT -> "bear right"
            Maneuver.SHARP_LEFT -> "turn sharp left"
            Maneuver.SHARP_RIGHT -> "turn sharp right"
            Maneuver.UTURN -> "make a U-turn"
            Maneuver.ROUNDABOUT -> ins.roundaboutExit?.let { "at the roundabout take exit $it" } ?: "enter the roundabout"
            Maneuver.ARRIVE -> "you will arrive at your destination"
        }
    }
}

/**
 * Gerçek Android `TextToSpeech`. Türkçe ses verisi yoksa İngilizceye düşer ve
 * [VoiceAnnouncer] da İngilizce cümle kurar.
 */
class VoiceGuide(context: Context) {
    val announcer = VoiceAnnouncer(turkish = true)
    @Volatile var ready = false
        private set
    @Volatile var enabled = true

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val t = tts
                val r = t?.setLanguage(Locale("tr", "TR")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    t?.setLanguage(Locale.US)
                    announcer.turkish = false
                }
                t?.setSpeechRate(1.0f)
                ready = true
            }
        }
    }

    fun speak(text: String?) {
        if (text.isNullOrBlank() || !enabled || !ready) return
        runCatching { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bivaydi-" + text.hashCode()) }
    }

    fun onInstruction(stepIndex: Int, ins: HudInstruction?) {
        if (ins == null) return
        speak(announcer.phraseFor(stepIndex, ins))
    }

    fun shutdown() {
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        ready = false
    }
}
