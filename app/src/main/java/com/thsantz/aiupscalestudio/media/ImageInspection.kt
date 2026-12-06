package com.thsantz.aiupscalestudio.media

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ImageInspection(
    val displayName: String?,
    val mimeType: String?,
    val fileSizeBytes: Long?,
    val width: Int,
    val height: Int,
    val exifOrientation: Int,
    val rotationDegrees: Int,
    val isMirrored: Boolean,
    val estimatedDecodedBytes: Long,
    val estimatedFourXOutputBytes: Long,
    val warnings: List<String>
) {
    val megapixels: Double get() = width.toDouble() * height.toDouble() / 1_000_000.0
}

object ImageInspector {
    suspend fun inspect(resolver: ContentResolver, uri: Uri): ImageInspection =
        withContext(Dispatchers.IO) {
            var name: String? = null
            var size: Long? = null
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                    }
                }

            val (boundsBitmap, options) = resolver.decodeImageWithFallback(uri) {
                BitmapFactory.Options().apply { inJustDecodeBounds = true }
            }
            if (options.outWidth <= 0 || options.outHeight <= 0) {
                throw IllegalArgumentException(
                    if (boundsBitmap == null) {
                        "Não foi possível ler a imagem pelo provedor. Salve uma cópia no aparelho e tente novamente."
                    } else {
                        "O arquivo não contém dimensões de imagem válidas."
                    }
                )
            }

            val exifOrientation = resolver.openImageInputStream(uri)?.use { stream ->
                runCatching {
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
            val isMirrored = exifOrientation in setOf(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface.ORIENTATION_TRANSVERSE
            )
            val rotationDegrees = when (exifOrientation) {
                ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
                else -> 0
            }

            val width = options.outWidth
            val height = options.outHeight
            if (width <= 0 || height <= 0) {
                throw IllegalArgumentException("O arquivo não contém dimensões de imagem válidas.")
            }

            val pixels = width.toLong() * height.toLong()
            val decoded = saturatedMultiply(pixels, 4L)
            val outputPixels = saturatedMultiply(pixels, 16L)
            val outputBytes = saturatedMultiply(outputPixels, 4L)
            val warnings = buildList {
                if (decoded > 512L * 1024L * 1024L) add("Imagem muito grande: a decodificação deverá usar blocos (tiles).")
                if (outputBytes > 1024L * 1024L * 1024L) add("Saída 4x pode exigir mais de 1 GB apenas para pixels; será necessário processamento em tiles.")
                if (size == null) add("O provedor não informou o tamanho do arquivo.")
            }
            ImageInspection(
                displayName = name,
                mimeType = resolver.getType(uri),
                fileSizeBytes = size,
                width = width,
                height = height,
                exifOrientation = exifOrientation,
                rotationDegrees = rotationDegrees,
                isMirrored = isMirrored,
                estimatedDecodedBytes = decoded,
                estimatedFourXOutputBytes = outputBytes,
                warnings = warnings
            )
        }
}

private fun saturatedMultiply(value: Long, factor: Long): Long =
    if (value > Long.MAX_VALUE / factor) Long.MAX_VALUE else value * factor
