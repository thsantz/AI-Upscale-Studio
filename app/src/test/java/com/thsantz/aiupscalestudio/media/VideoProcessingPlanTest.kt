package com.thsantz.aiupscalestudio.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoProcessingPlanTest {
    private fun inspection(
        width: Int = 1920,
        height: Int = 1080,
        rotation: Int = 0,
        fps: Float? = 30f,
        bitrate: Long? = 8_000_000L
    ) = VideoInspection(
        width, height, 10_000, rotation, "video/avc", bitrate, true, true,
        frameRate = fps
    )

    @Test
    fun plansFourKFromFullHdAtTwoX() {
        val plan = VideoProcessingPlan.create(inspection(), scale = 2)
        assertEquals(3840, plan.outputWidth)
        assertEquals(2160, plan.outputHeight)
        assertEquals(30.0, plan.frameRate, 0.0)
        assertEquals(8_000_000, plan.outputBitrate)
    }

    @Test
    fun swapsDimensionsForQuarterTurnRotation() {
        val plan = VideoProcessingPlan.create(
            inspection(width = 1080, height = 1920, rotation = 90),
            scale = 2
        )
        assertEquals(1920, plan.inputWidth)
        assertEquals(1080, plan.inputHeight)
        assertEquals(3840, plan.outputWidth)
        assertEquals(2160, plan.outputHeight)
    }

    @Test
    fun acceptsEightKOutputAtFourXFromFullHd() {
        val plan = VideoProcessingPlan.create(inspection(), scale = 4)
        assertEquals(7680, plan.outputWidth)
        assertEquals(4320, plan.outputHeight)
        assertTrue(plan.estimatedOutputFrameBytes > plan.estimatedDecodedFrameBytes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutputAboveEightKPixelCeiling() {
        VideoProcessingPlan.create(inspection(width = 3840, height = 2160), scale = 3)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidFrameRate() {
        VideoProcessingPlan.create(inspection(), requestedFrameRate = 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidBitrate() {
        VideoProcessingPlan.create(inspection(), requestedBitrate = 100_000)
    }
}
