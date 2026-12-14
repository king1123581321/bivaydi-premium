package com.bivaydi.premium.automation

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.bivaydi.premium.AppContainer
import com.bivaydi.premium.MainActivity
import com.bivaydi.premium.core.vehicle.automation.Action
import com.bivaydi.premium.core.vehicle.automation.AutomationEngine
import com.bivaydi.premium.core.vehicle.automation.AutomationEvent
import com.bivaydi.premium.core.vehicle.automation.AutomationFlow
import com.bivaydi.premium.core.vehicle.automation.AutomationSignals
import com.bivaydi.premium.core.vehicle.automation.AutomationStore
import com.bivaydi.premium.core.vehicle.automation.AutomationText
import com.bivaydi.premium.core.vehicle.automation.DecelEstimator
import com.bivaydi.premium.core.vehicle.automation.DriveTimer
import com.bivaydi.premium.core.vehicle.automation.GradeEstimator
import com.bivaydi.premium.core.vehicle.automation.MediaKey
import com.bivaydi.premium.core.vehicle.automation.MediaKeyClassifier
import com.bivaydi.premium.core.vehicle.automation.Press
import com.bivaydi.premium.core.vehicle.automation.RunRecord
import com.bivaydi.premium.core.vehicle.automation.StartupSource
import com.bivaydi.premium.core.vehicle.automation.Trigger
import com.bivaydi.premium.feature.navigation.voice.SavedPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime

/** Ekran mesajı (kökteki [AutomationBannerHost] gösterir). */
data class AutomationBanner(val title: String, val text: String, val atMs: Long)

/**
 * Otomasyon çalıştırıcısı: uygulama ölçeğinde (AppContainer.scope) tek döngü. Ön planda/arka planda süreç yaşadıkça
 * (Nöbetçi servisi dahil) çalışır; ayrı servis açmaz.
 *
 * Verimlilik: yalnız sinyal tetiği olan ETKİN akış varken saniyede bir değerlendirir; konum için paylaşılan GPS
 * kaynağı (container.vehicle.state) kullanılır, ayrı konum isteği açılmaz. Vale modunda hiçbir akış çalışmaz.
 *
 * GÜVENLİK: eylemler uygulama içidir ([AutomationActions]); tek istisna konfor eylemi (ComfortController, ana anahtar +
 * ComfortControlPolicy). Sürüş dinamiği komutu yoktur.
 */
class AutomationRunner(private val app: Application, private val c: AppContainer) {
    val store = AutomationStore(app)
    private val engine = AutomationEngine { ref -> place(ref) }
    private val lock = Mutex()
    private val decel = DecelEstimator()
    private val grade = GradeEstimator()
    private val keys = MediaKeyClassifier()
    private val driveTimer = DriveTimer()
    /** Kesintisiz sürüş süresi (dk); sinyal döngüsü günceller. */
    @Volatile private var driveMinutes: Double? = null
    private val actions by lazy { AutomationActions(app, c, this) }

    /** Dış sıcaklık (°C): kökteki hava durumu (Open-Meteo) günceller; yoksa koşul sağlanmaz. */
    @Volatile var outsideTempC: Double? = null

    @Volatile var lastSignals: AutomationSignals? = null
        private set

    private val _banner = MutableStateFlow<AutomationBanner?>(null)
    val banner: StateFlow<AutomationBanner?> = _banner.asStateFlow()
    fun showBanner(title: String, text: String) { _banner.value = AutomationBanner(title, text, System.currentTimeMillis()) }
    fun dismissBanner() { _banner.value = null }

    private val _running = MutableStateFlow<Set<String>>(emptySet())
    /** Şu an eylemleri yürütülen akışlar (düğmede ilerleme göstergesi). */
    val running: StateFlow<Set<String>> = _running.asStateFlow()

    private var started = false

    fun start() {
        if (started) return
        started = true
        c.scope.launch {
            store.flows.collect { flows ->
                lock.withLock { engine.retain(flows) }
                syncBootReceiver(flows)
                syncLauncherShortcuts(flows)
                syncBluetooth(engine.listensBluetooth(flows))
                syncWifi(engine.listensWifi(flows))
            }
        }
        c.scope.launch { signalLoop() }
        // Açılış olayları: araç verisi otursun diye kısa gecikme.
        c.scope.launch {
            delay(STARTUP_DELAY_MS)
            val vehicleBoot = bootPending || SystemClock.elapsedRealtime() < BOOT_WINDOW_MS
            bootPending = false
            dispatch(AutomationEvent.Startup(StartupSource.APP))
            if (vehicleBoot) { delay(1_500); dispatch(AutomationEvent.Startup(StartupSource.VEHICLE)) }
        }
    }

