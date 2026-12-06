package com.thsantz.aiupscalestudio.device

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveTilePolicyTest {
    @Test fun veryLowFreeMemoryUsesMinimumTile() {
        assertEquals(64, AdaptiveTilePolicy.choose(1L * GIB, 128))
    }

    @Test fun galaxyS23MemoryHeadroomUsesFullModelTile() {
        // Galaxy S23 report: 1,853,448,192 bytes available after loading the model.
        assertEquals(128, AdaptiveTilePolicy.choose(1_853_448_192L, 128))
    }

    @Test fun borderlineMemoryUsesNinetySixPixelTile() {
        assertEquals(96, AdaptiveTilePolicy.choose(1_700L * MIB, 128))
    }

    @Test fun moderateFreeMemoryUsesFullModelTileWhenThermalsAreNormal() {
        assertEquals(128, AdaptiveTilePolicy.choose(2L * GIB, 128))
    }

    @Test fun highFreeMemoryUsesModelRecommendedTile() {
        assertEquals(128, AdaptiveTilePolicy.choose(3L * GIB, 128))
    }

    @Test fun recommendationBelowNinetySixIsNeverExceeded() {
        assertEquals(80, AdaptiveTilePolicy.choose(2L * GIB, 80))
    }

    @Test fun moderateThermalPressureCapsTileAtNinetySix() {
        assertEquals(96, AdaptiveTilePolicy.choose(4L * GIB, 128, thermalLevel = ThermalLevel.MODERATE))
    }

    @Test fun severeThermalPressureUsesMinimumTile() {
        assertEquals(64, AdaptiveTilePolicy.choose(4L * GIB, 128, thermalLevel = ThermalLevel.SEVERE))
    }

    @Test fun unknownThermalStateUsesConservativeTile() {
        assertEquals(96, AdaptiveTilePolicy.choose(4L * GIB, 128, thermalLevel = ThermalLevel.UNKNOWN))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedMinimumTile() {
        AdaptiveTilePolicy.choose(2L * GIB, 128, minimumTileEdge = 32)
    }

    companion object {
        private const val MIB = 1024L * 1024L
        private const val GIB = 1024L * MIB
    }
}
