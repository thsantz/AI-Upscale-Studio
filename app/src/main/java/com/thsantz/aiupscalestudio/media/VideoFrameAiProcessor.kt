package com.thsantz.aiupscalestudio.media

import android.graphics.Bitmap
import java.io.File
import java.io.IOException

/**
 * Runs the existing 4x photo SR model over one decoded video frame using bounded
 * tiles, then writes the requested 2x–5x frame to a disk-backed RGBA artifact.
 *
 * The caller owns [sourceFrame]. The returned artifact is owned by the caller
 * and should be deleted after the video encoder/muxer consumes it.
 */
data class VideoFrameArtifact(
    val rgbaFile: File,
    val width: Int,
    val height: Int,
    val presentationTimeUs: Long,
    val rotationDegrees: Int
) {
    fun delete() {
        rgbaFile.delete()
        rgbaFile.parentFile?.delete() // succeeds only when the per-frame folder is empty
    }
}

class VideoFrameAiProcessor(
    private val cacheDirectory: File
) {
    suspend fun process(
        sourceFrame: Bitmap,
        presentationTimeUs: Long,
        rotationDegrees: Int,
        requestedScale: Int,
        tileEdge: Int,
        overlap: Int,
        fourXInference: TileInference<Bitmap>,
        onProgress: (TileProgress) -> Unit = {}
    ): VideoFrameArtifact {
        require(!sourceFrame.isRecycled) { "O quadro de entrada já foi liberado." }
        require(requestedScale in setOf(2, 3, 4, 5)) { "A escala deve ser 2x, 3x, 4x ou 5x." }
        require(tileEdge >= 64) { "O tile precisa ter pelo menos 64 pixels." }
        require(overlap >= 0 && overlap < tileEdge / 2) { "Sobreposição inválida." }

        val outputWidth = Math.multiplyExact(sourceFrame.width, requestedScale)
        val outputHeight = Math.multiplyExact(sourceFrame.height, requestedScale)
        val outputPixels = outputWidth.toLong() * outputHeight.toLong()
        require(outputPixels <= MAX_FRAME_OUTPUT_PIXELS) {
            "A saída deste quadro excede o limite seguro de pixels."
        }

        val frameDirectory = File(cacheDirectory, "video-frame-${presentationTimeUs.coerceAtLeast(0L)}")
        if (!frameDirectory.exists() && !frameDirectory.mkdirs()) {
            throw IOException("Não foi possível criar a pasta temporária do quadro.")
        }

        val source = object : TileImageSource<Bitmap> {
            override suspend fun read(rect: ImageRect): Bitmap {
                val cropped = Bitmap.createBitmap(
                    sourceFrame,
                    rect.left,
                    rect.top,
                    rect.width,
                    rect.height
                )
                // Android may return the original object for a full-frame crop.
                // The tiled pipeline owns and recycles every tile, so never expose
                // the caller-owned source bitmap to that release callback.
                return if (cropped === sourceFrame) {
                    cropped.copy(Bitmap.Config.ARGB_8888, false)
                        ?: throw IOException("Não foi possível copiar o quadro de origem.")
                } else {
                    cropped
                }
            }
        }

        val scaleAdapter = object : TileInference<Bitmap> {
            override suspend fun upscale(tile: Bitmap, scale: Int): Bitmap {
                require(scale == requestedScale)
                val native = fourXInference.upscale(tile, 4)
                if (requestedScale == 4) return native
                val resized = try {
                    Bitmap.createScaledBitmap(
                        native,
                        Math.multiplyExact(tile.width, requestedScale),
                        Math.multiplyExact(tile.height, requestedScale),
                        true
                    )
                } finally {
                    if (!native.isRecycled) native.recycle()
                }
                return resized
            }
        }

        val sink = RawRgbaTileSink(frameDirectory)
        try {
            TiledImagePipeline.process(
                imageWidth = sourceFrame.width,
                imageHeight = sourceFrame.height,
                scale = requestedScale,
                tileEdge = tileEdge,
                overlap = overlap,
                source = source,
                inference = scaleAdapter,
                cropper = AndroidBitmapTileCropper,
                sink = sink,
                release = { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() },
                onProgress = onProgress
            )
            val output = sink.resultFile
                ?: throw IOException("O processamento do quadro não gerou saída.")
            return VideoFrameArtifact(
                rgbaFile = output,
                width = outputWidth,
                height = outputHeight,
                presentationTimeUs = presentationTimeUs,
                rotationDegrees = rotationDegrees
            )
        } catch (failure: Throwable) {
            runCatching { sink.abort() }.onFailure { cleanup ->
                if (cleanup !== failure) failure.addSuppressed(cleanup)
            }
            frameDirectory.deleteRecursively()
            throw failure
        }
    }

    companion object {
        const val MAX_FRAME_OUTPUT_PIXELS = 16_777_216L // 4096 × 4096
    }
}
