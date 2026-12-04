package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import kotlinx.coroutines.flow.Flow

/**
 * OEM araç verisinin soyutlaması. BYD'nin `android.hardware.bydauto` SDK'sı tescilli
 * ve imza korumalı olduğundan bu projede doğrudan çağrılmaz; iki uygulama vardır:
 *  - [MockVehicleDataSource]: deterministik demo verisi (UI'da DEMO rozetiyle)
 *  - [AdbBridgeDataSource]: `service call autoservice …` çıktısını ayrıştırır;
 *    yalnızca shell (UID 2000) yetkisi olan bir ortamda veri döndürür.
 */
interface VehicleDataSource {
    val kind: DataSourceKind
    suspend fun isAvailable(): Boolean
    fun snapshots(): Flow<VehicleSnapshot>
}
