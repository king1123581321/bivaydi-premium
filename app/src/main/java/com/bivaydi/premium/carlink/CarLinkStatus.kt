package com.bivaydi.premium.carlink

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import com.bivaydi.premium.AppContainer
import com.bivaydi.premium.BuildConfig
import com.bivaydi.premium.DiPlayBridge
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundProbe
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub
import com.bivaydi.premium.feature.navigation.vision.LocalAiEngine
import com.bivaydi.premium.feature.navigation.vision.ThermalLevel
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Arayüzden CarLink'e akan küçük durum parçaları (BivaydiRoot yazar). */
object CarLinkUiBus {
    /** Ana etkinlikte seçili sekme/alt sayfa. */
    val activeTab = MutableStateFlow("home")
    /** Gösterge bağlantı durumu metni (BivaydiRoot'taki otomatik bağlanma döngüsü). */
    val clusterStatus = MutableStateFlow<String?>(null)
}

/**
 * `status.json` üreticisi. YALNIZ okuma; konum koordinatı, Wi-Fi adı, Bluetooth adresi gibi kişisel veri GÖNDERİLMEZ.
 * Demo (MOCK) kaynakta OEM değerleri (SoC, menzil) gerçek gibi gösterilmez: null + `demoValuesHidden: true`.
 */
class CarLinkStatusCollector(private val app: Context, private val c: AppContainer) {

    fun build(deviceId: String, extra: JSONObject, resumedActivity: String?, surroundOpen: Boolean, clusterWindowShown: Boolean, surround: SurroundProbe?): JSONObject {
        val now = System.currentTimeMillis()
        val root = JSONObject()
        root.put("schema", 1)
        root.put("generatedAt", CarLinkPaths.stamp(now))
        root.put("device", deviceId)
        root.put("app", JSONObject()
            .put("versionName", BuildConfig.VERSION_NAME)
            .put("versionCode", BuildConfig.VERSION_CODE)
            .put("uptimeS", (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()) / 1000)
            .put("sdk", android.os.Build.VERSION.SDK_INT)
            .put("build", android.os.Build.DISPLAY))
        root.put("screen", JSONObject()
            .put("activeTab", CarLinkUiBus.activeTab.value)
            .put("resumedActivity", resumedActivity ?: JSONObject.NULL)
            .put("surroundOpen", surroundOpen))

        safe(root, "vehicle") { vehicle() }
        safe(root, "carProperty") { carProperty() }
        safe(root, "overDrive") {
            val s = c.vehicle.state.value
            JSONObject().put("active", c.vehicle.activeSource.value == DataSourceKind.OVERDRIVE)
                .put("activeSource", c.vehicle.activeSource.value.name)
                .put("snapshotAgeMs", now - s.snapshot.timestampMs)
        }
        safe(root, "carPlay") { carPlay() }
        safe(root, "media") { media(now) }
        safe(root, "cluster") {
            JSONObject().put("status", CarLinkUiBus.clusterStatus.value ?: JSONObject.NULL)
                .put("windowShown", clusterWindowShown)
                .put("yieldToCarPlay", c.settings.yieldClusterToCarPlay.value)
        }
        safe(root, "hud") {
            JSONObject().put("broadcastEnabled", c.settings.hudBroadcastEnabled.value)
                .put("receiverInstalled", c.hud.isReceiverInstalled())
                .put("diagnostics", c.hud.diagnostics())
        }
        safe(root, "ai") { ai() }
        safe(root, "camera") {
            val d = c.dashcam.state.value
            JSONObject().put("dashcam", when (d) {
                is DashcamState.Idle -> "idle"
                is DashcamState.Previewing -> "previewing ${d.cameraId} ${d.size}"
                is DashcamState.Recording -> "recording ${d.cameraId} ${d.size} seg=${d.segments}"
                is DashcamState.Error -> "error: ${d.message}"
            })
        }
        safe(root, "surround") { surround(surround) }
        safe(root, "gps") { gps() }
        safe(root, "thermal") {
            val pm = app.getSystemService(PowerManager::class.java)
            val st = pm?.currentThermalStatus ?: 0
            JSONObject().put("status", st).put("level", ThermalLevel.fromPowerManager(st).name)
        }
        safe(root, "memory") { memory() }
        safe(root, "network") { JSONObject().put("transport", c.connectivity.snapshot().activeTransport) }
        root.put("carlink", extra)
        return root
    }

