package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.media.PngRgbaStreamEncoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

class PngRgbaStreamEncoderTest {
    @Test
    fun encodesRgbaRowsIntoReadablePng() = runBlocking {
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
            PngRgbaStreamEncoder.encode(input, 2, 2, output)

            val decoded = ImageIO.read(output.toByteArray().inputStream())
            assertEquals(2, decoded.width)
            assertEquals(2, decoded.height)
            assertEquals(0xFFFF0000.toInt(), decoded.getRGB(0, 0))
            assertEquals(0x8000FF00.toInt(), decoded.getRGB(1, 0))
            assertEquals(0xFF0000FF.toInt(), decoded.getRGB(0, 1))
            assertEquals(0x400C2238, decoded.getRGB(1, 1))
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
