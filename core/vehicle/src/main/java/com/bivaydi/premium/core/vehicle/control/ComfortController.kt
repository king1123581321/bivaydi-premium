package com.bivaydi.premium.core.vehicle.control

import android.content.Context
import android.util.Log
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Konfor komutlarının tek giriş noktası: politika ([ComfortControlPolicy]) → arka uç → geri okuma → günlük.
 * Ana anahtar kapalıyken hiçbir arka uç çağrılmaz (tanılama taraması dahil). Komutlar sırayla (tek tek) gider.
 * Arka uç sırası: **BYDAuto (klima) > CarPropertyManager > desteklenmiyor** ([ComfortBackendSelection]).
 */
class ComfortController(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val vehicle: StateFlow<VehicleState>,
    /** Öncelik sırasıyla. */
    private val backends: List<ComfortBackend> = listOf(BydAutoComfortBackend(context), CarPropertyComfortBackend(context)),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_comfort", Context.MODE_PRIVATE)
    private val fallback = UnsupportedComfortBackend()
    private val policy = ComfortControlPolicy()
    private val mutex = Mutex()

    private val _diagnostics = MutableStateFlow(ComfortDiagnostics.NotProbed)
    val diagnostics: StateFlow<ComfortDiagnostics> = _diagnostics.asStateFlow()

    private val _state = MutableStateFlow(ComfortReadState())
    /** Aracın bildirdiği son konfor durumu (okunamayan alan null). */
    val state: StateFlow<ComfortReadState> = _state.asStateFlow()

    private val _log = MutableStateFlow(ComfortLog.decode(prefs.getString(KEY_LOG, null)))
    val log: StateFlow<List<ComfortLogEntry>> = _log.asStateFlow()

    @Volatile private var selected: ComfortBackend? = null
    private val active: ComfortBackend get() = selected?.takeIf { _diagnostics.value.anyWritable } ?: fallback

    /** Ana anahtar açık VE özellik bu araçta yazılabilir mi (UI bunu görmezse özelliği gizler / eski davranışa döner). */
    fun available(f: ComfortFeature): Boolean = settings.comfortControls.value && _diagnostics.value.writable(f)

    /** Tanılama taraması + durum okuması. Ana anahtar kapalıyken araç servisine dokunmaz. */
    suspend fun probe(): ComfortDiagnostics {
        if (!settings.comfortControls.value) {
            val d = ComfortDiagnostics("—", ComfortControlPolicy.MASTER_OFF, emptyList(), clock())
            _diagnostics.value = d
            return d
        }
        val all: List<ComfortDiagnostics> = backends.map { b ->
            runCatching { b.probe() }.getOrElse { ComfortDiagnostics(b.name, "Tarama hatası: ${it.message}", emptyList(), clock()) }
        }
        val idx = ComfortBackendSelection.choose(all)
        selected = idx?.let { backends[it] }
        val d = ComfortBackendSelection.combine(all, clock())
        _diagnostics.value = d
        refreshState()
        return d
    }

    fun probeAsync() { scope.launch(Dispatchers.IO) { probe() } }

    suspend fun refreshState() {
        if (!settings.comfortControls.value || !_diagnostics.value.features.any { it.readable }) return
        val b = selected ?: return
        _state.value = runCatching { b.readState() }.getOrElse { ComfortReadState() }
    }

    /** Komutu politikadan geçirip gönderir; sonuç her durumda günlüğe yazılır. */
    suspend fun send(cmd: ComfortCommand, origin: ComfortOrigin): ComfortResult = mutex.withLock {
        val v = ComfortVehicleContext.from(vehicle.value)
        val decision = policy.checkAndRecord(
            cmd, origin,
            masterOn = settings.comfortControls.value,
            unlockAutomationAllowed = settings.comfortUnlockAutomation.value,
            v = v, nowMs = clock(),
        )
        val result: ComfortResult = when (decision) {
            is ComfortDecision.Deny -> ComfortResult.Denied(decision.reason)
            ComfortDecision.Allow -> {
                if (!_diagnostics.value.writable(cmd.feature)) {
                    ComfortResult.Unsupported("${cmd.feature.label} bu araçta yazılabilir değil (tanılamaya bakın)")
                } else {
                    runCatching { active.execute(cmd) }.getOrElse { ComfortResult.Failed("${it.javaClass.simpleName}: ${it.message}") }
                }
            }
        }
        record(ComfortLogEntry(clock(), origin, ComfortText.label(cmd), result.kind, result.ok, result.detail))
        if (result is ComfortResult.Done) refreshState()
        result
    }

    /** UI için: arka planda gönderir, sonucu ana iş parçacığına değil geri çağırmaya verir. */
    fun sendAsync(cmd: ComfortCommand, origin: ComfortOrigin = ComfortOrigin.USER, onResult: (ComfortResult) -> Unit = {}) {
        scope.launch(Dispatchers.IO) { onResult(send(cmd, origin)) }
    }

    /** Koltuk ısıtma kademesini döndürür (0→1→…→max→0). Mevcut kademe okunamazsa null (çağıran eski davranışa döner). */
    fun nextSeatHeat(seat: SeatPos): ComfortCommand? {
        val s = _state.value
        val cur = s.seatHeat[seat] ?: return null
        val max = s.seatHeatRange?.last?.takeIf { it > 0 } ?: return null
        return ComfortCommand.SeatHeat(seat, if (cur.coerceAtLeast(0) >= max) 0 else cur.coerceAtLeast(0) + 1)
    }

    /** Ön cam buz çözmeyi tersine çevirir; mevcut durum okunamazsa null. */
    fun toggleDefrost(target: DefrostTarget): ComfortCommand? {
        val s = _state.value
        val cur = (if (target == DefrostTarget.FRONT) s.defrostFront else s.defrostRear) ?: return null
        return ComfortCommand.Defrost(target, !cur)
    }

    private fun record(e: ComfortLogEntry) {
        val l = ComfortLog.append(_log.value, e)
        _log.value = l
        prefs.edit().putString(KEY_LOG, ComfortLog.encode(l)).apply()
        Log.i(TAG, "${e.origin.label}: ${e.command} → ${e.kind} (${e.detail})")
    }

    fun clearLog() {
        _log.value = emptyList()
        prefs.edit().remove(KEY_LOG).apply()
    }

    /** Ana anahtar açılıp kapanınca tanılamayı tazeler. */
    fun start() {
        scope.launch {
            settings.comfortControls.collect { on ->
                policy.reset()
                if (on) probe() else {
                    _diagnostics.value = ComfortDiagnostics.NotProbed
                    _state.value = ComfortReadState()
                    selected = null
                }
            }
        }
    }

    companion object {
        private const val TAG = "ComfortController"
        private const val KEY_LOG = "log"
    }
}
