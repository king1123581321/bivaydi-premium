package com.bivaydi.premium.core.vehicle.camera

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Kamera önizleme boyutu tercihleri (süreç tekili): "Kamera çözünürlüğü" ayarı ve kamera başına kalıcı
 * "doğrulandı" (temiz çalıştı) / "bozuk" (gökkuşağı/sürtünme görüldü) işaretleri. Bkz. [PreviewSizePolicy].
 */
class PreviewSizeStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_camera_size", Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(PreviewResolutionMode.fromOrdinal(prefs.getInt(K_MODE, 0)))
    val mode: StateFlow<PreviewResolutionMode> = _mode.asStateFlow()

    /** Ayar değişince eski "bozuk" işaretleri silinir: kullanıcı yeniden denemek istiyor. */
    fun setMode(m: PreviewResolutionMode) {
        val e = prefs.edit().putInt(K_MODE, m.ordinal)
        prefs.all.keys.filter { it.startsWith(K_BAD) }.forEach { e.remove(it) }
        e.apply()
        _mode.value = m
    }

    fun verified(cameraId: String): Set<PxSize> = read(K_OK + cameraId)
    fun bad(cameraId: String): Set<PxSize> = read(K_BAD + cameraId)

    fun markVerified(cameraId: String, s: PxSize) {
        prefs.edit().putString(K_OK + cameraId, write(verified(cameraId) + s)).apply()
    }

    /** Bozuk: "doğrulandı" işareti de kalkar. Kalıcı (commit) — ardından kamera yeniden açılacak. */
    fun markBad(cameraId: String, s: PxSize) {
        prefs.edit()
            .putString(K_BAD + cameraId, write(bad(cameraId) + s))
            .putString(K_OK + cameraId, write(verified(cameraId) - s))
            .commit()
    }

    private fun read(key: String): Set<PxSize> =
        prefs.getString(key, null).orEmpty().split(',').mapNotNull { PxSize.parse(it) }.toSet()

    private fun write(set: Set<PxSize>): String = set.joinToString(",")

    companion object {
        private const val K_MODE = "preview_mode"
        private const val K_OK = "ok_"
        private const val K_BAD = "bad_"

        @Volatile private var instance: PreviewSizeStore? = null
        fun get(context: Context): PreviewSizeStore =
            instance ?: synchronized(this) { instance ?: PreviewSizeStore(context).also { instance = it } }
    }
}
