package com.thsantz.aiupscalestudio.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.Closeable
import java.io.IOException

/**
 * Reads only requested regions and returns them in EXIF-oriented display
 * coordinates. The caller must close this source when the job ends.
 */
class AndroidBitmapRegionSource private constructor(
    private val decoder: BitmapRegionDecoder,
    private val mapper: ExifRegionMapper
) : TileImageSource<Bitmap>, Closeable {

    val width: Int get() = mapper.displayWidth
    val height: Int get() = mapper.displayHeight

    override suspend fun read(rect: ImageRect): Bitmap {
        check(!closed) { "O decodificador já foi fechado." }
        val rawRect = mapper.toRaw(rect)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inDither = false
            inMutable = false
        }
        val raw = decoder.decodeRegion(
            Rect(rawRect.left, rawRect.top, rawRect.right, rawRect.bottom),
            options
        ) ?: throw IOException("Não foi possível decodificar a região solicitada.")

        val transform = orientationMatrix(mapper.orientation, raw.width, raw.height)
            ?: return raw
        return try {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, transform, false)
                .also { oriented -> if (oriented !== raw) raw.recycle() }
        } catch (failure: Throwable) {
            raw.recycle()
            throw failure
        }
    }

    @Volatile
    private var closed = false

    override fun close() {
        if (!closed) synchronized(this) {
            if (!closed) {
                decoder.recycle()
                closed = true
            }
        }
    }

    companion object {
        fun open(contentResolver: ContentResolver, uri: Uri): AndroidBitmapRegionSource {
            val rawOrientation = contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: throw IOException("Não foi possível abrir a imagem.")

            // Broken, vendor-specific or out-of-range EXIF values must not prevent
            // processing. Treat unknown orientation as the unrotated pixel layout.
            val orientation = when (rawOrientation) {
                ExifInterface.ORIENTATION_NORMAL,
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                ExifInterface.ORIENTATION_ROTATE_180,
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface.ORIENTATION_ROTATE_90,
                ExifInterface.ORIENTATION_TRANSVERSE,
                ExifInterface.ORIENTATION_ROTATE_270 -> rawOrientation
                else -> ExifInterface.ORIENTATION_NORMAL
            }

            val decoder = contentResolver.openInputStream(uri)?.use { input ->
                BitmapRegionDecoder.newInstance(input, false)
            } ?: throw IOException("O provedor não permitiu abrir a imagem para leitura regional.")

            return AndroidBitmapRegionSource(
                decoder,
                ExifRegionMapper(decoder.width, decoder.height, orientation)
            )
        }

        private fun orientationMatrix(orientation: Int, width: Int, height: Int): Matrix? {
            val values = when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                    floatArrayOf(-1f, 0f, width.toFloat(), 0f, 1f, 0f, 0f, 0f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 ->
                    floatArrayOf(-1f, 0f, width.toFloat(), 0f, -1f, height.toFloat(), 0f, 0f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                    floatArrayOf(1f, 0f, 0f, 0f, -1f, height.toFloat(), 0f, 0f, 1f)
                ExifInterface.ORIENTATION_TRANSPOSE ->
                    floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
                ExifInterface.ORIENTATION_ROTATE_90 ->
                    floatArrayOf(0f, -1f, height.toFloat(), 1f, 0f, 0f, 0f, 0f, 1f)
                ExifInterface.ORIENTATION_TRANSVERSE ->
                    floatArrayOf(0f, -1f, height.toFloat(), -1f, 0f, width.toFloat(), 0f, 0f, 1f)
                ExifInterface.ORIENTATION_ROTATE_270 ->
                    floatArrayOf(0f, 1f, 0f, -1f, 0f, width.toFloat(), 0f, 0f, 1f)
                else -> return null
            }
            return Matrix().apply { setValues(values) }
        }
    }
}
