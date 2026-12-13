package com.bivaydi.premium.feature.navigation.vision

import com.bivaydi.premium.core.vehicle.dashcam.SentryLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentryLabelsTest {
    private val est = DistanceEstimator()

    @Test fun mapsClasses() {
        assertEquals(SentryLabel.PERSON, SentryLabels.of(VehicleClass.PERSON))
        assertEquals(SentryLabel.ANIMAL, SentryLabels.of(VehicleClass.ANIMAL))
        assertEquals(SentryLabel.VEHICLE, SentryLabels.of(VehicleClass.TRUCK))
        assertEquals(SentryLabel.VEHICLE, SentryLabels.of(VehicleClass.BICYCLE))
    }

    @Test fun animalIdsFoldIntoAnimal() {
        assertEquals(VehicleClass.ANIMAL, VehicleClass.fromCocoId(14))
        assertEquals(VehicleClass.ANIMAL, VehicleClass.fromCocoId(23))
        assertNull(VehicleClass.fromCocoId(24))
        assertEquals(VehicleClass.CAR, VehicleClass.fromCocoId(2))
    }

    @Test fun decoderIncludesAnimalsOnlyWhenAsked() {
        val boxes = arrayOf(floatArrayOf(0.5f, 0.4f, 0.7f, 0.6f), floatArrayOf(0.5f, 0.1f, 0.7f, 0.3f))
        val classes = floatArrayOf(17f, 0f) // at, kişi
        val scores = floatArrayOf(0.9f, 0.8f)
        val ar = DetectionDecoder.decode(boxes, classes, scores, 2, 0.4f, 480, 270, 0.42f, est)
        assertEquals(listOf(VehicleClass.PERSON), ar.map { it.cls })
        val sentry = DetectionDecoder.decode(boxes, classes, scores, 2, 0.4f, 480, 270, 0.42f, est, includeAnimals = true)
        assertEquals(listOf(VehicleClass.ANIMAL, VehicleClass.PERSON), sentry.map { it.cls })
        val mapped = SentryLabels.map(sentry)
        assertEquals(SentryLabel.ANIMAL, mapped[0].label)
        assertEquals(0.4f, mapped[0].box.left, 1e-6f)
    }
}
