package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot

/**
 * Kaynak önceliği (alan bazında): **OverDrive > CarProperty > ADB > demo**.
 *
 * Birincil anlık görüntü (OverDrive / ADB / demo, depo seçer) CarPropertyManager okumasıyla birleştirilir:
 * - OverDrive bir alanı GERÇEKTEN veriyorsa (null / UNKNOWN değil) o kazanır.
 * - Aksi hâlde taze ([maxAgeMs]) CarProperty okumasında alan doluysa o kullanılır ve [VehicleSnapshot.carPropertyFields]'e yazılır.
 * - Yoksa birincil kaynağın (ADB ya da demo) değeri kalır.
 * Saf fonksiyon; birim testli. Kaynak türü ([VehicleSnapshot.source]) değişmez: demo rozeti doğru kalır.
 */
object VehicleSourceMerge {
    const val MAX_AGE_MS = 3_000L

    fun merge(primary: VehicleSnapshot, car: CarPropertyReading?, nowMs: Long, maxAgeMs: Long = MAX_AGE_MS): VehicleSnapshot {
        val fresh = car?.takeIf { nowMs - it.timestampMs in -1_000L..maxAgeMs }
        val od = primary.source == DataSourceKind.OVERDRIVE
        val fields = mutableSetOf<CarPropertyField>()

        val speed: Float? =
            if (od && primary.oemSpeedKmh != null) primary.oemSpeedKmh
            else fresh?.speedKmh?.also { fields += CarPropertyField.SPEED } ?: primary.oemSpeedKmh
        val gear: Gear =
            if (od && primary.gear != Gear.UNKNOWN) primary.gear
            else fresh?.gear?.also { fields += CarPropertyField.GEAR } ?: primary.gear
        val signal: TurnSignalState? =
            if (od && primary.turnSignalState != null) primary.turnSignalState
            else fresh?.turnSignal?.also { fields += CarPropertyField.TURN_SIGNAL } ?: primary.turnSignalState
        val steering: Float? =
            if (od && primary.steeringAngleDeg != null) primary.steeringAngleDeg
            else fresh?.steeringAngleDeg?.also { fields += CarPropertyField.STEERING } ?: primary.steeringAngleDeg
        // Eski alan (asistan / Nöbetçi): gerçek sinyal biliniyorsa ondan; dörtlüde taraf yok → NONE.
        val legacy = when (signal) {
            TurnSignalState.LEFT -> TurnSignal.LEFT
            TurnSignalState.RIGHT -> TurnSignal.RIGHT
            TurnSignalState.NONE, TurnSignalState.HAZARD -> TurnSignal.NONE
            null -> primary.turnSignal
        }
        return primary.copy(
            oemSpeedKmh = speed,
            gear = gear,
            turnSignal = legacy,
            turnSignalState = signal,
            steeringAngleDeg = steering,
            carPropertyFields = fields,
            carPropertyAtMs = fresh?.timestampMs,
        )
    }
}
