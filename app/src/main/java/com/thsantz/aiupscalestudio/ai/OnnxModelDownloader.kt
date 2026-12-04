package com.thsantz.aiupscalestudio.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class RemoteOnnxModel(
    val id: String,
    val downloadUrl: String,
    val fileName: String,
    val expectedSha256: String,
    val maximumDownloadBytes: Long
) {
    init {
        require(id.matches(Regex("[a-zA-Z0-9._-]{1,80}")))
        require(fileName.matches(Regex("[a-zA-Z0-9._-]{1,120}")))
        require(downloadUrl.startsWith("https://", ignoreCase = true))
        require(expectedSha256.matches(Regex("[a-fA-F0-9]{64}")))
        require(maximumDownloadBytes > 0L)
    }
}

data class ModelDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long?
) {
    val fraction: Float?
        get() = totalBytes?.takeIf { it > 0L }?.let {
            (downloadedBytes.toDouble() / it).coerceIn(0.0, 1.0).toFloat()
        }
}

/**
 * Downloads an ONNX model into private app storage and activates it only after SHA-256 passes.
 * Redirects are followed manually and HTTPS is required at every hop.
 */
object OnnxModelDownloader {
    suspend fun isInstalled(model: RemoteOnnxModel, privateModelsDirectory: File): Boolean =
        withContext(Dispatchers.IO) {
            val root = runCatching { privateModelsDirectory.canonicalFile }.getOrNull() ?: return@withContext false
            val file = runCatching { File(root, model.fileName).canonicalFile }.getOrNull()
                ?: return@withContext false
            if (file.parentFile != root || !file.isFile || file.length() <= 0L ||
                file.length() > model.maximumDownloadBytes
            ) return@withContext false
            runCatching { sha256(file).equals(model.expectedSha256, ignoreCase = true) }.getOrDefault(false)
        }

    suspend fun download(
        model: RemoteOnnxModel,
        privateModelsDirectory: File,
        onProgress: (ModelDownloadProgress) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        require(privateModelsDirectory.exists() || privateModelsDirectory.mkdirs()) {
            "Não foi possível criar a pasta privada de modelos."
        }
        val root = privateModelsDirectory.canonicalFile
        val destination = File(root, model.fileName).canonicalFile
        require(destination.parentFile == root) { "Nome de arquivo de modelo inválido." }
        val temporary = File(root, "${model.fileName}.download.tmp")
        if (temporary.exists() && !temporary.delete()) {
            throw IllegalStateException("Não foi possível limpar o download temporário anterior.")
        }

        try {
            downloadToFile(model, temporary, onProgress)
            currentCoroutineContext().ensureActive()
            val actualHash = sha256(temporary)
            require(actualHash.equals(model.expectedSha256, ignoreCase = true)) {
                "SHA-256 inválido. O arquivo baixado foi descartado."
            }
            currentCoroutineContext().ensureActive()
            try {
                Files.move(
                    temporary.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            destination
        } catch (failure: Throwable) {
            temporary.delete()
            throw failure
        }
    }

    private suspend fun downloadToFile(
        model: RemoteOnnxModel,
        destination: File,
        onProgress: (ModelDownloadProgress) -> Unit
    ) {
        var currentUrl = URL(model.downloadUrl)
        var redirects = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            require(currentUrl.protocol.equals("https", ignoreCase = true)) {
                "O servidor tentou redirecionar o download para uma conexão insegura."
            }
            val connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "AI-Upscale-Studio/0.1")
            }
            try {
                val status = connection.responseCode
                if (status in setOf(301, 302, 303, 307, 308)) {
                    require(redirects++ < 5) { "O servidor excedeu o limite de redirecionamentos." }
                    val location = connection.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirecionamento sem endereço de destino.")
                    currentUrl = URL(currentUrl, location)
                    continue
                }
                require(status in 200..299) { "Falha no download: HTTP $status." }
                val contentLength = connection.getHeaderFieldLong("Content-Length", -1L)
                    .takeIf { it >= 0L }
                require(contentLength == null || contentLength <= model.maximumDownloadBytes) {
                    "O modelo excede o tamanho máximo permitido."
                }
                var downloaded = 0L
                BufferedInputStream(connection.inputStream).use { input ->
                    BufferedOutputStream(FileOutputStream(destination)).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            downloaded = Math.addExact(downloaded, count.toLong())
                            require(downloaded <= model.maximumDownloadBytes) {
                                "O modelo excede o tamanho máximo permitido."
                            }
                            output.write(buffer, 0, count)
                            onProgress(ModelDownloadProgress(downloaded, contentLength))
                        }
                    }
                }
                require(downloaded > 0L) { "O servidor retornou um arquivo vazio." }
                require(contentLength == null || downloaded == contentLength) {
                    "O download foi interrompido antes de terminar."
                }
                return
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
