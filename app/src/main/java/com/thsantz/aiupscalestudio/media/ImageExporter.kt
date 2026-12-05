package com.thsantz.aiupscalestudio.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class ImageOutputFormat(val compressFormat: Bitmap.CompressFormat, val mimeType: String, val extension: String) {
    JPEG(Bitmap.CompressFormat.JPEG, "image/jpeg", "jpg"),
    PNG(Bitmap.CompressFormat.PNG, "image/png", "png"),
    WEBP(Bitmap.CompressFormat.WEBP, "image/webp", "webp")
}

object ImageExporter {
    /**
     * Writes an already-rendered bitmap to a URI created with the Storage Access Framework.
     * The source is never modified. Large-image tiling must be handled by the processing engine
     * before calling this method; this method encodes one bitmap at a time.
     */
    suspend fun writeBitmap(
        resolver: ContentResolver,
        bitmap: Bitmap,
        destination: Uri,
        format: ImageOutputFormat = ImageOutputFormat.PNG,
        quality: Int = 95
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(!bitmap.isRecycled) { "A imagem de saída já foi liberada." }
            require(quality in 0..100) { "Qualidade deve estar entre 0 e 100." }
            val output = resolver.openOutputStream(destination, "w")
                ?: throw IllegalStateException("Não foi possível abrir o destino para gravação.")
            output.use { stream ->
                val encoded = bitmap.compress(format.compressFormat, quality, stream)
                if (!encoded) throw IllegalStateException("O Android não conseguiu codificar a imagem.")
                stream.flush()
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    /**
     * Streams a disk-backed RGBA8888 image to a PNG URI without allocating a full output bitmap.
     * The temporary RGBA file remains owned by the caller and is not deleted here.
     */
    suspend fun writeRgbaPng(
        resolver: ContentResolver,
        rgbaFile: File,
        width: Int,
        height: Int,
        destination: Uri,
        onProgress: (completedRows: Int, totalRows: Int) -> Unit = { _, _ -> }
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val output = resolver.openOutputStream(destination, "w")
                ?: throw IllegalStateException("Não foi possível abrir o destino para gravação.")
            output.use { stream ->
                PngRgbaStreamEncoder.encode(
                    rgbaFile = rgbaFile,
                    width = width,
                    height = height,
                    destination = stream,
                    onProgress = onProgress
                )
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
}
