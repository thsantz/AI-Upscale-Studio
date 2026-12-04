package com.thsantz.aiupscalestudio.media

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * Builds a bounded-size preview from the disk-backed RGBA canvas.
 * It reads one source row at a time and never decodes the full-resolution result into RAM.
 */
data class PreviewDimensions(val width: Int, val height: Int)

object RgbaPreviewDecoder {
    internal fun calculateDimensions(
        sourceWidth: Int,
        sourceHeight: Int,
        maxDimension: Int
    ): PreviewDimensions {
        require(sourceWidth > 0 && sourceHeight > 0)
        require(maxDimension in 128..2048)
        val ratio = minOf(1.0, maxDimension.toDouble() / maxOf(sourceWidth, sourceHeight))
        return PreviewDimensions(
            width = (sourceWidth * ratio).toInt().coerceAtLeast(1),
            height = (sourceHeight * ratio).toInt().coerceAtLeast(1)
        )
    }

    suspend fun decode(
        rgbaFile: File,
        sourceWidth: Int,
        sourceHeight: Int,
        maxDimension: Int = 1024
    ): Bitmap = withContext(Dispatchers.IO) {
        require(sourceWidth > 0 && sourceHeight > 0)
        require(maxDimension in 128..2048)
        require(rgbaFile.isFile)
        val expectedBytes = Math.multiplyExact(
            Math.multiplyExact(sourceWidth.toLong(), sourceHeight.toLong()),
            4L
        )
        require(rgbaFile.length() == expectedBytes) {
            "O arquivo RGBA temporário está incompleto."
        }

        val dimensions = calculateDimensions(sourceWidth, sourceHeight, maxDimension)
        val previewWidth = dimensions.width
        val previewHeight = dimensions.height
        val rowBytes = ByteArray(Math.multiplyExact(sourceWidth, 4))
        val outputRow = IntArray(previewWidth)
        val bitmap = Bitmap.createBitmap(previewWidth, previewHeight, Bitmap.Config.ARGB_8888)

        try {
            RandomAccessFile(rgbaFile, "r").use { input ->
                val context = currentCoroutineContext()
                for (targetY in 0 until previewHeight) {
                    context.ensureActive()
                    val sourceY = (((targetY + 0.5) * sourceHeight) / previewHeight)
                        .toInt().coerceIn(0, sourceHeight - 1)
                    input.seek(Math.multiplyExact(sourceY.toLong(), rowBytes.size.toLong()))
                    input.readFully(rowBytes)
                    for (targetX in 0 until previewWidth) {
                        val sourceX = (((targetX + 0.5) * sourceWidth) / previewWidth)
                            .toInt().coerceIn(0, sourceWidth - 1)
                        val offset = sourceX * 4
                        val red = rowBytes[offset].toInt() and 0xff
                        val green = rowBytes[offset + 1].toInt() and 0xff
                        val blue = rowBytes[offset + 2].toInt() and 0xff
                        val alpha = rowBytes[offset + 3].toInt() and 0xff
                        outputRow[targetX] = Color.argb(alpha, red, green, blue)
                    }
                    bitmap.setPixels(outputRow, 0, previewWidth, 0, targetY, previewWidth, 1)
                }
            }
            bitmap
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }
}
