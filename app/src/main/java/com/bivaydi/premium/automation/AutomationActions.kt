package com.bivaydi.premium.automation

import android.app.ActivityManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bivaydi.premium.AppContainer
import com.bivaydi.premium.MainActivity
import com.bivaydi.premium.TabRequests
import com.bivaydi.premium.carlink.CarLinkPaths
import com.bivaydi.premium.core.vehicle.automation.Action
import com.bivaydi.premium.core.vehicle.automation.AutomationSafety
import com.bivaydi.premium.core.vehicle.automation.AutomationSignals
import com.bivaydi.premium.core.vehicle.automation.DashcamCommand
import com.bivaydi.premium.core.vehicle.automation.HomeMode
import com.bivaydi.premium.core.vehicle.automation.HttpPolicy
import com.bivaydi.premium.core.vehicle.automation.MediaCommand
import com.bivaydi.premium.core.vehicle.automation.MiniJson
import com.bivaydi.premium.core.vehicle.automation.MusicApp
import com.bivaydi.premium.core.vehicle.automation.PlaceSpec
import com.bivaydi.premium.core.vehicle.automation.TextTemplate
import com.bivaydi.premium.core.vehicle.automation.Tone
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.feature.navigation.RouteInbox
import com.bivaydi.premium.feature.navigation.RouteRequest
import com.bivaydi.premium.feature.navigation.voice.SavedPlace
import com.bivaydi.premium.split.SplitRequest
import com.bivaydi.premium.split.SplitRequests
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/**
 * Akış eylemlerinin Android yürütücüsü. HEPSİ UYGULAMA İÇİ: ekran/düzen, mesaj, ses, medya oturumu, uygulama başlatma,
 * kullanıcının kendi sunucusuna HTTP, CarLink olayı. Tek araç eylemi [Action.Comfort]: ComfortController üzerinden (ana anahtar +
 * politika); sürüş dinamiği komutu yoktur.
 */
class AutomationActions(private val app: Application, private val c: AppContainer, private val runner: AutomationRunner) {
    data class StepResult(val ok: Boolean, val detail: String)

    private fun ok(d: String) = StepResult(true, d)
    private fun fail(d: String) = StepResult(false, d)

    suspend fun run(a: Action, s: AutomationSignals): StepResult = when (a) {
        is Action.OpenScreen -> { openTab(a.route); ok("açıldı") }
        is Action.HomeLayout -> {
            val modes = if (a.mode == HomeMode.ALL) listOf(0, 1, 2) else listOf(a.mode.ordinal)
            modes.forEach { c.settings.setLayout(it, a.style.ordinal) }
            openTab("home"); ok("${a.style.label} uygulandı")
        }
        is Action.Split -> {
            val req = if (a.off) SplitRequest(null, null, null, null, off = true) else SplitRequests.parse("${a.first},${a.second}", a.ratio, null)
            if (req == null) fail("geçersiz bölme") else {
                SplitRequests.pending.value = req
                bringToFront(null); ok(if (a.off) "kapatıldı" else "açıldı")
            }
        }
        is Action.Notify -> notify(a, s)
        is Action.Sound -> sound(a)
        is Action.Media -> withContext(Dispatchers.Main) { media(a.command) }
        is Action.OpenMusic -> withContext(Dispatchers.Main) { openMusic(a.app) }
        is Action.Navigate -> navigate(a.place)
        is Action.Http -> http(a)
        is Action.Dashcam -> dashcam(a.command)
        is Action.LaunchApp -> launchApp(a.packageName)
        is Action.CarLinkEvent -> carLink(a)
        is Action.Speak -> speak(a, s)
        is Action.Sentry -> sentry(a.on)
        is Action.NavigateCharger -> navigateCharger(a.radiusKm)
        is Action.AppTheme -> { c.settings.setAppearance(a.theme.appearance); ok("tema: ${a.theme.label}") }
        // Tek araç eylemi: konfor. Ana anahtar, P/duruş, kilit açma ek onayı ve sıklık ComfortController'da denetlenir.
        is Action.Comfort -> {
            val r = c.comfort.send(a.command, com.bivaydi.premium.core.vehicle.control.ComfortOrigin.AUTOMATION)
            StepResult(r.ok, "${r.kind}: ${r.detail}")
        }
    }

