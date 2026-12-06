package com.bivaydi.premium.core.vehicle

/**
 * "Tüm sürüş kilitlerini kaldır" (sahibin açık isteği, 2026-12-06). Varsayılan KAPALI; açıkken video-P kilidi,
 * 360° P/R kapısı ve "yalnız dururken" mod kontrolleri devre dışı. Değer AppSettings.allLocksOff'tan yansıtılır.
 * Geliştiricinin uzaktan (CarLink) ekran değiştirme reddini ETKİLEMEZ.
 */
object SafetyOverride {
    @Volatile var allLocksOff: Boolean = false
}
