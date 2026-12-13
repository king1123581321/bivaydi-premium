package com.bivaydi.premium.core.vehicle.tripcomputer

import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Process
import android.provider.Settings
import android.telephony.TelephonyManager
import com.bivaydi.premium.core.vehicle.KeyValueStore

/**
 * Bu dönem kullanılan mobil veri (salt okunur). `NetworkStatsManager.querySummaryForDevice(TYPE_MOBILE, null, …)`:
 * API 29+'da abone kimliği `null` → tüm mobil ağlar (READ_PHONE_STATE gerekmez). Gereken tek izin "Kullanım erişimi"
 * (PACKAGE_USAGE_STATS, manifestte zaten var; Android 13/14'e özgü değil). İzin yoksa [MobileDataState.NoPermission].
 */
class MobileDataUsageReader(context: Context, private val store: KeyValueStore) {
    private val app = context.applicationContext

    var quotaBytes: Long?
        get() = store.getString(KEY_QUOTA)?.toLongOrNull()?.takeIf { it > 0 }
        set(v) = store.putString(KEY_QUOTA, (v ?: 0L).toString())

    var resetDay: Int
        get() = store.getString(KEY_RESET_DAY)?.toIntOrNull()?.coerceIn(1, 31) ?: 1
        set(v) = store.putString(KEY_RESET_DAY, v.coerceIn(1, 31).toString())

    fun hasUsageAccess(): Boolean = runCatching {
        val ops = app.getSystemService(AppOpsManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName) == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** Kullanıcının izni vereceği sistem ekranı (Kullanım erişimi). */
    fun usageAccessIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun read(nowMs: Long = System.currentTimeMillis()): MobileDataState {
        val tm = app.getSystemService(TelephonyManager::class.java)
        val simState = runCatching { tm?.simState }.getOrNull()
        if (tm == null || simState == TelephonyManager.SIM_STATE_ABSENT) return MobileDataState.NoSim
        if (!hasUsageAccess()) return MobileDataState.NoPermission
        val nsm = app.getSystemService(NetworkStatsManager::class.java)
            ?: return MobileDataState.Unavailable("Ağ istatistik servisi yok")
        val start = MobileDataQuota.periodStartMs(nowMs, resetDay)
        return try {
            val bucket = nsm.querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, start, nowMs)
            val used = (bucket?.rxBytes ?: 0L) + (bucket?.txBytes ?: 0L)
            MobileDataState.Ok(
                usedBytes = used,
                periodStartMs = start,
                quotaBytes = quotaBytes,
                operatorName = runCatching { tm.simOperatorName }.getOrNull()?.takeIf { it.isNotBlank() },
            )
        } catch (e: SecurityException) {
            MobileDataState.NoPermission
        } catch (e: Exception) {
            MobileDataState.Unavailable(e.javaClass.simpleName)
        }
    }

    companion object {
        const val KEY_QUOTA = "data_quota_bytes"
        const val KEY_RESET_DAY = "data_reset_day"
    }
}
