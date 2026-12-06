package com.thsantz.aiupscalestudio.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

data class DecodedImage(
    val bitmap: Bitmap,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val sampleSize: Int,
    val wasOrientationApplied: Boolean
)

object ImageDecoder {
    /**
     * Decodes a bounded preview and applies all eight EXIF orientation states.
     * This deliberately is not the full-resolution AI decode path.
     */
    suspend fun decodeOrientedPreview(
        resolver: ContentResolver,
        uri: Uri,
        maxDimension: Int = 2048
    ): DecodedImage = withContext(Dispatchers.IO) {
        require(maxDimension in 256..8192) { "Limite de prévia inválido." }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsDecoded = resolver.openImageInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (boundsDecoded == null && (bounds.outWidth <= 0 || bounds.outHeight <= 0)) {
            throw IllegalArgumentException(
                "O provedor do arquivo não conseguiu fornecer uma imagem decodificável. " +
                    "Tente salvar a foto no aparelho e selecioná-la novamente."
            )
        }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "Imagem inválida ou formato não suportado pelo decodificador Android."
        }

        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDimension) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = false
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openImageInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IllegalArgumentException(
            "O arquivo foi localizado, mas o provedor não conseguiu reabri-lo para decodificação."
        )

        val orientation = resolver.openImageInputStream(uri)?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        val values = when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> floatArrayOf(-1f, 0f, decoded.width.toFloat(), 0f, 1f, 0f, 0f, 0f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> floatArrayOf(-1f, 0f, decoded.width.toFloat(), 0f, -1f, decoded.height.toFloat(), 0f, 0f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> floatArrayOf(1f, 0f, 0f, 0f, -1f, decoded.height.toFloat(), 0f, 0f, 1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
            ExifInterface.ORIENTATION_ROTATE_90 -> floatArrayOf(0f, -1f, decoded.height.toFloat(), 1f, 0f, 0f, 0f, 0f, 1f)
            ExifInterface.ORIENTATION_TRANSVERSE -> floatArrayOf(0f, -1f, decoded.height.toFloat(), -1f, 0f, decoded.width.toFloat(), 0f, 0f, 1f)
            ExifInterface.ORIENTATION_ROTATE_270 -> floatArrayOf(0f, 1f, 0f, -1f, 0f, decoded.width.toFloat(), 0f, 0f, 1f)
            else -> null
        }
        if (values == null) {
            DecodedImage(decoded, bounds.outWidth, bounds.outHeight, sample, false)
        } else {
            matrix.setValues(values)
            val oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (oriented !== decoded) decoded.recycle()
            DecodedImage(oriented, bounds.outWidth, bounds.outHeight, sample, true)
        }
    }
}


/**
 * Some document providers expose a readable asset descriptor even when
 * ContentResolver.openInputStream() returns null. Keep this fallback local to
 * the URI decoder so cloud/document providers get a second supported access path.
 */
private fun ContentResolver.openImageInputStream(uri: Uri) =
    runCatching { openInputStream(uri) }.getOrNull()
        ?: runCatching { openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull()