    private fun vehicle(): JSONObject {
        val s = c.vehicle.state.value
        val snap = s.snapshot
        val o = JSONObject()
            .put("source", snap.source.name)
            .put("isDemo", s.isDemo)
            .put("speedKmh", s.displaySpeedKmh.toDouble())
            .put("gear", if (s.isDemo && com.bivaydi.premium.core.vehicle.model.CarPropertyField.GEAR !in snap.carPropertyFields) "UNKNOWN" else snap.gear.name)
            .put("turnSignal", s.turnSignal?.name ?: JSONObject.NULL)
            .put("carPropertyFields", JSONArray(snap.carPropertyFields.map { it.name }))
        if (s.isDemo) {
            o.put("socPercent", JSONObject.NULL).put("rangeKm", JSONObject.NULL).put("demoValuesHidden", true)
        } else {
            o.put("socPercent", snap.socPercent?.toDouble() ?: JSONObject.NULL)
                .put("rangeKm", snap.rangeKm?.toDouble() ?: JSONObject.NULL)
                .put("powerKw", snap.powerKw?.toDouble() ?: JSONObject.NULL)
        }
        return o
    }

    private fun carProperty(): JSONObject {
        val p = c.vehicle.carProperty.probe.value
        return JSONObject().put("tried", p.tried).put("libraryPresent", p.libraryPresent)
            .put("automotiveFeature", p.automotiveFeature).put("connected", p.connected)
            .put("anyReadable", p.anyReadable).put("error", p.error ?: JSONObject.NULL)
            .put("probedAt", if (p.probedAtMs > 0) CarLinkPaths.stamp(p.probedAtMs) else JSONObject.NULL)
            .put("props", JSONArray().also { a ->
                p.props.forEach { r ->
                    a.put(JSONObject().put("name", r.name).put("status", r.status.name)
                        .put("permissionGranted", r.permissionGranted ?: JSONObject.NULL).put("detail", r.detail ?: JSONObject.NULL))
                }
            })
    }

    private fun carPlay(): JSONObject {
        val access = runCatching { NotificationManagerCompat.getEnabledListenerPackages(app).contains(app.packageName) }.getOrDefault(false)
        val g = CarPlayGuidanceHub.guidance.value
        return JSONObject()
            .put("diPlayInstalled", DiPlayBridge.isInstalled(app))
            .put("iPhoneOnUsb", DiPlayBridge.iPhoneOnUsb(app))
            .put("notificationAccess", access)
            .put("guidance", g?.let { CarPlayGuidanceHub.describe(it).ifBlank { it.instruction ?: "" } } ?: JSONObject.NULL)
            // Yalnız navigasyon kaynaklarının (DiPlay vb.) son 10 bildirimi; CarPlayGuidanceHub başka paketleri zaten almaz.
            .put("recentNavNotifications", JSONArray().also { a ->
                CarPlayGuidanceHub.recent.value.take(10).forEach { e ->
                    a.put(JSONObject().put("package", e.packageName).put("title", e.title).put("text", e.text)
                        .put("parsed", e.parsed ?: JSONObject.NULL).put("at", CarLinkPaths.stamp(e.wallMs)))
                }
            })
    }

    /** Şimdi Çalınıyor kaynak durumu (parça adı / sanatçı GÖNDERİLMEZ). */
    private fun media(now: Long): JSONObject {
        val np = com.bivaydi.premium.feature.media.NowPlaying
        val sp = com.bivaydi.premium.feature.media.SpotifyBridge
        val shown = np.state.value
        return JSONObject()
            .put("listenerGranted", np.hasAccess(app))
            .put("sessionController", np.hasSession)
            .put("spotifyInstalled", sp.isInstalled(app))
            .put("spotifyBroadcastSeen", sp.seen)
            .put("spotifyLastBroadcastAgeS", if (sp.seen) (now - sp.lastSeenWallMs) / 1000 else JSONObject.NULL)
            .put("shownSource", shown?.takeIf { it.title.isNotBlank() }?.source?.name ?: JSONObject.NULL)
            .put("playing", shown?.playing ?: false)
    }

