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

/** Verified photo models sharing the same NCHW RGB float32 inference contract. */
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
        tileOverlap = 16,
        minimumRecommendedRamBytes = 4L * 1024L * 1024L * 1024L
    )

    /**
     * Compact general-photo model exported from the official Real-ESRGAN x4v3
     * checkpoint. Its dynamic NCHW RGB input and 4x output match our ONNX adapter.
     * The pinned revision and SHA-256 protect against mutable model updates.
     */
    val realEsrGeneralX4V3 = PhotoOnnxModelAsset(
        descriptor = ModelDescriptor(
            id = "realesr-general-x4v3-onnx-fp32",
            displayName = "Real-ESRGAN General x4v3",
            version = "onnx-fbf48e9a04822e36716d5217ba1dbc823698bd5c",
            mediaKinds = setOf(MediaKind.PHOTO),
            scaleFactors = setOf(4),
            downloadSizeBytes = 4_871_181L,
            licenseName = "BSD-3-Clause",
            requiresNetworkDownload = true
        ),
        remote = RemoteOnnxModel(
            id = "realesr-general-x4v3-onnx-fp32",
            downloadUrl = "https://huggingface.co/Heliosoph/realesrgan-onnx/resolve/fbf48e9a04822e36716d5217ba1dbc823698bd5c/realesr-general-x4v3.onnx",
            fileName = "realesr-general-x4v3-fp32.onnx",
            expectedSha256 = "09b757accd747d7e423c1d352b3e8f23e77cc5742d04bae958d4eb8082b76fa4",
            maximumDownloadBytes = 12L * 1024L * 1024L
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
        recommendedTileEdge = 192,
        tileOverlap = 16,
        minimumRecommendedRamBytes = 3L * 1024L * 1024L * 1024L
    )

    val defaultPhotoModel: PhotoOnnxModelAsset = realEsrGeneralX4V3

    fun availablePhotoModels(): List<PhotoOnnxModelAsset> =
        listOf(realEsrGeneralX4V3, realEsrganX4Plus)

    fun findById(id: String): PhotoOnnxModelAsset =
        availablePhotoModels().firstOrNull { it.descriptor.id == id }
            ?: throw IllegalArgumentException("Modelo fotográfico não reconhecido: $id")
}
