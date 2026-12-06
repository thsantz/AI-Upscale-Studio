package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.ai.ModelChannelOrder
import com.thsantz.aiupscalestudio.ai.PhotoModelCatalog
import com.thsantz.aiupscalestudio.ai.RemoteOnnxModel
import com.thsantz.aiupscalestudio.core.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoModelCatalogTest {
    @Test
    fun realEsrganAssetHasMatchingFourXPhotoTensorContract() {
        val asset = PhotoModelCatalog.realEsrganX4Plus
        assertEquals("realesrgan-x4plus-onnx-fp32", asset.descriptor.id)
        assertEquals(setOf(MediaKind.PHOTO), asset.descriptor.mediaKinds)
        assertEquals(setOf(4), asset.descriptor.scaleFactors)
        assertEquals("input", asset.tensorSpec.inputName)
        assertEquals("output", asset.tensorSpec.outputName)
        assertEquals(4, asset.tensorSpec.scaleFactor)
        assertEquals(ModelChannelOrder.RGB, asset.tensorSpec.channelOrder)
        assertEquals(1f / 255f, asset.tensorSpec.inputScale)
        assertEquals(255f, asset.tensorSpec.outputScale)
        assertTrue(asset.remote.downloadUrl.startsWith("https://"))
        assertTrue(asset.remote.downloadUrl.contains("/resolve/b20f332/"))
        assertTrue(asset.remote.expectedSha256.matches(Regex("[a-fA-F0-9]{64}")))
        assertEquals(128, asset.recommendedTileEdge)
        assertTrue(asset.tileOverlap in 1 until asset.recommendedTileEdge / 2)
        assertTrue(asset.remote.maximumDownloadBytes >= asset.descriptor.downloadSizeBytes)
    }

    @Test
    fun compactGeneralPhotoModelHasPinnedCompatibleTensorContract() {
        val asset = PhotoModelCatalog.realEsrGeneralX4V3
        assertEquals("realesr-general-x4v3-onnx-fp32", asset.descriptor.id)
        assertEquals("Real-ESRGAN General x4v3", asset.descriptor.displayName)
        assertEquals(setOf(MediaKind.PHOTO), asset.descriptor.mediaKinds)
        assertEquals(setOf(4), asset.descriptor.scaleFactors)
        assertEquals("input", asset.tensorSpec.inputName)
        assertEquals("output", asset.tensorSpec.outputName)
        assertEquals(4, asset.tensorSpec.scaleFactor)
        assertEquals(ModelChannelOrder.RGB, asset.tensorSpec.channelOrder)
        assertEquals(1f / 255f, asset.tensorSpec.inputScale)
        assertEquals(255f, asset.tensorSpec.outputScale)
        assertTrue(asset.remote.downloadUrl.contains("/resolve/fbf48e9a04822e36716d5217ba1dbc823698bd5c/"))
        assertEquals("09b757accd747d7e423c1d352b3e8f23e77cc5742d04bae958d4eb8082b76fa4", asset.remote.expectedSha256)
        assertEquals(4_871_181L, asset.descriptor.downloadSizeBytes)
        assertEquals(asset, PhotoModelCatalog.findById(asset.descriptor.id))
        assertTrue(asset.remote.maximumDownloadBytes >= asset.descriptor.downloadSizeBytes)
    }

    @Test
    fun defaultPhotoModelPrefersCompactBalancedCandidate() {
        assertEquals(
            PhotoModelCatalog.realEsrGeneralX4V3.descriptor.id,
            PhotoModelCatalog.defaultPhotoModel.descriptor.id
        )
    }

    @Test
    fun remoteModelRejectsNonHttpsDownloads() {
        try {
            RemoteOnnxModel(
                id = "unsafe",
                downloadUrl = "http://example.com/model.onnx",
                fileName = "model.onnx",
                expectedSha256 = "0".repeat(64),
                maximumDownloadBytes = 1024
            )
            throw AssertionError("HTTP URL should have been rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun remoteModelRejectsInvalidHash() {
        try {
            RemoteOnnxModel(
                id = "bad-hash",
                downloadUrl = "https://example.com/model.onnx",
                fileName = "model.onnx",
                expectedSha256 = "not-a-sha",
                maximumDownloadBytes = 1024
            )
            throw AssertionError("Invalid hash should have been rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