    // ---- ekran

    private fun appInForeground(): Boolean = runCatching {
        app.getSystemService(ActivityManager::class.java)?.runningAppProcesses
            ?.any { it.pid == android.os.Process.myPid() && it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND } == true
    }.getOrDefault(false)

    /** Uygulama arkadaysa öne getirmeyi dener (Android 12 arka plan kısıtında sessizce başarısız olabilir). */
    private fun bringToFront(tab: String?) {
        if (appInForeground()) return
        runCatching {
            app.startActivity(
                Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .apply { if (tab != null) putExtra("tab", tab) },
            )
        }
    }

    private fun openTab(route: String) {
        TabRequests.pending.value = route
        bringToFront(route)
    }

    // ---- mesaj

    private fun notify(a: Action.Notify, s: AutomationSignals): StepResult {
        val title = TextTemplate.render(a.title, s)
        val text = TextTemplate.render(a.text, s)
        if (a.banner) { runner.showBanner(title, text); return ok("ekranda gösterildi") }
        val nm = app.getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CHANNEL, "Otomasyonlar", NotificationManager.IMPORTANCE_DEFAULT))
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        return runCatching { NotificationManagerCompat.from(app).notify((System.currentTimeMillis() % 100_000).toInt(), n); ok("bildirim gönderildi") }
            .getOrElse { fail("bildirim gösterilemedi") }
    }

    // ---- ses

    private suspend fun sound(a: Action.Sound): StepResult {
        val file = a.file
        if (file != null) return withContext(Dispatchers.Main) {
            runCatching {
                val mp = MediaPlayer()
                if (file.startsWith("content://")) mp.setDataSource(app, Uri.parse(file)) else mp.setDataSource(file)
                mp.setOnCompletionListener { it.release() }
                mp.setOnErrorListener { p, _, _ -> p.release(); true }
                mp.prepare()
                mp.start()
                // En çok 30 sn: uzun dosya medya gibi sürmesin.
                c.scope.launch {
                    delay(30_000)
                    withContext(Dispatchers.Main) { runCatching { if (mp.isPlaying) mp.stop(); mp.release() } }
                }
                ok("çalındı")
            }.getOrElse { fail("dosya çalınamadı: ${it.message ?: "?"}") }
        }
        val tone = when (a.tone ?: Tone.CHIME) {
            Tone.CHIME -> ToneGenerator.TONE_PROP_PROMPT
            Tone.BEEP -> ToneGenerator.TONE_PROP_BEEP
            Tone.ALERT -> ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
            Tone.SUCCESS -> ToneGenerator.TONE_PROP_ACK
        }
        return runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
            tg.startTone(tone, 600)
            delay(700)
            tg.release()
            ok("ton çalındı")
        }.getOrElse { fail("ton çalınamadı") }
    }

    // ---- medya

    private fun media(cmd: MediaCommand): StepResult {
        when (cmd) {
            MediaCommand.PLAY -> if (!NowPlaying.play()) NowPlaying.dispatchMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
            MediaCommand.PAUSE -> if (!NowPlaying.pause()) NowPlaying.dispatchMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
            MediaCommand.TOGGLE -> NowPlaying.playPause()
            MediaCommand.NEXT -> NowPlaying.next()
            MediaCommand.PREVIOUS -> NowPlaying.previous()
            MediaCommand.MUTE, MediaCommand.UNMUTE -> {
                val am = app.getSystemService(AudioManager::class.java) ?: return fail("ses servisi yok")
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (cmd == MediaCommand.MUTE) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
            }
        }
        return ok(if (NowPlaying.hasSession) "medya oturumuna iletildi" else "medya tuşu gönderildi")
    }

    private fun openMusic(m: MusicApp): StepResult = when (m) {
        MusicApp.SPOTIFY -> if (launchPkg(SPOTIFY)) ok("açıldı") else fail("Spotify kurulu değil")
        MusicApp.YT_MUSIC -> if (launchPkg(YT_MUSIC)) ok("açıldı") else {
            // Uygulama yoksa bivaydi'nin kendi Medya web görünümü.
            com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.MUSIC)
            openTab("media"); ok("Medya ekranında açıldı")
        }
    }

    // ---- rota

    private fun navigate(p: PlaceSpec): StepResult {
        if (c.modes.valet.value) return fail("Vale modunda kayıtlı yerler gizli")
        val ll = when (p.ref) {
            PlaceSpec.HOME -> SavedPlace.parse(c.settings.homePlace.value)?.let { it.latitude to it.longitude }
            PlaceSpec.WORK -> SavedPlace.parse(c.settings.workPlace.value)?.let { it.latitude to it.longitude }
            else -> { val la = p.lat; val lo = p.lon; if (la != null && lo != null) la to lo else null }
        } ?: return fail("${p.label} kayıtlı değil")
        RouteInbox.submit(RouteRequest(ll.first, ll.second, p.label))
        bringToFront("navigation")
        return ok("rota istendi: ${p.label}")
    }

    // ---- HTTP

    private suspend fun http(a: Action.Http): StepResult = withContext(Dispatchers.IO) {
        HttpPolicy.urlProblem(a.url)?.let { return@withContext fail(it) }
        val url = URL(a.url)
        // Çözümlenen adres de denetlenir: DNS ile 127.0.0.1'e çıkan adlar aracın yerel servislerine ulaşamaz.
        val addrs = runCatching { InetAddress.getAllByName(url.host).toList() }.getOrElse { return@withContext fail("ad çözümlenemedi") }
        if (addrs.isEmpty() || addrs.any { !HttpPolicy.addressAllowed(it) }) return@withContext fail("yerel adres yasak")
        val res = withTimeoutOrNull(a.timeoutSec * 1000L + 2_000) {
            runCatching {
                val conn = url.openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = a.method
                    conn.connectTimeout = a.timeoutSec * 1000
                    conn.readTimeout = a.timeoutSec * 1000
                    conn.instanceFollowRedirects = false
                    conn.setRequestProperty("User-Agent", "bivaydi-automation")
                    val body = a.body
                    if (a.method == "POST") {
                        conn.doOutput = true
                        val json = body?.trimStart()?.let { it.startsWith("{") || it.startsWith("[") } ?: true
                        conn.setRequestProperty("Content-Type", if (json) "application/json; charset=utf-8" else "text/plain; charset=utf-8")
                        conn.outputStream.use { it.write((body ?: "{}").toByteArray(Charsets.UTF_8)) }
                    }
                    val code = conn.responseCode
                    val snippet = runCatching {
                        (if (code >= 400) conn.errorStream else conn.inputStream)?.bufferedReader()?.use { r ->
                            val buf = CharArray(120); val n = r.read(buf); if (n > 0) String(buf, 0, n) else ""
                        }
                    }.getOrNull().orEmpty().replace(Regex("\\s+"), " ").trim()
                    StepResult(code in 200..299, "HTTP $code${if (snippet.isNotEmpty()) " · $snippet" else ""}")
                } finally { conn.disconnect() }
            }.getOrElse { fail("ağ hatası: ${it.message ?: it.javaClass.simpleName}") }
        }
        res ?: fail("zaman aşımı (${a.timeoutSec} sn)")
    }

    // ---- dashcam

    private fun dashcam(cmd: DashcamCommand): StepResult {
        // Dashcam koordinatörünün uygulama içi eylem API'si (özellik 4). Dinleyici yoksa false → "dashcam kapalı".
        val da = com.bivaydi.premium.core.vehicle.dashcam.DashcamActions
        val sent = when (cmd) {
            DashcamCommand.MARK -> da.mark("otomasyon")
            DashcamCommand.START -> da.setRecording(true, "otomasyon")
            DashcamCommand.STOP -> da.setRecording(false, "otomasyon")
        }
        return if (sent) ok("dashcam'e iletildi") else fail("dashcam kapalı")
    }

    // ---- uygulama başlat

    private fun launchPkg(pkg: String): Boolean = runCatching {
        val i = app.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    private fun launchApp(pkg: String): StepResult {
        AutomationSafety.packageProblem(pkg, app.packageName)?.let { return fail(it) }
        return if (launchPkg(pkg)) ok("başlatıldı") else fail("kurulu değil ya da açılamıyor")
    }

    // ---- sesli okuma

    private fun speak(a: Action.Speak, s: AutomationSignals): StepResult {
        val v = c.voice
        if (!v.enabled) return fail("sesli yönlendirme kapalı")
        if (!v.ready) return fail("TTS hazır değil")
        v.speak(TextTemplate.render(a.text, s))
        return ok("okundu")
    }

    // ---- Nöbetçi (uygulamanın kendi ivmeölçer + dashcam izlemesi; araca komut değil)

    private fun sentry(on: Boolean): StepResult {
        if (!on) {
            com.bivaydi.premium.SentryForegroundService.stop(app)
            c.sentry.disarm()
            return ok("kapatıldı")
        }
        if (c.sentry.armed.value) return ok("zaten açık")
        // Android 12: arka plandan ön plan servisi başlatma reddedilebilir → yine de süreç yaşadıkça izle.
        val service = runCatching { com.bivaydi.premium.SentryForegroundService.start(app) }.isSuccess
        if (service) return ok("açıldı")
        return if (c.sentry.arm()) ok("açıldı (servis başlatılamadı; uygulama açık kaldıkça izler)") else fail("ivmeölçer yok")
    }

    // ---- en yakın şarj istasyonu

    private suspend fun navigateCharger(radiusKm: Int): StepResult {
        val g = c.vehicle.state.value.gps ?: return fail("GPS yok")
        val list = withContext(Dispatchers.IO) {
            runCatching { com.bivaydi.premium.feature.navigation.OverpassClient.chargingStations(g.latitude, g.longitude, radiusKm * 1_000) }
        }.getOrElse { return fail("arama başarısız: ${it.message ?: it.javaClass.simpleName}") }
        val st = list.firstOrNull() ?: return fail("$radiusKm km içinde şarj istasyonu yok")
        RouteInbox.submit(RouteRequest(st.latitude, st.longitude, st.name.ifBlank { "Şarj istasyonu" }))
        bringToFront("navigation")
        return ok("rota: ${st.name.ifBlank { "şarj istasyonu" }}")
    }

    // ---- CarLink

    private fun carLink(a: Action.CarLinkEvent): StepResult {
        val link = c.carLink
        if (!link.state.value.enabled) return fail("CarLink kapalı")
        val ts = System.currentTimeMillis()
        val path = "${CarLinkPaths.root(link.deviceId)}/events/${CarLinkPaths.stamp(ts)}_${a.event}.json"
        val body = MiniJson.write(linkedMapOf("type" to "automation", "event" to a.event, "message" to a.message, "ts" to ts))
        return if (link.enqueueFile(path, body.toByteArray(Charsets.UTF_8), "automation event")) ok("kuyruğa eklendi") else fail("kuyruğa eklenemedi")
    }

    companion object {
        private const val CHANNEL = "automation"
        const val SPOTIFY = "com.spotify.music"
        const val YT_MUSIC = "com.google.android.apps.youtube.music"
    }
}