    private fun ai(): JSONObject {
        val engine = LocalAiEngine.peek() ?: return JSONObject().put("created", false)
        val st = engine.status.value
        return JSONObject().put("created", true)
            .put("phase", st.phase.name)
            .put("accelerator", st.accelerator?.label ?: JSONObject.NULL)
            .put("fpsCap", st.fpsCap)
            .put("thermal", st.thermal.name)
            .put("thermalLimited", st.thermalLimited)
            .put("lastInferenceMs", st.lastInferenceMs)
            .put("consecutiveFailures", st.consecutiveFailures)
            .put("model", engine.modelState.value.javaClass.simpleName)
            .put("modelSource", (engine.modelState.value as? com.bivaydi.premium.feature.navigation.vision.ModelState.Ready)?.source?.name ?: JSONObject.NULL)
            .put("lastError", st.lastError ?: JSONObject.NULL)
            .put("cpuOnly", st.cpuOnly)
            .put("events", JSONArray().also { a ->
                engine.eventLog.value.forEach { e -> a.put(JSONObject().put("t", e.wallMs).put("kind", e.kind.name).put("msg", e.message)) }
            })
    }

    private fun surround(p: SurroundProbe?): JSONObject {
        if (p == null) return JSONObject().put("probed", false)
        return JSONObject().put("probed", true)
            .put("permission", p.permissionGranted)
            .put("listError", p.listError ?: JSONObject.NULL)
            .put("cameras", JSONArray().also { a ->
                p.cameras.forEach { d ->
                    a.put(JSONObject().put("id", d.id).put("physicalOf", d.physicalOf ?: JSONObject.NULL)
                        .put("facing", d.lensFacing).put("level", d.hardwareLevel)
                        .put("maxPreview", d.maxPreviewSize ?: JSONObject.NULL).put("error", d.error ?: JSONObject.NULL))
                }
            })
            .put("notes", JSONArray(p.notes))
    }

    private fun gps(): JSONObject {
        val s = c.vehicle.state.value
        val g = s.gps ?: return JSONObject().put("fix", false)
        // Koordinat GÖNDERİLMEZ: yalnız kalite.
        return JSONObject().put("fix", true)
            .put("fixAgeMs", s.gpsFixAgeMs ?: JSONObject.NULL)
            .put("accuracyM", g.accuracyM.toDouble())
            .put("speedFromDoppler", g.speedFromDoppler)
            .put("hasBearing", g.hasBearing)
            .put("hasAltitude", g.altitudeM != null)
    }

    private fun memory(): JSONObject {
        val rt = Runtime.getRuntime()
        val mi = ActivityManager.MemoryInfo()
        runCatching { app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(mi) }
        return JSONObject()
            .put("javaUsedMb", (rt.totalMemory() - rt.freeMemory()) / MB)
            .put("javaMaxMb", rt.maxMemory() / MB)
            .put("nativeHeapMb", Debug.getNativeHeapAllocatedSize() / MB)
            .put("systemAvailMb", mi.availMem / MB)
            .put("systemTotalMb", mi.totalMem / MB)
            .put("systemLowMemory", mi.lowMemory)
            // Bellek Temizleyici özeti (paket adı yok); ekran hiç açılmadıysa null.
            .put("cleaner", com.bivaydi.premium.memory.MemoryCleaner.peek()?.carLinkSummary() ?: JSONObject.NULL)
    }

    private inline fun safe(root: JSONObject, key: String, block: () -> JSONObject) {
        root.put(key, try { block() } catch (e: Exception) { JSONObject().put("error", e.javaClass.simpleName) })
    }

    private companion object { const val MB = 1024L * 1024L }
}
