package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.ai.OnnxModelDownloader
import com.thsantz.aiupscalestudio.ai.RemoteOnnxModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files

class OnnxModelDownloaderTest {
    @Test
    fun installedModelIsAcceptedOnlyWhenHashMatches() = runBlocking {
        val directory = Files.createTempDirectory("onnx-model-test").toFile()
        try {
            val bytes = byteArrayOf(1, 2, 3, 4, 5, 6)
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
            val model = RemoteOnnxModel(
                id = "unit-test-model",
                downloadUrl = "https://example.com/model.onnx",
                fileName = "unit-test-model.onnx",
                expectedSha256 = hash,
                maximumDownloadBytes = 1024
            )
            assertFalse(OnnxModelDownloader.isInstalled(model, directory))
            File(directory, model.fileName).writeBytes(bytes)
            assertTrue(OnnxModelDownloader.isInstalled(model, directory))
            File(directory, model.fileName).writeBytes(byteArrayOf(9, 9, 9))
            assertFalse(OnnxModelDownloader.isInstalled(model, directory))
        } finally {
            directory.deleteRecursively()
        }
    }
}
