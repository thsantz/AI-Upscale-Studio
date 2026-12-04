package com.thsantz.aiupscalestudio.media

import androidx.exifinterface.media.ExifInterface

/**
 * Maps rectangles in EXIF-oriented display coordinates to the raw pixel
 * coordinates stored in the file. Rectangles use exclusive right/bottom edges.
 */
internal class ExifRegionMapper(
    private val rawWidth: Int,
    private val rawHeight: Int,
    val orientation: Int
) {
    val displayWidth: Int = if (orientation in SWAPPED_ORIENTATIONS) rawHeight else rawWidth
    val displayHeight: Int = if (orientation in SWAPPED_ORIENTATIONS) rawWidth else rawHeight

    init {
        require(rawWidth > 0 && rawHeight > 0)
        require(orientation in ExifInterface.ORIENTATION_NORMAL..ExifInterface.ORIENTATION_ROTATE_270) {
            "Orientação EXIF não suportada."
        }
    }

    fun toRaw(rect: ImageRect): ImageRect {
        require(rect.left >= 0 && rect.top >= 0 &&
            rect.right <= displayWidth && rect.bottom <= displayHeight) {
            "A região solicitada está fora dos limites da imagem orientada."
        }
        val points = when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                listOf(rawWidth - rect.left to rect.top, rawWidth - rect.right to rect.top,
                    rawWidth - rect.left to rect.bottom, rawWidth - rect.right to rect.bottom)
            ExifInterface.ORIENTATION_ROTATE_180 ->
                listOf(rawWidth - rect.left to rawHeight - rect.top,
                    rawWidth - rect.right to rawHeight - rect.top,
                    rawWidth - rect.left to rawHeight - rect.bottom,
                    rawWidth - rect.right to rawHeight - rect.bottom)
            ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                listOf(rect.left to rawHeight - rect.top, rect.right to rawHeight - rect.top,
                    rect.left to rawHeight - rect.bottom, rect.right to rawHeight - rect.bottom)
            ExifInterface.ORIENTATION_TRANSPOSE ->
                listOf(rect.top to rect.left, rect.bottom to rect.left,
                    rect.top to rect.right, rect.bottom to rect.right)
            ExifInterface.ORIENTATION_ROTATE_90 ->
                listOf(rect.top to rawHeight - rect.left, rect.bottom to rawHeight - rect.left,
                    rect.top to rawHeight - rect.right, rect.bottom to rawHeight - rect.right)
            ExifInterface.ORIENTATION_TRANSVERSE ->
                listOf(rawWidth - rect.top to rawHeight - rect.left,
                    rawWidth - rect.bottom to rawHeight - rect.left,
                    rawWidth - rect.top to rawHeight - rect.right,
                    rawWidth - rect.bottom to rawHeight - rect.right)
            ExifInterface.ORIENTATION_ROTATE_270 ->
                listOf(rawWidth - rect.bottom to rect.left, rawWidth - rect.top to rect.left,
                    rawWidth - rect.bottom to rect.right, rawWidth - rect.top to rect.right)
            else -> listOf(rect.left to rect.top, rect.right to rect.top,
                rect.left to rect.bottom, rect.right to rect.bottom)
        }
        return ImageRect(
            points.minOf { it.first }, points.minOf { it.second },
            points.maxOf { it.first }, points.maxOf { it.second }
        )
    }

    companion object {
        private val SWAPPED_ORIENTATIONS = setOf(
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifInterface.ORIENTATION_ROTATE_270
        )
    }
}
