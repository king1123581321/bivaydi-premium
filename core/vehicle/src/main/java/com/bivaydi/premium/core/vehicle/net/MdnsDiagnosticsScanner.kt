package com.bivaydi.premium.core.vehicle.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class MdnsService(val name: String, val type: String)

data class MdnsScanState(val services: List<MdnsService>, val errors: List<String>)

/**
 * Gerçek mDNS/DNS-SD keşfi (`NsdManager`). AirPlay alıcıları `_airplay._tcp` ve
 * `_raop._tcp` yayınlar (openairplay spec). Yalnızca keşif/teşhis yapar;
 * AirPlay/CarPlay protokolü uygulanmaz (Apple MFi gerektirir).
 */
class MdnsDiagnosticsScanner(private val context: Context) {

    companion object {
        val DEFAULT_TYPES = listOf("_airplay._tcp.", "_raop._tcp.", "_googlecast._tcp.")
    }

    fun scan(types: List<String> = DEFAULT_TYPES): Flow<MdnsScanState> = callbackFlow {
        val nsd = context.getSystemService(NsdManager::class.java)
        if (nsd == null) {
            trySend(MdnsScanState(emptyList(), listOf("NsdManager yok")))
            close(); return@callbackFlow
        }
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = runCatching { wifi?.createMulticastLock("bivaydi-mdns")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        val found = LinkedHashMap<String, MdnsService>()
        val errors = mutableListOf<String>()
        fun publish() { trySend(MdnsScanState(found.values.toList(), errors.toList())) }

        val listeners = types.map { type ->
            type to object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onServiceFound(info: NsdServiceInfo) {
                    synchronized(found) { found["${info.serviceType}|${info.serviceName}"] = MdnsService(info.serviceName, info.serviceType) }
                    publish()
                }
                override fun onServiceLost(info: NsdServiceInfo) {
                    synchronized(found) { found.remove("${info.serviceType}|${info.serviceName}") }
                    publish()
                }
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    errors += "$serviceType başlatılamadı (kod $errorCode)"; publish()
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
        }
        listeners.forEach { (type, l) ->
            runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) }
                .onFailure { errors += "$type: ${it.message}" }
        }
        publish()
        awaitClose {
            listeners.forEach { (_, l) -> runCatching { nsd.stopServiceDiscovery(l) } }
            runCatching { lock?.release() }
        }
    }
}
