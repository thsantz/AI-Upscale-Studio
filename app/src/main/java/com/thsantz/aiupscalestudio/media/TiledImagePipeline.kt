package com.thsantz.aiupscalestudio.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class TileProgress(
    val completedTiles: Int,
    val totalTiles: Int,
    val percent: Int
)

data class TileTiming(
    val readNanos: Long,
    val inferenceNanos: Long,
    val cropNanos: Long,
    val writeNanos: Long
)

interface TileImageSource<T> {
    suspend fun read(rect: ImageRect): T
}

interface TileInference<T> {
    suspend fun upscale(tile: T, scale: Int): T
}

interface TileImageSink<T> {
    suspend fun begin(width: Int, height: Int)
    suspend fun writeCore(tile: T, outputLeft: Int, outputTop: Int)
    /** Flushes the current tile before its checkpoint may be persisted. */
    suspend fun commitTile(
        tileIndex: Int,
        outputLeft: Int,
        outputTop: Int,
        width: Int,
        height: Int
    ): Long? = null
    suspend fun finish()
    suspend fun abort()
}

interface TileCropper<T> {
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
     * Runs sequentially. [release] is called for each distinct tile object as soon
     * as it is no longer needed, including when inference, cropping or writing fails.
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
        release: (T) -> Unit = {},
        onProgress: (TileProgress) -> Unit = {},
        onTileTiming: (TileTiming) -> Unit = {},
        onBeforeTile: suspend (completedTiles: Int, totalTiles: Int) -> Unit = { _, _ -> },
        completedTileIndices: Set<Int> = emptySet(),
        onTileCommitted: suspend (tileIndex: Int, checksum: Long?) -> Unit = { _, _ -> }
    ) {
        require(scale in setOf(2, 3, 4, 5, 8)) { "Escala deve ser 2x, 3x, 4x, 5x ou 8x." }
        val tiles = ImageTilePlanner.plan(imageWidth, imageHeight, tileEdge, overlap)
        require(completedTileIndices.all { it in tiles.indices }) { "Checkpoint contém índice de tile inválido." }
        var sinkMayNeedAbort = false
        var completedTiles = completedTileIndices.size
        try {
            sinkMayNeedAbort = true
            sink.begin(
                Math.multiplyExact(imageWidth, scale),
                Math.multiplyExact(imageHeight, scale)
            )
            if (completedTiles > 0) {
                onProgress(TileProgress(completedTiles, tiles.size, completedTiles * 100 / tiles.size))
            }
            for ((tileIndex, tile) in tiles.withIndex()) {
                if (tileIndex in completedTileIndices) continue
                currentCoroutineContext().ensureActive()
                onBeforeTile(completedTiles, tiles.size)
                currentCoroutineContext().ensureActive()
                var decoded: T? = null
                var upscaled: T? = null
                var core: T? = null
                var tileFailure: Throwable? = null
                var readNanos = 0L
                var inferenceNanos = 0L
                var cropNanos = 0L
                var writeNanos = 0L
                try {
                    var startedAt = System.nanoTime()
                    decoded = source.read(
                        ImageRect(tile.sourceLeft, tile.sourceTop, tile.sourceRight, tile.sourceBottom)
                    )
                    readNanos = System.nanoTime() - startedAt
                    currentCoroutineContext().ensureActive()
                    startedAt = System.nanoTime()
                    upscaled = inference.upscale(decoded, scale)
                    inferenceNanos = System.nanoTime() - startedAt
                    currentCoroutineContext().ensureActive()
                    val left = Math.multiplyExact(tile.cropLeft, scale)
                    val top = Math.multiplyExact(tile.cropTop, scale)
                    val right = Math.subtractExact(
                        upscaledDimension(tile.width, scale),
                        Math.multiplyExact(tile.cropRight, scale)
                    )
                    val bottom = Math.subtractExact(
                        upscaledDimension(tile.height, scale),
                        Math.multiplyExact(tile.cropBottom, scale)
                    )
                    startedAt = System.nanoTime()
                    core = cropper.crop(upscaled, left, top, right, bottom)
                    cropNanos = System.nanoTime() - startedAt
                    val outputLeft = Math.multiplyExact(tile.sourceLeft + tile.cropLeft, scale)
                    val outputTop = Math.multiplyExact(tile.sourceTop + tile.cropTop, scale)
                    startedAt = System.nanoTime()
                    sink.writeCore(core, outputLeft, outputTop)
                    writeNanos = System.nanoTime() - startedAt
                    currentCoroutineContext().ensureActive()
                    val coreWidth = Math.multiplyExact(
                        tile.width - tile.cropLeft - tile.cropRight,
                        scale
                    )
                    val coreHeight = Math.multiplyExact(
                        tile.height - tile.cropTop - tile.cropBottom,
                        scale
                    )
                    val checksum = sink.commitTile(
                        tileIndex = tileIndex,
                        outputLeft = outputLeft,
                        outputTop = outputTop,
                        width = coreWidth,
                        height = coreHeight
                    )
                    onTileCommitted(tileIndex, checksum)
                } catch (failure: Throwable) {
                    tileFailure = failure
                    throw failure
                } finally {
                    try {
                        releaseDistinct(core, upscaled, decoded, release)
                    } catch (releaseFailure: Throwable) {
                        val originalFailure = tileFailure
                        if (originalFailure != null) {
                            if (originalFailure !== releaseFailure) originalFailure.addSuppressed(releaseFailure)
                        } else {
                            throw releaseFailure
                        }
                    }
                }
                completedTiles++
                onTileTiming(TileTiming(readNanos, inferenceNanos, cropNanos, writeNanos))
                onProgress(TileProgress(completedTiles, tiles.size, completedTiles * 100 / tiles.size))
            }
            currentCoroutineContext().ensureActive()
            sink.finish()
        } catch (failure: Throwable) {
            if (sinkMayNeedAbort) {
                try {
                    sink.abort()
                } catch (abortFailure: Throwable) {
                    if (failure !== abortFailure) failure.addSuppressed(abortFailure)
                }
            }
            if (failure is CancellationException) throw failure
            throw failure
        }
    }

    private fun upscaledDimension(value: Int, scale: Int): Int =
        Math.multiplyExact(value, scale)

    /**
     * Releases at most three distinct tile objects without allocating a temporary
     * list or identity map for every tile in a large image.
     */
    private fun <T> releaseDistinct(
        first: T?,
        second: T?,
        third: T?,
        release: (T) -> Unit
    ) {
        var firstFailure: Throwable? = null

        if (first != null) {
            try {
                release(first)
            } catch (failure: Throwable) {
                firstFailure = failure
            }
        }
        if (second != null && second !== first) {
            try {
                release(second)
            } catch (failure: Throwable) {
                val original = firstFailure
                if (original == null) firstFailure = failure
                else if (original !== failure) original.addSuppressed(failure)
            }
        }
        if (third != null && third !== first && third !== second) {
            try {
                release(third)
            } catch (failure: Throwable) {
                val original = firstFailure
                if (original == null) firstFailure = failure
                else if (original !== failure) original.addSuppressed(failure)
            }
        }

        firstFailure?.let { throw it }
    }
}
