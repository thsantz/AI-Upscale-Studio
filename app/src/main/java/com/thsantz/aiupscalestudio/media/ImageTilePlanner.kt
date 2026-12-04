package com.thsantz.aiupscalestudio.media

/**
 * Produces deterministic source rectangles for tiled inference.
 * The overlap is context shared with neighboring tiles; consumers should crop
 * the corresponding border from each processed tile before stitching.
 */
data class ImageTile(
    val index: Int,
    val column: Int,
    val row: Int,
    val sourceLeft: Int,
    val sourceTop: Int,
    val sourceRight: Int,
    val sourceBottom: Int,
    val cropLeft: Int,
    val cropTop: Int,
    val cropRight: Int,
    val cropBottom: Int
) {
    val width: Int get() = sourceRight - sourceLeft
    val height: Int get() = sourceBottom - sourceTop
}

object ImageTilePlanner {
    fun plan(
        imageWidth: Int,
        imageHeight: Int,
        tileEdge: Int,
        overlap: Int
    ): List<ImageTile> {
        require(imageWidth > 0 && imageHeight > 0) { "Dimensões da imagem inválidas." }
        require(tileEdge >= 64) { "Tile muito pequeno." }
        require(overlap >= 0 && overlap < tileEdge / 2) { "Sobreposição deve ser menor que metade do tile." }

        val stride = tileEdge - overlap * 2
        val columns = ((imageWidth - 1) / stride) + 1
        val rows = ((imageHeight - 1) / stride) + 1
        val result = ArrayList<ImageTile>(columns * rows)
        var index = 0
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val coreLeft = column * stride
                val coreTop = row * stride
                val coreRight = minOf(imageWidth, coreLeft + stride)
                val coreBottom = minOf(imageHeight, coreTop + stride)
                val left = maxOf(0, coreLeft - overlap)
                val top = maxOf(0, coreTop - overlap)
                val right = minOf(imageWidth, coreRight + overlap)
                val bottom = minOf(imageHeight, coreBottom + overlap)
                result += ImageTile(
                    index = index++,
                    column = column,
                    row = row,
                    sourceLeft = left,
                    sourceTop = top,
                    sourceRight = right,
                    sourceBottom = bottom,
                    cropLeft = coreLeft - left,
                    cropTop = coreTop - top,
                    cropRight = right - coreRight,
                    cropBottom = bottom - coreBottom
                )
            }
        }
        return result
    }
}
