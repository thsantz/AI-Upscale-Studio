package com.thsantz.aiupscalestudio.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.Closeable
import java.io.IOException

/**
 * Region decoder backed by Android's BitmapRegionDecoder.
 *
 * Only one decoded region is returned per call. The caller must close this
 * source when the job ends. EXIF orientations other than NORMAL are rejected
 * until the orientation-aware region coordinate mapper is implemented; silently
 * processing rotated pixels would produce incorrectly oriented output.
 */
class AndroidBitmapRegionSource private constructor(
    private val decoder: BitmapRegionDecoder,
    private val rawWidth: Int,
    private val rawHeight: Int
) : TileImageSource<Bitmap>, Closeable {

    val width: Int get() = rawWidth
    val height: Int get() = rawHeight

    override suspend fun read(rect: ImageRect): Bitmap {
        check(!closed) { "O decodificador já foi fechado." }
        require(rect.left >= 0 && rect.top >= 0 &&
            rect.right <= rawWidth && rect.bottom <= rawHeight) {
            "A região solicitada está fora dos limites da imagem."
        }
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inDither = false
            inMutable = false
        }
        return decoder.decodeRegion(
            Rect(rect.left, rect.top, rect.right, rect.bottom),
            options
        ) ?: throw IOException("Não foi possível decodificar a região solicitada.")
    }

    @Volatile
    private var closed = false

    override fun close() {
        if (!closed) {
            synchronized(this) {
                if (!closed) {
                    decoder.recycle()
                    closed = true
                }
            }
        }
    }

    companion object {
        /**
         * Opens a seekable region decoder using a fresh ContentResolver stream.
         * Providers that cannot supply a seekable stream may be unsupported.
         */
        fun open(contentResolver: ContentResolver, uri: Uri): AndroidBitmapRegionSource {
            val orientation = contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: throw IOException("Não foi possível abrir a imagem.")

            require(orientation == ExifInterface.ORIENTATION_NORMAL) {
                "Esta primeira versão do decodificador por regiões exige orientação EXIF normal."
            }

            val decoder = contentResolver.openInputStream(uri)?.use { input ->
                BitmapRegionDecoder.newInstance(input, false)
            } ?: throw IOException("O provedor não permitiu abrir a imagem para leitura regional.")

            return AndroidBitmapRegionSource(
                decoder = decoder,
                rawWidth = decoder.width,
                rawHeight = decoder.height
            )
        }
    }
}
