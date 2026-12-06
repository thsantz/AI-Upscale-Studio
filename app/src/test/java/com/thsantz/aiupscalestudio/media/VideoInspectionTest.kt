package com.thsantz.aiupscalestudio.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoInspectionTest {
    @Test
    fun computesFourXOutputDimensions() {
        val info = VideoInspection(1920, 1080, 10_000, 0, "video/avc", 8_000_000, true, true)
        assertEquals(7680 to 4320, info.outputDimensions())
    }

    @Test
    fun supportsPortraitOrientation() {
        val info = VideoInspection(1080, 1920, 5_000, 90, "video/avc", null, true, null)
        assertTrue(info.isPortrait)
        assertTrue(info.isValid)
    }

    @Test
    fun invalidMetadataIsNotAcceptedAsVideo() {
        val noVideo = VideoInspection(0, 0, 10_000, 0, null, null, false, null)
        val noDuration = VideoInspection(1280, 720, 0, 0, "video/avc", null, true, null)
        assertFalse(noVideo.isValid)
        assertFalse(noDuration.isValid)
    }

    @Test
    fun usesTrackDurationWhenAvailable() {
        assertEquals(12_500L, VideoInspection.resolveDurationMs(12_500_000L, 13_000L))
    }

    @Test
    fun fallsBackToContainerDurationWhenTrackOmitsIt() {
        assertEquals(13_000L, VideoInspection.resolveDurationMs(null, 13_000L))
        assertEquals(13_000L, VideoInspection.resolveDurationMs(0L, 13_000L))
    }

    @Test
    fun returnsZeroWhenBothDurationSourcesAreMissing() {
        assertEquals(0L, VideoInspection.resolveDurationMs(null, null))
        assertEquals(0L, VideoInspection.resolveDurationMs(-1L, 0L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedScale() {
        val info = VideoInspection(640, 480, 1_000, 0, "video/avc", null, true, null)
        info.outputDimensions(6)
    }
}
