package com.thsantz.aiupscalestudio.device

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryPacingControllerTest {
    private val mib = 1024L * 1024L

    @Test fun appliesImmediateProtectionWhenMemoryDrops() {
        val controller = MemoryPacingController(2_048L * mib)
        assertEquals(MemoryPacingController.Pressure.SEVERE, controller.observe(700L * mib))
        assertEquals(500L, controller.delayBeforeNextTileMs())
    }

    @Test fun lowMemorySignalForcesCriticalPressure() {
        val controller = MemoryPacingController(2_048L * mib)
        assertEquals(MemoryPacingController.Pressure.CRITICAL, controller.observe(2_000L * mib, lowMemory = true))
        assertEquals(1_000L, controller.delayBeforeNextTileMs())
    }

    @Test fun recoveryRequiresTwoConsecutiveSamples() {
        val controller = MemoryPacingController(700L * mib)
        assertEquals(MemoryPacingController.Pressure.SEVERE, controller.pressure)
        assertEquals(MemoryPacingController.Pressure.SEVERE, controller.observe(2_000L * mib))
        assertEquals(MemoryPacingController.Pressure.NORMAL, controller.observe(2_000L * mib))
    }

    @Test fun renewedPressureResetsRecoveryCounter() {
        val controller = MemoryPacingController(700L * mib)
        controller.observe(2_000L * mib)
        assertEquals(MemoryPacingController.Pressure.CRITICAL, controller.observe(300L * mib))
        assertEquals(MemoryPacingController.Pressure.CRITICAL, controller.pressure)
    }

    @Test fun classifiesExactThresholdBoundariesConsistently() {
        val controller = MemoryPacingController(2_048L * mib)
        assertEquals(MemoryPacingController.Pressure.NORMAL, controller.pressure)
        assertEquals(MemoryPacingController.Pressure.NORMAL, controller.observe(1_536L * mib))
        assertEquals(MemoryPacingController.Pressure.MODERATE, controller.observe(1_535L * mib))
        assertEquals(MemoryPacingController.Pressure.MODERATE, controller.observe(768L * mib))
        assertEquals(MemoryPacingController.Pressure.SEVERE, controller.observe(767L * mib))
        assertEquals(MemoryPacingController.Pressure.SEVERE, controller.observe(384L * mib))
        assertEquals(MemoryPacingController.Pressure.CRITICAL, controller.observe(383L * mib))
    }

    @Test fun delayIncreasesWithMemoryPressure() {
        val controller = MemoryPacingController(2_048L * mib)
        assertEquals(0L, controller.delayBeforeNextTileMs())
        assertEquals(MemoryPacingController.Pressure.MODERATE, controller.observe(1_000L * mib))
        assertEquals(150L, controller.delayBeforeNextTileMs())
        assertEquals(MemoryPacingController.Pressure.SEVERE, controller.observe(700L * mib))
        assertEquals(500L, controller.delayBeforeNextTileMs())
        assertEquals(MemoryPacingController.Pressure.CRITICAL, controller.observe(300L * mib))
        assertEquals(1_000L, controller.delayBeforeNextTileMs())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidThresholdOrder() {
        MemoryPacingController(2_000L * mib, moderateThresholdBytes = 100, severeThresholdBytes = 200, criticalThresholdBytes = 300)
    }
}
