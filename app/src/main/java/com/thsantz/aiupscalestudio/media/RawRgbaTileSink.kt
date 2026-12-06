package com.thsantz.aiupscalestudio.media

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import android.os.StatFs
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.CRC32
import kotlin.coroutines.CoroutineContext

/**
 * Disk-backed RGBA8888 canvas for the tiled pipeline.
 * Reuses row buffers and writes by absolute FileChannel offsets to avoid a seek
 * and fresh array allocation for every output row.
 */
class RawRgbaTileSink(
    private val cacheDirectory: File,
    private val resumeFile: File? = null,
    private val preserveOnAbort: Boolean = false,
    private val durableCommits: Boolean = false
) : TileImageSink<Bitmap> {

    @Volatile
    var resultFile: File? = null
        private set

    private var output: RandomAccessFile? = null
    private var channel: FileChannel? = null
    private var outputWidth = 0
    private var outputHeight = 0
    private var expectedLength = 0L
    private var finished = false

    // Pipeline writes tiles sequentially, so one pair of row buffers is sufficient.
    private var pixelRow = IntArray(0)
    private var rgbaRow = ByteArray(0)
    private var rowByteBuffer: ByteBuffer = ByteBuffer.allocate(0)
    private val currentTileChecksum = CRC32()

    val width: Int get() = outputWidth
    val height: Int get() = outputHeight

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
        val requestedFile = resumeFile
        val reusableOutput = requestedFile != null &&
            requestedFile.isFile && requestedFile.length() == byteCount
        if (!reusableOutput) {
            val availableBytes = StatFs(cacheDirectory.absolutePath).availableBytes
            val requiredBytes = try {
                OutputStoragePolicy.requiredAvailableBytes(byteCount)
            } catch (failure: ArithmeticException) {
                throw IOException("A imagem exige um arquivo temporário grande demais.", failure)
            }
            if (!OutputStoragePolicy.hasCapacity(availableBytes, byteCount)) {
                val availableMb = availableBytes / (1024L * 1024L)
                val requiredMb = requiredBytes / (1024L * 1024L)
                throw IOException("Espaço insuficiente para processar esta imagem: disponíveis ${availableMb} MB; necessários aproximadamente ${requiredMb} MB incluindo reserva de segurança.")
            }
        }
        val file = if (requestedFile != null) {
            if (requestedFile.exists() && !reusableOutput && !requestedFile.delete()) {
                throw IOException("Não foi possível descartar o arquivo temporário incompatível.")
            }
            requestedFile
        } else {
            File.createTempFile(FILE_PREFIX, FILE_SUFFIX, cacheDirectory)
        }
        try {
            val handle = RandomAccessFile(file, "rw")
            try {
                handle.setLength(byteCount)
                output = handle
                channel = handle.channel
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
            val fileChannel = checkNotNull(channel) { "O destino não foi inicializado." }
            check(!finished) { "O destino já foi finalizado." }
            require(!tile.isRecycled) { "O tile já foi liberado." }
            require(outputLeft >= 0 && outputTop >= 0 &&
                outputLeft.toLong() + tile.width <= outputWidth.toLong() &&
                outputTop.toLong() + tile.height <= outputHeight.toLong()) {
                "O tile ultrapassa os limites da imagem de saída."
            }

            val rowBytes = Math.multiplyExact(tile.width, BYTES_PER_PIXEL)
            currentTileChecksum.reset()
            ensureRowCapacity(tile.width)
            for (row in 0 until tile.height) {
                // A large tile can contain many rows; observe cancellation during the write,
                // not only after the entire tile has reached disk.
                currentCoroutineContext().ensureActive()
                tile.getPixels(pixelRow, 0, tile.width, 0, row, tile.width, 1)
                var byteIndex = 0
                for (column in 0 until tile.width) {
                    val pixel = pixelRow[column]
                    rgbaRow[byteIndex++] = (pixel ushr 16).toByte()
                    rgbaRow[byteIndex++] = (pixel ushr 8).toByte()
                    rgbaRow[byteIndex++] = pixel.toByte()
                    rgbaRow[byteIndex++] = (pixel ushr 24).toByte()
                }

                currentTileChecksum.update(rgbaRow, 0, rowBytes)
                rowByteBuffer.clear()
                rowByteBuffer.limit(rowBytes)
                val pixelOffset = (outputTop.toLong() + row) * outputWidth + outputLeft
                val byteOffset = Math.multiplyExact(pixelOffset, BYTES_PER_PIXEL.toLong())
                var written = 0L
                while (rowByteBuffer.hasRemaining()) {
                    currentCoroutineContext().ensureActive()
                    val count = fileChannel.write(rowByteBuffer, byteOffset + written)
                    if (count <= 0) throw IOException("Não foi possível gravar a linha RGBA.")
                    written += count
                }
            }
        }

    private fun ensureRowCapacity(width: Int) {
        if (pixelRow.size < width) {
            pixelRow = IntArray(width)
            rgbaRow = ByteArray(Math.multiplyExact(width, BYTES_PER_PIXEL))
            rowByteBuffer = ByteBuffer.wrap(rgbaRow)
        }
    }

    /** Makes all bytes from the just-written tile durable before journal update. */
    override suspend fun commitTile(
        tileIndex: Int,
        outputLeft: Int,
        outputTop: Int,
        width: Int,
        height: Int
    ): Long? = withContext(Dispatchers.IO) {
        check(!finished) { "O destino já foi finalizado." }
        val handle = checkNotNull(output) { "O destino não foi inicializado." }
        if (!durableCommits) return@withContext null
        handle.fd.sync()
        currentTileChecksum.value
    }

    override suspend fun finish() = withContext(Dispatchers.IO) {
        val handle = checkNotNull(output) { "O destino não foi inicializado." }
        check(!finished) { "O destino já foi finalizado." }
        handle.fd.sync()
        handle.close()
        output = null
        channel = null
        val file = checkNotNull(resultFile)
        if (!file.isFile || file.length() != expectedLength) {
            file.delete()
            resultFile = null
            throw IOException("O arquivo temporário ficou incompleto.")
        }
        finished = true
        pixelRow = IntArray(0)
        rgbaRow = ByteArray(0)
        rowByteBuffer = ByteBuffer.allocate(0)
    }

    override suspend fun abort() = withContext(Dispatchers.IO) {
        runCatching { output?.close() }
        output = null
        channel = null
        if (!preserveOnAbort) {
            resultFile?.delete()
            resultFile = null
        }
        outputWidth = 0
        outputHeight = 0
        expectedLength = 0L
        finished = false
        pixelRow = IntArray(0)
        rgbaRow = ByteArray(0)
        rowByteBuffer = ByteBuffer.allocate(0)
    }

    companion object {
        private const val BYTES_PER_PIXEL = 4
        private const val CHECKSUM_BUFFER_BYTES = 64 * 1024

        /** Cancellable, bounded-memory checksum verification for worker resume. */
        suspend fun checksumFileRegionCancellable(
            file: File,
            outputWidth: Int,
            outputHeight: Int,
            left: Int,
            top: Int,
            width: Int,
            height: Int
        ): Long = withContext(Dispatchers.IO) {
            RandomAccessFile(file, "r").use { handle ->
                checksumRegion(
                    channel = handle.channel,
                    outputWidth = outputWidth,
                    outputHeight = outputHeight,
                    left = left,
                    top = top,
                    width = width,
                    height = height,
                    context = currentCoroutineContext()
                )
            }
        }

        /** Recomputes a saved tile checksum before its pixels are trusted on resume. */
        fun checksumFileRegion(
            file: File,
            outputWidth: Int,
            outputHeight: Int,
            left: Int,
            top: Int,
            width: Int,
            height: Int
        ): Long = RandomAccessFile(file, "r").use { handle ->
            checksumRegion(
                channel = handle.channel,
                outputWidth = outputWidth,
                outputHeight = outputHeight,
                left = left,
                top = top,
                width = width,
                height = height,
                context = null
            )
        }

        private fun checksumRegion(
            channel: FileChannel,
            outputWidth: Int,
            outputHeight: Int,
            left: Int,
            top: Int,
            width: Int,
            height: Int,
            context: CoroutineContext?
        ): Long {
            require(outputWidth > 0 && outputHeight > 0)
            require(left >= 0 && top >= 0 && width > 0 && height > 0)
            require(left.toLong() + width <= outputWidth.toLong())
            require(top.toLong() + height <= outputHeight.toLong())
            val crc = CRC32()
            val buffer = ByteBuffer.allocate(minOf(CHECKSUM_BUFFER_BYTES, Math.multiplyExact(width, BYTES_PER_PIXEL)))
            val rowBytes = Math.multiplyExact(width, BYTES_PER_PIXEL)
            for (row in 0 until height) {
                var rowOffset = 0
                while (rowOffset < rowBytes) {
                    context?.ensureActive()
                    buffer.clear()
                    buffer.limit(minOf(buffer.capacity(), rowBytes - rowOffset))
                    val pixelOffset = (top.toLong() + row) * outputWidth + left
                    val baseOffset = Math.multiplyExact(pixelOffset, BYTES_PER_PIXEL.toLong()) + rowOffset
                    var read = 0
                    while (buffer.hasRemaining()) {
                        context?.ensureActive()
                        val count = channel.read(buffer, baseOffset + read)
                        if (count < 0) throw IOException("Dados RGBA incompletos ao validar checkpoint.")
                        if (count == 0) continue
                        read += count
                    }
                    crc.update(buffer.array(), 0, read)
                    rowOffset += read
                }
            }
            return crc.value
        }
        private const val FILE_PREFIX = "ai-upscale-"
        private const val FILE_SUFFIX = ".rgba"
    }
}
