package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.TelemetryCalculator
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.Tire
import com.bivaydi.premium.core.vehicle.model.TireSet
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.sin

/**
 * Deterministik demo kaynağı: aynı tick için her zaman aynı değeri üretir (test edilebilir).
 * OEM hızı vermez (`oemSpeedKmh = null`) — hız her zaman gerçek GPS'ten gelir.
 * Vites ve sinyal yalnızca UI test düğmeleriyle değişir; güvenlik politikası MOCK vitesine güvenmez.
 */
class MockVehicleDataSource(
    private val periodMs: Long = 1_000L,
    private val clock: () -> Long = System::currentTimeMillis,
) : VehicleDataSource {

    override val kind = DataSourceKind.MOCK

    @Volatile var simulatedGear: Gear = Gear.P
    @Volatile var simulatedTurnSignal: TurnSignal = TurnSignal.NONE

    override suspend fun isAvailable(): Boolean = true

    fun snapshotAt(tick: Long): VehicleSnapshot {
        val t = tick.toDouble()
        val wobble = sin(t / 10.0).toFloat()
        // Her 60 tick'te %0,1 düşen SoC, 5..100 aralığında.
        val soc = (82f - (tick / 60f) * 0.1f).coerceIn(5f, 100f)
        val driving = simulatedGear == Gear.D || simulatedGear == Gear.R
        fun tire(base: Float, phase: Double) = Tire(
            pressureKpa = base + 3f * sin(t / 25.0 + phase).toFloat(),
            temperatureC = 27f + 2f * sin(t / 40.0 + phase).toFloat(),
        )
        return VehicleSnapshot(
            source = kind,
            oemSpeedKmh = null,
            gear = simulatedGear,
            socPercent = soc,
            sohPercent = 98.5f,
            hvVoltage = 520f + soc * 0.9f,
            lv12Voltage = 13.6f + 0.2f * wobble,
            powerKw = if (driving) 14f + 9f * wobble else 0.4f,
            rangeKm = TelemetryCalculator.estimatedRangeKm(
                soc.toDouble(), TelemetryCalculator.SEAL_USABLE_CAPACITY_KWH, 16.5,
            ).toFloat(),
            tires = TireSet(tire(250f, 0.0), tire(251f, 1.0), tire(248f, 2.0), tire(249f, 3.0)),
            turnSignal = simulatedTurnSignal,
            timestampMs = clock(),
        )
    }

    override fun snapshots(): Flow<VehicleSnapshot> = flow {
        var tick = 0L
        while (true) {
            emit(snapshotAt(tick++))
            delay(periodMs)
        }
    }
}
