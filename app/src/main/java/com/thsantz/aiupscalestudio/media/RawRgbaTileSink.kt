package com.thsantz.aiupscalestudio.media

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Disk-backed RGBA8888 canvas for the tiled pipeline.
 *
 * Tiles are written row-by-row at their final output coordinates. The complete
 * output bitmap is never allocated in memory. The resulting .rgba file is an
 * intermediate format, not a directly viewable/exportable photo; a streaming
 * image encoder must consume it in a later pipeline stage.
 */
class RawRgbaTileSink(
    private val cacheDirectory: File
) : TileImageSink<Bitmap> {

    @Volatile
    var resultFile: File? = null
        private set

    private var output: RandomAccessFile? = null
    private var outputWidth = 0
    private var outputHeight = 0

    val width: Int get() = outputWidth
    val height: Int get() = outputHeight
    private var expectedLength = 0L
    private var finished = false

    override suspend fun begin(width: Int, height: Int) = withContext(Dispatchers.IO) {
        require(width > 0 && height > 0) { "Dimensões de saída inválidas." }
        check(output == null && resultFile == null) { "Este destino já foi utilizado." }
        val byteCount = Math.multiplyExact(
            Math.multiplyExact(width.toLong(), height.toLong()),
            BYTES_PER_PIXEL.toLong()
        )
        if (!cacheDirectory.exists() && !cacheDirectory.mkdirs()) {
            throw IOException("Não foi possível criar a pasta temporária.")
        }
        val file = File.createTempFile(FILE_PREFIX, FILE_SUFFIX, cacheDirectory)
        try {
            val handle = RandomAccessFile(file, "rw")
            try {
                handle.setLength(byteCount)
                output = handle
            } catch (failure: Throwable) {
                runCatching { handle.close() }
                throw failure
            }
            outputWidth = width
            outputHeight = height
            expectedLength = byteCount
            resultFile = file
            finished = false
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }

    override suspend fun writeCore(tile: Bitmap, outputLeft: Int, outputTop: Int) =
        withContext(Dispatchers.IO) {
            val handle = checkNotNull(output) { "O destino não foi inicializado." }
            check(!finished) { "O destino já foi finalizado." }
            require(!tile.isRecycled) { "O tile já foi liberado." }
            require(outputLeft >= 0 && outputTop >= 0 &&
                outputLeft.toLong() + tile.width <= outputWidth.toLong() &&
                outputTop.toLong() + tile.height <= outputHeight.toLong()) {
                "O tile ultrapassa os limites da imagem de saída."
            }

            val pixels = IntArray(tile.width)
            val rgba = ByteArray(Math.multiplyExact(tile.width, BYTES_PER_PIXEL))
            for (row in 0 until tile.height) {
                tile.getPixels(pixels, 0, tile.width, 0, row, tile.width, 1)
                var byteIndex = 0
                for (pixel in pixels) {
                    rgba[byteIndex++] = (pixel ushr 16).toByte()
                    rgba[byteIndex++] = (pixel ushr 8).toByte()
                    rgba[byteIndex++] = pixel.toByte()
                    rgba[byteIndex++] = (pixel ushr 24).toByte()
                }
                val pixelOffset = (outputTop.toLong() + row) * outputWidth + outputLeft
                val byteOffset = Math.multiplyExact(pixelOffset, BYTES_PER_PIXEL.toLong())
                handle.seek(byteOffset)
                handle.write(rgba)
            }
        }

    override suspend fun finish() = withContext(Dispatchers.IO) {
        val handle = checkNotNull(output) { "O destino não foi inicializado." }
        check(!finished) { "O destino já foi finalizado." }
        handle.fd.sync()
        handle.close()
        output = null
        val file = checkNotNull(resultFile)
        if (!file.isFile || file.length() != expectedLength) {
            file.delete()
            resultFile = null
            throw IOException("O arquivo temporário ficou incompleto.")
        }
        finished = true
    }

    override suspend fun abort() = withContext(Dispatchers.IO) {
        runCatching { output?.close() }
        output = null
        resultFile?.delete()
        resultFile = null
        outputWidth = 0
        outputHeight = 0
        expectedLength = 0L
        finished = false
    }

    companion object {
        private const val BYTES_PER_PIXEL = 4
        private const val FILE_PREFIX = "ai-upscale-"
        private const val FILE_SUFFIX = ".rgba"
    }
}
