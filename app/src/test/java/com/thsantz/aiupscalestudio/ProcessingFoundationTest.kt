package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.core.MediaKind
import com.thsantz.aiupscalestudio.core.ProcessingRequest
import com.thsantz.aiupscalestudio.core.QualityPreset
import com.thsantz.aiupscalestudio.device.DeviceProfile
import com.thsantz.aiupscalestudio.device.ProcessingAdvisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ProcessingFoundationTest {
    @Test
    fun adaptiveTilePolicyUsesSmallerTilesUnderMemoryPressure() {
        val gib = 1024L * 1024L * 1024L
        assertEquals(64, com.thsantz.aiupscalestudio.device.AdaptiveTilePolicy.choose(gib, 128))
        assertEquals(128, com.thsantz.aiupscalestudio.device.AdaptiveTilePolicy.choose(2L * gib, 128))
        assertEquals(128, com.thsantz.aiupscalestudio.device.AdaptiveTilePolicy.choose(3L * gib, 128))
    }

    @Test
    fun adaptiveTilePolicyNeverExceedsModelRecommendation() {
        val gib = 1024L * 1024L * 1024L
        assertEquals(80, com.thsantz.aiupscalestudio.device.AdaptiveTilePolicy.choose(8L * gib, 80))
    }

    @Test
    fun lowMemoryDeviceGetsEconomyRecommendation() {
        val device = profile(ramGiB = 3.0, availableRamGiB = 0.7, lowRam = true)
        val recommendation = ProcessingAdvisor.recommend(device)
        assertEquals("Economy", recommendation.profileName)
        assertEquals(2, recommendation.maxRecommendedScale)
        assertFalse(recommendation.allowHighMemoryModels)
    }

    @Test
    fun midRangeDeviceGetsBalancedRecommendation() {
        val device = profile(ramGiB = 6.0, availableRamGiB = 1.8)
        val recommendation = ProcessingAdvisor.recommend(device)
        assertEquals("Balanced", recommendation.profileName)
        assertEquals(192, recommendation.preferredTileEdge)
    }

    @Test
    fun requestRejectsUnsupportedScale() {
        assertThrows(IllegalArgumentException::class.java) {
            ProcessingRequest(
                inputUri = "content://media/item/1",
                outputUri = null,
                mediaKind = MediaKind.PHOTO,
                scale = 3,
                qualityPreset = QualityPreset.SMART_QUALITY
            )
        }
    }

    private fun profile(
        ramGiB: Double,
        availableRamGiB: Double,
        lowRam: Boolean = false
    ) = DeviceProfile(
        manufacturer = "Test",
        model = "Device",
        androidRelease = "16",
        sdkInt = 36,
        supportedAbis = listOf("arm64-v8a"),
        totalRamBytes = (ramGiB * GIB).toLong(),
        availableRamBytes = (availableRamGiB * GIB).toLong(),
        isLowRamDevice = lowRam,
        availableStorageBytes = GIB.toLong(),
        totalStorageBytes = (GIB * 10).toLong(),
        hasVulkanFeature = false
    )

    companion object {
        private const val GIB = 1024.0 * 1024.0 * 1024.0
    }
}
