package com.thsantz.aiupscalestudio.device

import org.junit.Assert.assertEquals
import org.junit.Test

class ThermalPacingControllerTest {
    @Test fun hotterStateAppliesImmediately() {
        val controller = ThermalPacingController(ThermalLevel.NORMAL)
        assertEquals(ThermalLevel.SEVERE, controller.observe(ThermalLevel.SEVERE))
        assertEquals(650L, controller.delayBeforeNextTileMs())
    }

    @Test fun recoveryRequiresTwoCoolerSamples() {
        val controller = ThermalPacingController(ThermalLevel.SEVERE)
        assertEquals(ThermalLevel.SEVERE, controller.observe(ThermalLevel.NORMAL))
        assertEquals(ThermalLevel.NORMAL, controller.observe(ThermalLevel.NORMAL))
        assertEquals(0L, controller.delayBeforeNextTileMs())
    }

    @Test fun unknownSampleDoesNotEraseKnownThermalPressure() {
        val controller = ThermalPacingController(ThermalLevel.CRITICAL)
        assertEquals(ThermalLevel.CRITICAL, controller.observe(ThermalLevel.UNKNOWN))
        assertEquals(1_200L, controller.delayBeforeNextTileMs())
    }

    @Test fun renewedHeatResetsRecoveryCounter() {
        val controller = ThermalPacingController(ThermalLevel.SEVERE)
        controller.observe(ThermalLevel.NORMAL)
        assertEquals(ThermalLevel.CRITICAL, controller.observe(ThermalLevel.CRITICAL))
        assertEquals(ThermalLevel.CRITICAL, controller.observe(ThermalLevel.NORMAL))
        assertEquals(ThermalLevel.CRITICAL, controller.effectiveLevel)
    }

    @Test fun initialUnknownAdoptsFirstKnownSample() {
        val controller = ThermalPacingController()
        assertEquals(ThermalLevel.MODERATE, controller.observe(ThermalLevel.MODERATE))
        assertEquals(180L, controller.delayBeforeNextTileMs())
    }
}
