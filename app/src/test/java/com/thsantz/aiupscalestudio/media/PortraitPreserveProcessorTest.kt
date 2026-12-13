package com.thsantz.aiupscalestudio.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortraitPreserveProcessorTest {
    @Test
    fun featherMaskIsZeroOutsideFaceEllipse() {
        assertEquals(0f, PortraitPreserveProcessor.featheredBlendAmount(1f, 0.12f), 0f)
        assertEquals(0f, PortraitPreserveProcessor.featheredBlendAmount(1.5f, 0.12f), 0f)
    }

    @Test
    fun featherMaskReachesRequestedStrengthAtCenter() {
        assertEquals(
            PortraitPreserveProcessor.DEFAULT_BLEND_STRENGTH,
            PortraitPreserveProcessor.featheredBlendAmount(0f, PortraitPreserveProcessor.DEFAULT_BLEND_STRENGTH),
            0.00001f
        )
    }

    @Test
    fun featherMaskIsMonotonicTowardFaceBoundary() {
        val center = PortraitPreserveProcessor.featheredBlendAmount(0f, 0.12f)
        val inner = PortraitPreserveProcessor.featheredBlendAmount(0.5f, 0.12f)
        val outer = PortraitPreserveProcessor.featheredBlendAmount(0.9f, 0.12f)
        assertTrue(center >= inner)
        assertTrue(inner >= outer)
        assertTrue(outer >= 0f)
    }

    @Test
    fun featherMaskNeverExceedsConfiguredStrength() {
        for (distance in 0..100) {
            val amount = PortraitPreserveProcessor.featheredBlendAmount(distance / 100f, 0.18f)
            assertTrue(amount in 0f..0.18f)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun featherMaskRejectsStrengthAboveSafetyCap() {
        PortraitPreserveProcessor.featheredBlendAmount(0.2f, 0.21f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun featherMaskRejectsNegativeStrength() {
        PortraitPreserveProcessor.featheredBlendAmount(0.2f, -0.01f)
    }
}
