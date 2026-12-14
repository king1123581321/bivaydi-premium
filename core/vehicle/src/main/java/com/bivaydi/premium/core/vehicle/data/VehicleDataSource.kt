package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import kotlinx.coroutines.flow.Flow

/**
 * OEM araç verisinin soyutlaması. Uygulamalar (öncelik sırasıyla):
 *  - [OverDriveDataSource]: araçtaki OverDrive'ın yerel salt okunur API'si
 *  - [BydAutoSource]: BYD çerçeve API'si `android.hardware.bydauto.*` (yansıma; derleme bağımlılığı/BYD kodu yok;
 *    sınıf ya da izin yoksa sessizce "yok")
 *  - [AdbBridgeDataSource]: `service call autoservice …` çıktısını ayrıştırır;
 *    yalnızca shell (UID 2000) yetkisi olan bir ortamda veri döndürür.
 *  - [MockVehicleDataSource]: deterministik demo verisi (UI'da DEMO rozetiyle)
 */
interface VehicleDataSource {
    val kind: DataSourceKind
    suspend fun isAvailable(): Boolean
    fun snapshots(): Flow<VehicleSnapshot>
}
