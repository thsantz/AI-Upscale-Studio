package com.thsantz.aiupscalestudio.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ImageOutputFormat(val compressFormat: Bitmap.CompressFormat, val mimeType: String, val extension: String) {
    JPEG(Bitmap.CompressFormat.JPEG, "image/jpeg", "jpg"),
    PNG(Bitmap.CompressFormat.PNG, "image/png", "png"),
    WEBP_LOSSLESS(Bitmap.CompressFormat.WEBP_LOSSLESS, "image/webp", "webp")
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
        runCatching {
            require(!bitmap.isRecycled) { "A imagem de saída já foi liberada." }
            require(quality in 0..100) { "Qualidade deve estar entre 0 e 100." }
            val output = resolver.openOutputStream(destination, "w")
                ?: throw IllegalStateException("Não foi possível abrir o destino para gravação.")
            output.use { stream ->
                val encoded = bitmap.compress(format.compressFormat, quality, stream)
                if (!encoded) throw IllegalStateException("O Android não conseguiu codificar a imagem.")
                stream.flush()
            }
        }
    }
}
