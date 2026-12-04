package com.thsantz.aiupscalestudio.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Minimal, memory-bounded tiled inference orchestration.
 *
 * Implementations own decoding, tensor conversion, model inference, cropping and
 * output storage. The pipeline deliberately keeps only one source tile and one
 * inferred tile alive at a time; it never allocates a full-resolution bitmap.
 */
data class TileProgress(
    val completedTiles: Int,
    val totalTiles: Int,
    val percent: Int
)

interface TileImageSource<T> {
    /** Decode only the requested source rectangle. */
    suspend fun read(rect: ImageRect): T
}

interface TileInference<T> {
    /** Return a tile enlarged by exactly [scale] in both dimensions. */
    suspend fun upscale(tile: T, scale: Int): T
}

interface TileImageSink<T> {
    /** Prepare a destination canvas/file with the full output dimensions. */
    suspend fun begin(width: Int, height: Int)

    /** Write a core-only tile at output coordinates, excluding overlap. */
    suspend fun writeCore(tile: T, outputLeft: Int, outputTop: Int)

    /** Finalize the destination after every tile has been written. */
    suspend fun finish()

    /** Release temporary output after failure or cancellation. */
    suspend fun abort()
}

interface TileCropper<T> {
    /** Crop [tile] using pixel coordinates in the upscaled tile. */
    fun crop(tile: T, left: Int, top: Int, right: Int, bottom: Int): T
}

data class ImageRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    init {
        require(left >= 0 && top >= 0 && right > left && bottom > top)
    }
}

object TiledImagePipeline {
    /**
     * Runs tiles sequentially to cap peak memory. A sink must treat writeCore
     * as an incremental write; implementations must not retain all tile pixels.
     */
    suspend fun <T> process(
        imageWidth: Int,
        imageHeight: Int,
        scale: Int,
        tileEdge: Int,
        overlap: Int,
        source: TileImageSource<T>,
        inference: TileInference<T>,
        cropper: TileCropper<T>,
        sink: TileImageSink<T>,
        onProgress: (TileProgress) -> Unit = {}
    ) {
        require(scale in setOf(2, 4, 8)) { "Escala deve ser 2x, 4x ou 8x." }
        val tiles = ImageTilePlanner.plan(imageWidth, imageHeight, tileEdge, overlap)
        var sinkMayNeedAbort = false
        var completed = 0
        try {
            // Set before begin(): a sink may allocate a temporary file and then fail.
            sinkMayNeedAbort = true
            sink.begin(
                Math.multiplyExact(imageWidth, scale),
                Math.multiplyExact(imageHeight, scale)
            )
            for (tile in tiles) {
                currentCoroutineContext().ensureActive()
                val decoded = source.read(
                    ImageRect(tile.sourceLeft, tile.sourceTop, tile.sourceRight, tile.sourceBottom)
                )
                currentCoroutineContext().ensureActive()
                val upscaled = inference.upscale(decoded, scale)
                val left = Math.multiplyExact(tile.cropLeft, scale)
                val top = Math.multiplyExact(tile.cropTop, scale)
                val right = Math.multiplyExact(tile.width - tile.cropRight, scale)
                val bottom = Math.multiplyExact(tile.height - tile.cropBottom, scale)
                val core = cropper.crop(upscaled, left, top, right, bottom)
                val outputLeft = Math.multiplyExact(tile.sourceLeft + tile.cropLeft, scale)
                val outputTop = Math.multiplyExact(tile.sourceTop + tile.cropTop, scale)
                sink.writeCore(core, outputLeft, outputTop)
                completed++
                onProgress(TileProgress(completed, tiles.size, completed * 100 / tiles.size))
            }
            currentCoroutineContext().ensureActive()
            sink.finish()
        } catch (failure: Throwable) {
            if (sinkMayNeedAbort) {
                try {
                    sink.abort()
                } catch (abortFailure: Throwable) {
                    failure.addSuppressed(abortFailure)
                }
            }
            if (failure is CancellationException) throw failure
            throw failure
        }
    }
}
