package com.thsantz.aiupscalestudio.media

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RawRgbaTileChecksumTest {
    @Test
    fun checksumCoversOnlyRequestedRgbaRectangle() {
        val file = Files.createTempFile("rgba-checksum", ".raw").toFile()
        try {
            val bytes = ByteArray(3 * 2 * 4) { it.toByte() }
            file.writeBytes(bytes)
            val selected = bytes.sliceArray((4 until 12).toList() + (16 until 24).toList())
            val expected = CRC32().apply { update(selected) }.value

            val actual = RawRgbaTileSink.checksumFileRegion(
                file = file,
                outputWidth = 3,
                outputHeight = 2,
                left = 1,
                top = 0,
                width = 2,
                height = 2
            )
            assertEquals(expected, actual)
        } finally {
            file.delete()
        }
    }

    @Test
    fun checksumChangesWhenSavedTileBytesAreCorrupted() {
        val file = Files.createTempFile("rgba-corruption", ".raw").toFile()
        try {
            file.writeBytes(ByteArray(4 * 4 * 4) { (it * 3).toByte() })
            val before = RawRgbaTileSink.checksumFileRegion(file, 4, 4, 1, 1, 2, 2)
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(((1 * 4 + 1) * 4).toLong())
                raf.writeByte(0x7f)
            }
            val after = RawRgbaTileSink.checksumFileRegion(file, 4, 4, 1, 1, 2, 2)
            assertNotEquals(before, after)
        } finally {
            file.delete()
        }
    }
}
