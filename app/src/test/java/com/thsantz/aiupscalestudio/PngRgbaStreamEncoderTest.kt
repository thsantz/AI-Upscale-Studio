package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.media.PngRgbaStreamEncoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream

class PngRgbaStreamEncoderTest {
    @Test
    fun encodesValidPngChunksAndPreservesRgbaPixels() = runBlocking {
        val rgba = byteArrayOf(
            255.toByte(), 0, 0, 255.toByte(),
            0, 255.toByte(), 0, 128.toByte(),
            0, 0, 255.toByte(), 255.toByte(),
            12, 34, 56, 64
        )
        val input = File.createTempFile("rgba-test-", ".raw")
        try {
            input.writeBytes(rgba)
            val output = ByteArrayOutputStream()
            val progress = mutableListOf<Pair<Int, Int>>()
            PngRgbaStreamEncoder.encode(input, 2, 2, output) { completed, total ->
                progress += completed to total
            }
            assertEquals(listOf(1 to 2, 2 to 2), progress)

            val png = DataInputStream(ByteArrayInputStream(output.toByteArray()))
            val signature = ByteArray(8).also(png::readFully)
            assertArrayEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
                signature
            )

            val compressed = ByteArrayOutputStream()
            var sawHeader = false
            var sawEnd = false
            while (!sawEnd) {
                val length = png.readInt()
                require(length >= 0) { "Negative PNG chunk length" }
                val type = ByteArray(4).also(png::readFully)
                val chunk = ByteArray(length).also(png::readFully)
                val expectedCrc = png.readInt().toLong() and 0xFFFFFFFFL
                val crc = CRC32().apply {
                    update(type)
                    update(chunk)
                }
                assertEquals(expectedCrc, crc.value)
                when (String(type, Charsets.US_ASCII)) {
                    "IHDR" -> {
                        val header = DataInputStream(ByteArrayInputStream(chunk))
                        assertEquals(2, header.readInt())
                        assertEquals(2, header.readInt())
                        assertEquals(8, header.readUnsignedByte())
                        assertEquals(6, header.readUnsignedByte())
                        assertEquals(0, header.readUnsignedByte())
                        assertEquals(0, header.readUnsignedByte())
                        assertEquals(0, header.readUnsignedByte())
                        sawHeader = true
                    }
                    "IDAT" -> compressed.write(chunk)
                    "IEND" -> sawEnd = true
                }
            }
            assertFalse(png.available() > 0)
            assertEquals(true, sawHeader)
            val decodedRows = InflaterInputStream(
                ByteArrayInputStream(compressed.toByteArray())
            ).use { it.readBytes() }
            val expectedScanlines = byteArrayOf(
                0,
                255.toByte(), 0, 0, 255.toByte(),
                0, 255.toByte(), 0, 128.toByte(),
                0,
                0, 0, 255.toByte(), 255.toByte(),
                12, 34, 56, 64
            )
            assertArrayEquals(expectedScanlines, decodedRows)
        } finally {
            input.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsRgbaFileWithWrongByteCount() = runBlocking {
        val input = File.createTempFile("rgba-short-", ".raw")
        try {
            input.writeBytes(byteArrayOf(1, 2, 3))
            PngRgbaStreamEncoder.encode(input, 1, 1, ByteArrayOutputStream())
        } finally {
            input.delete()
        }
    }

    @Test
    fun leavesDestinationStreamOpen() = runBlocking {
        val input = File.createTempFile("rgba-open-", ".raw")
        try {
            input.writeBytes(byteArrayOf(1, 2, 3, 4))
            val output = TrackingOutputStream()
            PngRgbaStreamEncoder.encode(input, 1, 1, output)
            assertFalse(output.closed)
        } finally {
            input.delete()
        }
    }

    private class TrackingOutputStream : ByteArrayOutputStream() {
        var closed = false
        override fun close() {
            closed = true
            super.close()
        }
    }
}