    private fun valet() = c.modes.valet.value

    /** "Araç konfor kontrolleri (deneysel)" açık mı (içe aktarma / düzenleyici doğrulaması / şablonlar). */
    fun comfortEnabled(): Boolean = c.settings.comfortControls.value

    private fun place(ref: String): Pair<Double, Double>? {
        if (valet()) return null
        val raw = when (ref) { "home" -> c.settings.homePlace.value; "work" -> c.settings.workPlace.value; else -> return null }
        return SavedPlace.parse(raw)?.let { it.latitude to it.longitude }
    }

    private fun needsSignals(flows: List<AutomationFlow>) = flows.any { f ->
        f.enabled && f.triggers.any { it is Trigger.Battery || it is Trigger.Time || it is Trigger.Geofence || it is Trigger.GearChange || it is Trigger.Threshold }
    }

    private suspend fun signalLoop() {
        var lastGpsMs = 0L
        var lastAcc: String? = null
        while (kotlin.coroutines.coroutineContext.isActive) {
            val flows = store.flows.value
            val st = c.vehicle.state.value
            val now = System.currentTimeMillis()
            // Türetilmiş sinyaller: yalnız yeni GPS örneğinde.
            val g = st.gps
            var decelV: Double? = null
            if (g != null && g.timeMs != lastGpsMs && (st.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000) {
                lastGpsMs = g.timeMs
                decelV = decel.onSample(g.timeMs, g.speedKmh.toDouble())
                grade.onSample(g.latitude, g.longitude, g.altitudeM, g.speedKmh, g.accuracyM)
            } else if (g == null) decel.reset()
            driveMinutes = driveTimer.onSample(now, g?.takeIf { (st.gpsFixAgeMs ?: Long.MAX_VALUE) < 5_000 }?.speedKmh?.toDouble())
            val s = signalsOf(st, now, decelV)
            lastSignals = s
            // Araç açılışı: doğrulanmış kaynaktan ACC kapalı → açık geçişi.
            if (!st.isDemo) {
                val acc = st.snapshot.rawReadings["acc"]?.lowercase()
                if (lastAcc != null && acc != null && lastAcc in OFF_VALUES && acc !in OFF_VALUES) {
                    c.scope.launch { dispatch(AutomationEvent.Startup(StartupSource.VEHICLE)) }
                }
                if (acc != null) lastAcc = acc
            }
            if (!valet() && needsSignals(flows)) {
                val r = lock.withLock { engine.onSignals(flows, s) }
                r.fires.forEach { execute(it.flow, it.reason) }
            }
            // Arka planda / ekran kapalıyken / ısınmada yavaşla (en çok ×3: CarPlay öndeyken de makul tepki).
            delay(com.bivaydi.premium.core.vehicle.perf.RuntimePace.scaled(if (needsSignals(flows)) 1_000L else 5_000L, maxFactor = 3))
        }
    }

    private fun signalsOf(st: com.bivaydi.premium.core.vehicle.model.VehicleState, now: Long, decelV: Double?): AutomationSignals {
        val t = LocalDateTime.now()
        return AutomationSignals.fromVehicle(
            st, now, t.toLocalDate().toEpochDay(), t.dayOfWeek.value, t.hour * 60 + t.minute,
            outsideTempC = outsideTempC, gradePct = grade.grade, decelMs2 = decelV,
            // Yağış: hava durumu önbelleğinden (15 dk dilim); veri 2 saatten eskiyse yok → tetik çalışmaz.
            precipMmH = runCatching { com.bivaydi.premium.feature.launcher.weather.WeatherRepository.precipNowMmH(now) }.getOrNull(),
            driveMin = driveMinutes,
        )
    }

    private fun currentSignals(): AutomationSignals = signalsOf(c.vehicle.state.value, System.currentTimeMillis(), null)

    private suspend fun dispatch(e: AutomationEvent) {
        if (valet()) {
            if (e is AutomationEvent.ButtonPress) showBanner("Otomasyonlar duraklatıldı", "Vale modu açık")
            return
        }
        val flows = store.flows.value
        val s = currentSignals()
        val r = lock.withLock { engine.onEvent(flows, e, s, System.currentTimeMillis()) }
        r.fires.forEach { execute(it.flow, it.reason) }
        // Düğmede neden çalışmadığını kullanıcı görsün ve günlüğe düşsün.
        if (e is AutomationEvent.ButtonPress) r.skips.forEach { sk ->
            showBanner(sk.flow.name, sk.reason)
            store.appendLog(RunRecord(System.currentTimeMillis(), sk.flow.id, sk.flow.name, "Kısayol düğmesi", false, skipped = sk.reason))
        }
    }

    /** Kısayol düğmesi / widget / alt çubuk / başlatıcı kısayolu. */
    fun press(flowId: String) { c.scope.launch { dispatch(AutomationEvent.ButtonPress(flowId)) } }

    /** Düzenleyicideki "Şimdi dene": tetik ve koşullar atlanır, eylemler bir kez çalışır. */
    fun tryNow(flow: AutomationFlow) {
        if (valet()) { showBanner("Otomasyonlar duraklatıldı", "Vale modu açık"); return }
        execute(flow, "Elle deneme")
    }

    private fun execute(flow: AutomationFlow, reason: String) {
        c.scope.launch {
            _running.value = _running.value + flow.id
            val steps = ArrayList<String>()
            var ok = true
            try {
                val s = currentSignals()
                for (a in flow.actions) {
                    val res = runCatching { actions.run(a, s) }.getOrElse { AutomationActions.StepResult(false, "hata: ${it.message ?: it.javaClass.simpleName}") }
                    steps += "${if (res.ok) "✓" else "✗"} ${AutomationText.action(a)} — ${res.detail}"
                    if (!res.ok) ok = false
                }
            } finally {
                _running.value = _running.value - flow.id
            }
            store.appendLog(RunRecord(System.currentTimeMillis(), flow.id, flow.name, reason, ok, steps))
            Log.i(TAG, "Akış \"${flow.name}\" çalıştı ($reason): ${if (ok) "tamam" else "hatalı adım var"}")
        }
    }

    /** Akış kaydedilince kenar durumunu sıfırla (yeni tetik taban çizgisini yeniden kursun). */
    fun onFlowSaved(id: String) { c.scope.launch { lock.withLock { engine.resetFlow(id) } } }

    // ---- direksiyon medya tuşu

    /**
     * MainActivity.dispatchKeyEvent'ten. Yalnız bu tuşu dinleyen etkin bir akış varsa tüketir (true);
     * kısa basışı dinleyen akış yoksa tuşun olağan işi (sonraki/önceki/oynat) yine yapılır.
     * Not: DiLink direksiyon tuşlarını çoğunlukla medya oturumuna yollar; olay yalnız uygulama odaktayken gelir.
     */
    fun onKeyEvent(e: KeyEvent): Boolean {
        val key = when (e.keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> MediaKey.NEXT
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> MediaKey.PREVIOUS
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> MediaKey.PLAY_PAUSE
            else -> return false
        }
        val flows = store.flows.value
        if (valet() || !engine.listens(flows, key)) return false
        val press = when (e.action) {
            KeyEvent.ACTION_DOWN -> keys.onDown(key, e.eventTime, e.repeatCount)
            KeyEvent.ACTION_UP -> keys.onUp(key, e.eventTime)
            else -> null
        }
        if (press != null) {
            val listensPress = flows.any { f -> f.enabled && f.triggers.any { it is Trigger.MediaKeyPress && it.key == key && it.press == press } }
            if (listensPress) c.scope.launch { dispatch(AutomationEvent.MediaKeyEvent(key, press)) }
            else if (press == Press.SHORT) defaultMediaKey(key)
        }
        return true
    }

    private fun defaultMediaKey(k: MediaKey) = when (k) {
        MediaKey.NEXT -> com.bivaydi.premium.feature.media.NowPlaying.next()
        MediaKey.PREVIOUS -> com.bivaydi.premium.feature.media.NowPlaying.previous()
        MediaKey.PLAY_PAUSE -> com.bivaydi.premium.feature.media.NowPlaying.playPause()
    }

    // ---- Bluetooth / Wi-Fi (yalnız OKUMA: sistem yayınları; yalnız dinleyen etkin akış varken kayıtlı)

    private var btReceiver: BroadcastReceiver? = null

    private fun syncBluetooth(need: Boolean) {
        val cur = btReceiver
        if (need && cur == null) {
            val r = object : BroadcastReceiver() {
                @android.annotation.SuppressLint("MissingPermission")
                override fun onReceive(context: Context, intent: Intent) {
                    val connected = when (intent.action) {
                        BluetoothDevice.ACTION_ACL_CONNECTED -> true
                        BluetoothDevice.ACTION_ACL_DISCONNECTED -> false
                        else -> return
                    }
                    @Suppress("DEPRECATION")
                    val dev: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    // API 31: ad/adres BLUETOOTH_CONNECT ister; izin yoksa null (süzgeçsiz akışlar yine çalışır).
                    val name = runCatching { dev?.name }.getOrNull()
                    val address = runCatching { dev?.address }.getOrNull()
                    c.scope.launch { dispatch(AutomationEvent.BluetoothChanged(connected, name, address)) }
                }
            }
            val ok = runCatching {
                app.registerReceiver(r, IntentFilter().apply {
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                })
            }.isSuccess
            if (ok) btReceiver = r else Log.w(TAG, "Bluetooth alıcısı kaydedilemedi")
        } else if (!need && cur != null) {
            runCatching { app.unregisterReceiver(cur) }
            btReceiver = null
        }
    }

    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var wifiSsid: String? = null
    @Volatile private var wifiUp: Boolean? = null

    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("MissingPermission")
    private fun currentSsid(): String? = runCatching {
        // targetSdk 31: WifiManager.connectionInfo konum izni + açık konumla SSID verir; yoksa "<unknown ssid>".
        AutomationEngine.cleanSsid(app.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid)
    }.getOrNull()

    private fun syncWifi(need: Boolean) {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        val cur = wifiCallback
        if (need && cur == null) {
            // Taban çizgisi: kayıt anındaki durum olay sayılmaz (açılışta zaten bağlıyken "bağlanınca" çalışmasın).
            wifiUp = runCatching { cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }.getOrDefault(false)
            if (wifiUp == true) wifiSsid = currentSsid()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    c.scope.launch {
                        delay(1_500)  // SSID otursun
                        val ssid = currentSsid()
                        val was = wifiUp
                        wifiUp = true
                        if (ssid != null) wifiSsid = ssid
                        if (was == false) dispatch(AutomationEvent.WifiChanged(true, ssid))
                    }
                }

                override fun onLost(network: Network) {
                    c.scope.launch {
                        val was = wifiUp
                        wifiUp = false
                        if (was == true) dispatch(AutomationEvent.WifiChanged(false, wifiSsid))
                    }
                }
            }
            val ok = runCatching {
                cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb)
            }.isSuccess
            if (ok) wifiCallback = cb else Log.w(TAG, "Wi-Fi geri çağrısı kaydedilemedi")
        } else if (!need && cur != null) {
            runCatching { cm.unregisterNetworkCallback(cur) }
            wifiCallback = null
            wifiUp = null
        }
    }

    // ---- açılış alıcısı ve başlatıcı kısayolları

    /** Araç açılışı tetiği olan etkin akış varsa BOOT alıcısını aç; yoksa kapat (gereksiz yere süreç başlatılmasın). */
    private fun syncBootReceiver(flows: List<AutomationFlow>) {
        val need = flows.any { f -> f.enabled && f.triggers.any { it is Trigger.Startup && it.source != StartupSource.APP } }
        runCatching {
            app.packageManager.setComponentEnabledSetting(
                ComponentName(app, AutomationBootReceiver::class.java),
                if (need) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    /** Düğme tetikli etkin akışlar → başlatıcı (uzun bas) kısayolları; en çok 4. */
    private fun syncLauncherShortcuts(flows: List<AutomationFlow>) {
        runCatching {
            val list = flows.filter { it.enabled && it.hasButton }.take(4).map { f ->
                ShortcutInfoCompat.Builder(app, "auto_${f.id}")
                    .setShortLabel(f.name.take(24))
                    .setIcon(IconCompat.createWithResource(app, android.R.drawable.ic_media_play))
                    .setIntent(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA_RUN, f.id))
                    .build()
            }
            ShortcutManagerCompat.setDynamicShortcuts(app, list)
        }
    }

    companion object {
        private const val TAG = "BivaydiAuto"
        const val EXTRA_RUN = "automation_run"
        private const val STARTUP_DELAY_MS = 4_000L
        private const val BOOT_WINDOW_MS = 10 * 60_000L
        private val OFF_VALUES = setOf("off", "0", "false", "lock")

        /** BOOT_COMPLETED alıcısı işaretler (süreç önyüklemeyle başladı). */
        @Volatile var bootPending = false

        fun of(ctx: Context): AutomationRunner = (ctx.applicationContext as com.bivaydi.premium.BivaydiApp).container.automation
    }
}
