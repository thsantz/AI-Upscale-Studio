package com.thsantz.aiupscalestudio.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RgbaPreviewDecoderTest {
    @Test
    fun landscapePreviewFitsWithinMaximumDimension() {
        val size = RgbaPreviewDecoder.calculateDimensions(6000, 4000, 1024)

        assertEquals(1024, size.width)
        assertEquals(682, size.height)
    }

    @Test
    fun portraitPreviewFitsWithinMaximumDimension() {
        val size = RgbaPreviewDecoder.calculateDimensions(3000, 5000, 1000)

        assertEquals(600, size.width)
        assertEquals(1000, size.height)
    }

    @Test
    fun smallImageIsNotUpscaledForPreview() {
        val size = RgbaPreviewDecoder.calculateDimensions(640, 480, 1024)

        assertEquals(640, size.width)
        assertEquals(480, size.height)
    }

    @Test
    fun extremeAspectRatioKeepsBothDimensionsPositive() {
        val size = RgbaPreviewDecoder.calculateDimensions(1, 12000, 512)

        assertEquals(1, size.width)
        assertTrue(size.height in 1..512)
    }
}
