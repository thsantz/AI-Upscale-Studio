package com.thsantz.aiupscalestudio.ai

import com.thsantz.aiupscalestudio.core.MediaKind
import com.thsantz.aiupscalestudio.core.ModelDescriptor

data class PhotoOnnxModelAsset(
    val descriptor: ModelDescriptor,
    val remote: RemoteOnnxModel,
    val tensorSpec: OnnxImageModelSpec,
    val recommendedTileEdge: Int,
    val tileOverlap: Int,
    val minimumRecommendedRamBytes: Long
)

/**
 * First catalog entry: official Real-ESRGAN x4plus weights exported to ONNX.
 *
 * The model card documents a float32 NCHW RGB input named "input", an output named
 * "output", dynamic spatial dimensions and a 4x output in the 0..1 range.
 */
object PhotoModelCatalog {
    val realEsrganX4Plus = PhotoOnnxModelAsset(
        descriptor = ModelDescriptor(
            id = "realesrgan-x4plus-onnx-fp32",
            displayName = "Real-ESRGAN x4plus",
            version = "onnx-b20f332",
            mediaKinds = setOf(MediaKind.PHOTO),
            scaleFactors = setOf(4),
            downloadSizeBytes = 67_100_000L,
            licenseName = "BSD-3-Clause",
            requiresNetworkDownload = true
        ),
        remote = RemoteOnnxModel(
            id = "realesrgan-x4plus-onnx-fp32",
            downloadUrl = "https://huggingface.co/othytenk/realesrgan-x4plus/resolve/b20f332/realesrgan_x4plus.onnx",
            fileName = "realesrgan-x4plus-fp32.onnx",
            expectedSha256 = "ec90f9f71386729be0d7ffb324ac4c61a55f3539c8e7ff42ab57984952005ce9",
            maximumDownloadBytes = 90L * 1024L * 1024L
        ),
        tensorSpec = OnnxImageModelSpec(
            inputName = "input",
            outputName = "output",
            scaleFactor = 4,
            channelOrder = ModelChannelOrder.RGB,
            inputScale = 1f / 255f,
            inputBias = 0f,
            outputScale = 255f,
            outputBias = 0f
        ),
        recommendedTileEdge = 128,
        // Wider context reduces visible tile-boundary artifacts on faces and smooth areas.
        tileOverlap = 32,
        minimumRecommendedRamBytes = 4L * 1024L * 1024L * 1024L
    )

    fun availablePhotoModels(): List<PhotoOnnxModelAsset> = listOf(realEsrganX4Plus)
}
