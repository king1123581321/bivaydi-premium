package com.bivaydi.premium.core.vehicle.net

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.NetworkInterface

data class InterfaceAddress(val iface: String, val address: String) {
    /** Hotspot arayüzleri cihazdan cihaza değişir (ap0, swlan0, wlan1, softap0). Sezgisel. */
    val looksLikeHotspot: Boolean
        get() = iface.startsWith("ap") || iface.startsWith("swlan") || iface.startsWith("softap")
}

data class ConnectivityReport(
    val activeTransport: String,
    val wifiEnabled: Boolean,
    val wifiSsid: String?,
    val wifiRssi: Int?,
    val wifiLinkMbps: Int?,
    val wifiFrequencyMhz: Int?,
    val addresses: List<InterfaceAddress>,
    val bluetoothEnabled: Boolean?,
    val bondedBluetooth: List<String>,
    val usbDevices: List<String>,
    val usbAccessories: List<String>,
    val batteryCurrentMa: Int?,
    val notes: List<String>,
) {
    val hotspotLikelyActive: Boolean get() = addresses.any { it.looksLikeHotspot }
}

/** Gerçek Wi-Fi / Bluetooth / USB / ağ arayüzü durumu. Hiçbir şeyi değiştirmez (salt okunur). */
class ConnectivityDiagnostics(private val context: Context) {

    @Suppress("DEPRECATION")
    fun snapshot(): ConnectivityReport {
        val notes = mutableListOf<String>()
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val transport = when {
            caps == null -> "Bağlantı yok"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Hücresel"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_USB) -> "USB"
            else -> "Diğer"
        }

        val wm = context.applicationContext.getSystemService(WifiManager::class.java)
        val info = runCatching { wm?.connectionInfo }.getOrNull()
        val ssid = info?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        if (info != null && ssid == null) notes += "SSID için konum izni ve konum servisi açık olmalı."

        val addresses = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { ni ->
                    ni.inetAddresses.toList().filterIsInstance<Inet4Address>()
                        .map { InterfaceAddress(ni.name, it.hostAddress ?: "") }
                }
        }.getOrDefault(emptyList())

        val btGranted = Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val bonded = if (btGranted) runCatching {
            adapter?.bondedDevices?.map { "${it.name ?: "?"} (${it.address})" }.orEmpty()
        }.getOrDefault(emptyList()) else {
            notes += "Bluetooth cihaz listesi için 'Yakındaki cihazlar' izni gerekli."
            emptyList()
        }

        val usb = context.getSystemService(UsbManager::class.java)
        val usbDevices = runCatching {
            usb?.deviceList?.values?.map { d ->
                val name = runCatching { d.productName }.getOrNull() ?: d.deviceName
                "%s  VID:%04X PID:%04X".format(name, d.vendorId, d.productId)
            }.orEmpty()
        }.getOrDefault(emptyList())
        val accessories = runCatching {
            usb?.accessoryList?.map { "${it.manufacturer} ${it.model}" }.orEmpty()
        }.getOrDefault(emptyList())

        // Telefonlarda USB/şarj akımı; araç ünitesinde batarya yoksa genelde 0 veya MIN_VALUE döner.
        val current = runCatching {
            context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                ?.takeIf { it != Int.MIN_VALUE && it != 0 }
                ?.let { it / 1000 }
        }.getOrNull()

        return ConnectivityReport(
            activeTransport = transport,
            wifiEnabled = wm?.isWifiEnabled == true,
            wifiSsid = ssid,
            wifiRssi = info?.rssi?.takeIf { it > -127 },
            wifiLinkMbps = info?.linkSpeed?.takeIf { it > 0 },
            wifiFrequencyMhz = info?.frequency?.takeIf { it > 0 },
            addresses = addresses,
            bluetoothEnabled = adapter?.let { runCatching { it.isEnabled }.getOrNull() },
            bondedBluetooth = bonded,
            usbDevices = usbDevices,
            usbAccessories = accessories,
            batteryCurrentMa = current,
            notes = notes,
        )
    }

    /** Ağdaki telefonların yerel HTTP rota alıcısına ulaşabileceği IPv4 adresleri. */
    fun lanAddresses(): List<InterfaceAddress> = snapshot().addresses.filter {
        it.iface.startsWith("wlan") || it.looksLikeHotspot || it.iface.startsWith("eth")
    }
}
