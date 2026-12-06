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

        val (boundsDecoded, bounds) = resolver.decodeImageWithFallback(uri) {
            BitmapFactory.Options().apply { inJustDecodeBounds = true }
        }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            if (boundsDecoded == null) {
                "O provedor não conseguiu fornecer dados de imagem legíveis. " +
                    "Tente salvar a foto no aparelho e selecioná-la novamente."
            } else {
                "Imagem inválida ou formato não suportado pelo decodificador Android."
            }
        }

        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDimension) {
            sample *= 2
        }
        val (decoded, _) = resolver.decodeImageWithFallback(uri) {
            BitmapFactory.Options().apply {
                inJustDecodeBounds = false
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        }
        val preview = decoded ?: throw IllegalArgumentException(
            "O arquivo foi localizado, mas nenhum método de leitura conseguiu decodificar a prévia."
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
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> floatArrayOf(-1f, 0f, preview.width.toFloat(), 0f, 1f, 0f, 0f, 0f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> floatArrayOf(-1f, 0f, preview.width.toFloat(), 0f, -1f, preview.height.toFloat(), 0f, 0f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> floatArrayOf(1f, 0f, 0f, 0f, -1f, preview.height.toFloat(), 0f, 0f, 1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
            ExifInterface.ORIENTATION_ROTATE_90 -> floatArrayOf(0f, -1f, preview.height.toFloat(), 1f, 0f, 0f, 0f, 0f, 1f)
            ExifInterface.ORIENTATION_TRANSVERSE -> floatArrayOf(0f, -1f, preview.height.toFloat(), -1f, 0f, preview.width.toFloat(), 0f, 0f, 1f)
            ExifInterface.ORIENTATION_ROTATE_270 -> floatArrayOf(0f, 1f, 0f, -1f, 0f, preview.width.toFloat(), 0f, 0f, 1f)
            else -> null
        }
        if (values == null) {
            DecodedImage(preview, bounds.outWidth, bounds.outHeight, sample, false)
        } else {
            matrix.setValues(values)
            val oriented = Bitmap.createBitmap(preview, 0, 0, preview.width, preview.height, matrix, true)
            if (oriented !== preview) preview.recycle()
            DecodedImage(oriented, bounds.outWidth, bounds.outHeight, sample, true)
        }
    }
}


/**
 * Some document providers expose a readable asset descriptor even when
 * ContentResolver.openInputStream() returns null. Keep this fallback local to
 * the URI decoder so cloud/document providers get a second supported access path.
 */
internal fun ContentResolver.openImageInputStream(uri: Uri) =
    runCatching { openInputStream(uri) }.getOrNull()
        ?: runCatching { openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull()

/**
 * Retry decoding through both resolver APIs. A provider may return a stream
 * that opens successfully but yields no decodable bitmap; in that case the
 * asset-descriptor route is still attempted with fresh decoder options.
 */
internal fun ContentResolver.decodeImageWithFallback(
    uri: Uri,
    optionsFactory: () -> BitmapFactory.Options
): Pair<Bitmap?, BitmapFactory.Options> {
    var lastOptions = optionsFactory()
    val openers = listOf<() -> java.io.InputStream?>(
        { runCatching { openInputStream(uri) }.getOrNull() },
        { runCatching { openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull() }
    )
    for (openStream in openers) {
        val attemptOptions = optionsFactory()
        val bitmap = runCatching {
            openStream()?.use { BitmapFactory.decodeStream(it, null, attemptOptions) }
        }.getOrNull()
        lastOptions = attemptOptions
        if (bitmap != null || (attemptOptions.inJustDecodeBounds &&
                attemptOptions.outWidth > 0 && attemptOptions.outHeight > 0)
        ) return bitmap to attemptOptions
    }
    return null to lastOptions
}
