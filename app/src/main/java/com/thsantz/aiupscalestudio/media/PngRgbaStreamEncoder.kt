package com.thsantz.aiupscalestudio.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Encodes a disk-backed, tightly packed RGBA8888 file as an 8-bit PNG.
 *
 * Memory use is bounded to one raw scanline plus a small compression buffer.
 * The caller owns [destination]; it is flushed but not closed by this method. BEST_SPEED is the default because PNG compression is lossless and faster encoding reduces export time.
 */
object PngRgbaStreamEncoder {
    private val SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private const val CHANNELS = 4
    private const val COMPRESSION_BUFFER_SIZE = 32 * 1024
    private val IDAT = byteArrayOf(0x49, 0x44, 0x41, 0x54)
    private val IHDR = byteArrayOf(0x49, 0x48, 0x44, 0x52)
    private val IEND = byteArrayOf(0x49, 0x45, 0x4E, 0x44)

    suspend fun encode(
        rgbaFile: File,
        width: Int,
        height: Int,
        destination: OutputStream,
        compressionLevel: Int = Deflater.BEST_SPEED,
        onProgress: (completedRows: Int, totalRows: Int) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        require(width > 0 && height > 0) { "Dimensões PNG inválidas." }
        require(compressionLevel in Deflater.DEFAULT_COMPRESSION..Deflater.BEST_COMPRESSION ||
            compressionLevel == Deflater.NO_COMPRESSION) {
            "Nível de compressão inválido."
        }
        val rowBytes = Math.multiplyExact(width, CHANNELS)
        val expectedLength = Math.multiplyExact(rowBytes.toLong(), height.toLong())
        require(rgbaFile.isFile && rgbaFile.length() == expectedLength) {
            "O arquivo RGBA não corresponde às dimensões informadas."
        }

        destination.write(SIGNATURE)
        val header = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN)
            .putInt(width)
            .putInt(height)
            .put(8.toByte())  // bit depth
            .put(6.toByte())  // truecolour with alpha (RGBA)
            .put(0.toByte())  // compression method
            .put(0.toByte())  // filter method
            .put(0.toByte())  // no interlace
            .array()
        writeChunk(destination, IHDR, header)

        val deflater = Deflater(compressionLevel)
        val row = ByteArray(Math.addExact(rowBytes, 1))
        val compressed = ByteArray(COMPRESSION_BUFFER_SIZE)
        try {
            FileInputStream(rgbaFile).use { input ->
                repeat(height) { rowIndex ->
                    currentCoroutineContext().ensureActive()
                    row[0] = 0 // PNG filter: None
                    var offset = 1
                    while (offset < row.size) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(row, offset, row.size - offset)
                        if (count < 0) throw IOException("Arquivo RGBA terminou antes do esperado.")
                        if (count == 0) continue
                        offset += count
                    }
                    deflater.setInput(row)
                    while (!deflater.needsInput()) {
                        currentCoroutineContext().ensureActive()
                        val count = deflater.deflate(compressed)
                        if (count > 0) writeChunk(destination, IDAT, compressed, count)
                        else if (!deflater.needsInput()) {
                            throw IOException("Falha ao comprimir uma linha PNG.")
                        }
                    }
                    onProgress(rowIndex + 1, height)
                }
                if (input.read() != -1) throw IOException("O arquivo RGBA contém dados extras.")
            }

            deflater.finish()
            while (!deflater.finished()) {
                currentCoroutineContext().ensureActive()
                val count = deflater.deflate(compressed)
                if (count <= 0 && !deflater.finished()) {
                    throw IOException("A compressão PNG não foi concluída.")
                }
                if (count > 0) writeChunk(destination, IDAT, compressed, count)
            }
        } finally {
            deflater.end()
        }
        writeChunk(destination, IEND, ByteArray(0))
        destination.flush()
    }

    private fun writeChunk(
        output: OutputStream,
        type: ByteArray,
        data: ByteArray,
        length: Int = data.size
    ) {
        require(length in 0..data.size)
        writeInt(output, length)
        output.write(type)
        output.write(data, 0, length)
        val crc = CRC32()
        crc.update(type)
        crc.update(data, 0, length)
        writeInt(output, crc.value.toInt())
    }

    private fun writeInt(output: OutputStream, value: Int) {
        output.write(value ushr 24)
        output.write(value ushr 16)
        output.write(value ushr 8)
        output.write(value)
    }
}
