package com.thsantz.aiupscalestudio.device

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveTilePolicyTest {
    @Test
    fun veryLowFreeMemoryUsesMinimumTile() {
        assertEquals(
            64,
            AdaptiveTilePolicy.choose(
                availableRamBytes = 1L * GIB,
                recommendedTileEdge = 128
            )
        )
    }

    @Test
    fun moderateFreeMemoryUsesConservativeTile() {
        assertEquals(
            96,
            AdaptiveTilePolicy.choose(
                availableRamBytes = 2L * GIB,
                recommendedTileEdge = 128
            )
        )
    }

    @Test
    fun highFreeMemoryUsesModelRecommendedTile() {
        assertEquals(
            128,
            AdaptiveTilePolicy.choose(
                availableRamBytes = 3L * GIB,
                recommendedTileEdge = 128
            )
        )
    }

    @Test
    fun recommendationBelowNinetySixIsNeverExceeded() {
        assertEquals(
            80,
            AdaptiveTilePolicy.choose(
                availableRamBytes = 2L * GIB,
                recommendedTileEdge = 80
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedMinimumTile() {
        AdaptiveTilePolicy.choose(
            availableRamBytes = 2L * GIB,
            recommendedTileEdge = 128,
            minimumTileEdge = 32
        )
    }

    companion object {
        private const val GIB = 1024L * 1024L * 1024L
    }
}
