package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot

/**
 * Kaynak önceliği (alan bazında): **OverDrive > BYDAuto > CarProperty > ADB > demo**.
 *
 * Birincil anlık görüntüyü depo seçer (OverDrive > BYDAuto > ADB > demo). Sonra alan bazında:
 * - Birincil OverDrive ise ve alanı GERÇEKTEN veriyorsa (null / UNKNOWN değil) o kazanır.
 * - Aksi hâlde taze ([maxAgeMs]) BYDAuto okumasında alan doluysa o kullanılır ([VehicleSnapshot.bydAutoFields]).
 *   (Birincil BYDAuto'nun kendisiyse alan zaten ondandır.) Demo birincilin üstüne BYDAuto KONMAZ: BYDAuto okunuyorsa
 *   depo onu zaten birincil seçer; demo değerleri gerçek veriyle karışmaz.
 * - Aksi hâlde taze CarProperty okumasında alan doluysa o ([VehicleSnapshot.carPropertyFields]).
 * - Yoksa birincil kaynağın (ADB ya da demo) değeri kalır.
 * Saf fonksiyon; birim testli. Kaynak türü ([VehicleSnapshot.source]) değişmez: demo rozeti doğru kalır
 * (isDemo yalnız demo kaynağında).
 */
object VehicleSourceMerge {
    const val MAX_AGE_MS = 3_000L

    /** Geriye dönük imza (yalnız CarProperty). */
    fun merge(primary: VehicleSnapshot, car: CarPropertyReading?, nowMs: Long, maxAgeMs: Long = MAX_AGE_MS): VehicleSnapshot =
        merge(primary, null, car, nowMs, maxAgeMs)

    fun merge(
        primary: VehicleSnapshot,
        byd: BydAutoReading?,
        car: CarPropertyReading?,
        nowMs: Long,
        maxAgeMs: Long = MAX_AGE_MS,
    ): VehicleSnapshot {
        val fresh = car?.takeIf { nowMs - it.timestampMs in -1_000L..maxAgeMs }
        // BYDAuto yalnız gerçek birincilin (OverDrive / ADB) eksiğini doldurur; birincil zaten BYDAuto ise tekrar uygulanmaz.
        val b = byd?.takeIf {
            primary.source != DataSourceKind.MOCK && primary.source != DataSourceKind.BYD_AUTO &&
                nowMs - it.timestampMs in -1_000L..maxAgeMs
        }
        // "Güçlü" birincil: OverDrive ya da BYDAuto'nun kendisi — verdiği alan CarProperty/ADB'yi yener.
        val od = primary.source == DataSourceKind.OVERDRIVE || primary.source == DataSourceKind.BYD_AUTO
        val fields = mutableSetOf<CarPropertyField>()
        val bFields = mutableSetOf<CarPropertyField>()

        val speed: Float? = when {
            od && primary.oemSpeedKmh != null -> primary.oemSpeedKmh
            b?.speedKmh != null -> b.speedKmh.also { bFields += CarPropertyField.SPEED }
            fresh?.speedKmh != null -> fresh.speedKmh.also { fields += CarPropertyField.SPEED }
            else -> primary.oemSpeedKmh
        }
        val gear: Gear = when {
            od && primary.gear != Gear.UNKNOWN -> primary.gear
            b?.gear != null -> b.gear.also { bFields += CarPropertyField.GEAR }
            fresh?.gear != null -> fresh.gear.also { fields += CarPropertyField.GEAR }
            else -> primary.gear
        }
        val signal: TurnSignalState? = when {
            od && primary.turnSignalState != null -> primary.turnSignalState
            b?.turnSignal != null -> b.turnSignal.also { bFields += CarPropertyField.TURN_SIGNAL }
            fresh?.turnSignal != null -> fresh.turnSignal.also { fields += CarPropertyField.TURN_SIGNAL }
            else -> primary.turnSignalState
        }
        val steering: Float? = when {
            od && primary.steeringAngleDeg != null -> primary.steeringAngleDeg
            fresh?.steeringAngleDeg != null -> fresh.steeringAngleDeg.also { fields += CarPropertyField.STEERING }
            else -> primary.steeringAngleDeg
        }
        // Eski alan (asistan / Nöbetçi): gerçek sinyal biliniyorsa ondan; dörtlüde taraf yok → NONE.
        val legacy = when (signal) {
            TurnSignalState.LEFT -> TurnSignal.LEFT
            TurnSignalState.RIGHT -> TurnSignal.RIGHT
            TurnSignalState.NONE, TurnSignalState.HAZARD -> TurnSignal.NONE
            null -> primary.turnSignal
        }
        // Yalnız BYDAuto'nun verdiği ek alanlar: birincil (OverDrive/ADB) vermiyorsa doldurulur.
        return primary.copy(
            oemSpeedKmh = speed,
            gear = gear,
            turnSignal = legacy,
            turnSignalState = signal,
            steeringAngleDeg = steering,
            socPercent = primary.socPercent ?: b?.socPercent,
            rangeKm = primary.rangeKm ?: b?.rangeKm,
            tires = primary.tires ?: b?.tires,
            outsideTempC = primary.outsideTempC ?: b?.outsideTempC,
            doors = primary.doors ?: b?.doors,
            locked = primary.locked ?: b?.locked,
            carPropertyFields = fields,
            carPropertyAtMs = fresh?.timestampMs,
            bydAutoFields = bFields,
        )
    }
}
