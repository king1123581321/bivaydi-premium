package com.bivaydi.premium.core.vehicle.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

data class CameraInfo(val id: String, val label: String, val sensorOrientation: Int)

/**
 * `Camera2` ile görünen kameraları listeler. Not: DiLink'te AVM/kör nokta kameraları
 * genelde `com.byd.cameramanager` tarafından yönetilir ve üçüncü taraf uygulamalara
 * Camera2 üzerinden açılmayabilir; USB/UVC kameralar EXTERNAL olarak görünebilir.
 */
class CameraRepository(private val context: Context) {
    private val manager: CameraManager? = context.getSystemService(CameraManager::class.java)

    fun cameras(): List<CameraInfo> {
        val m = manager ?: return emptyList()
        return runCatching {
            m.cameraIdList.map { id ->
                val ch = m.getCameraCharacteristics(id)
                val facing = when (ch.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "Arka"
                    CameraCharacteristics.LENS_FACING_FRONT -> "Ön/İç"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "Harici"
                    else -> "Bilinmiyor"
                }
                CameraInfo(id, "$facing #$id", ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0)
            }
        }.getOrDefault(emptyList())
    }
}
