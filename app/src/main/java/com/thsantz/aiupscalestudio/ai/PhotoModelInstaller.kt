package com.thsantz.aiupscalestudio.ai

import com.thsantz.aiupscalestudio.core.AccelerationPreference
import java.io.File

/** Downloads (when necessary), verifies and opens a photo model for local inference. */
object PhotoModelInstaller {
    suspend fun installAndOpen(
        asset: PhotoOnnxModelAsset,
        privateModelsDirectory: File,
        acceleration: AccelerationPreference = AccelerationPreference.AUTOMATIC,
        availableMemoryBytes: Long = Long.MAX_VALUE,
        availableMemoryBytesProvider: (() -> Long)? = null,
        onProgress: (ModelDownloadProgress) -> Unit = {}
    ): OnnxModelSession {
        val installed = OnnxModelDownloader.isInstalled(asset.remote, privateModelsDirectory)
        val modelFile = if (installed) {
            File(privateModelsDirectory, asset.remote.fileName)
        } else {
            OnnxModelDownloader.download(asset.remote, privateModelsDirectory, onProgress)
        }
        return OnnxModelRuntime.open(
            modelFile = modelFile,
            privateModelsDirectory = privateModelsDirectory,
            expectedSha256 = asset.remote.expectedSha256,
            preference = acceleration,
            availableMemoryBytes = availableMemoryBytes,
            availableMemoryBytesProvider = availableMemoryBytesProvider
        )
    }
}
