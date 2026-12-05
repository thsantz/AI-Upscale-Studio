package com.thsantz.aiupscalestudio.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Concrete Android bridge: regional decoding -> tiled inference -> disk-backed RGBA canvas.
 * A real model implementation is supplied through [TileInference]; no placeholder AI is run.
 */
data class PhotoTileResumeConfig(
    val directory: File,
    val sourceFingerprint: String,
    val modelSha256: String
)

class PhotoTileProcessor(
    private val contentResolver: ContentResolver,
    private val cacheDirectory: File
) {
    suspend fun process(
        input: Uri,
        scale: Int,
        tileEdge: Int,
        overlap: Int,
        inference: TileInference<Bitmap>,
        onProgress: (TileProgress) -> Unit = {},
        onTileTiming: (TileTiming) -> Unit = {},
        onBeforeTile: suspend (completedTiles: Int, totalTiles: Int) -> Unit = { _, _ -> },
        resumeConfig: PhotoTileResumeConfig? = null
    ): PhotoProcessingArtifact = withContext(Dispatchers.IO) {
        val source = AndroidBitmapRegionSource.open(contentResolver, input)
        var sink: RawRgbaTileSink? = null
        var primaryFailure: Throwable? = null
        var completedArtifact: PhotoProcessingArtifact? = null
        try {
            val tilePlan = ImageTilePlanner.plan(source.width, source.height, tileEdge, overlap)
            val checkpointStore = resumeConfig?.let { config ->
                TileCheckpointStore(
                    directory = config.directory,
                    identity = TileCheckpointStore.Identity(
                        sourceFingerprint = config.sourceFingerprint,
                        modelSha256 = config.modelSha256,
                        scale = scale,
                        imageWidth = source.width,
                        imageHeight = source.height,
                        tileEdge = tileEdge,
                        overlap = overlap
                    ),
                    tileCount = tilePlan.size
                )
            }
            val resumeOutput = resumeConfig?.let { File(it.directory, "upscale-output.rgba") }
            if (checkpointStore != null) {
                val expectedBytes = Math.multiplyExact(
                    Math.multiplyExact(source.width.toLong() * scale, source.height.toLong() * scale),
                    4L
                )
                if (resumeOutput?.isFile != true || resumeOutput.length() != expectedBytes) {
                    if (!checkpointStore.clear()) {
                        throw IOException("Não foi possível invalidar checkpoints sem saída íntegra.")
                    }
                } else {
                    checkpointStore.load()
                }
            }
            sink = if (resumeConfig != null) {
                RawRgbaTileSink(
                    cacheDirectory = resumeConfig.directory,
                    resumeFile = File(resumeConfig.directory, "upscale-output.rgba"),
                    preserveOnAbort = true,
                    durableCommits = true
                )
            } else {
                RawRgbaTileSink(cacheDirectory)
            }
            val activeSink = checkNotNull(sink)
            TiledImagePipeline.process(
                imageWidth = source.width,
                imageHeight = source.height,
                scale = scale,
                tileEdge = tileEdge,
                overlap = overlap,
                source = source,
                inference = inference,
                cropper = AndroidBitmapTileCropper,
                sink = activeSink,
                release = { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() },
                onProgress = onProgress,
                onTileTiming = onTileTiming,
                onBeforeTile = onBeforeTile,
                completedTileIndices = checkpointStore?.completedIndices() ?: emptySet(),
                onTileCommitted = { tileIndex -> checkpointStore?.markCompleted(tileIndex) }
            )
            if (checkpointStore != null && !checkpointStore.clear()) {
                throw IOException("Não foi possível finalizar o diário de retomada.")
            }
            val output = activeSink.resultFile
                ?: throw IOException("O processamento terminou sem gerar o arquivo de saída.")
            PhotoProcessingArtifact(
                rgbaFile = output,
                width = activeSink.width,
                height = activeSink.height
            ).also { completedArtifact = it }
        } catch (failure: Throwable) {
            primaryFailure = failure
            runCatching { sink?.abort() }.onFailure { cleanupFailure ->
                if (cleanupFailure !== failure) failure.addSuppressed(cleanupFailure)
            }
            throw failure
        } finally {
            try {
                source.close()
            } catch (closeFailure: Throwable) {
                val originalFailure = primaryFailure
                if (originalFailure != null) {
                    if (originalFailure !== closeFailure) originalFailure.addSuppressed(closeFailure)
                } else {
                    completedArtifact?.delete()
                    throw closeFailure
                }
            }
        }
    }

    suspend fun exportPng(
        artifact: PhotoProcessingArtifact,
        destination: Uri,
        onProgress: (completedRows: Int, totalRows: Int) -> Unit = { _, _ -> }
    ): Result<Unit> = ImageExporter.writeRgbaPng(
        resolver = contentResolver,
        rgbaFile = artifact.rgbaFile,
        width = artifact.width,
        height = artifact.height,
        destination = destination,
        onProgress = onProgress
    )
}

/** Crops the non-overlapping core from an upscaled Android bitmap tile. */
object AndroidBitmapTileCropper : TileCropper<Bitmap> {
    override fun crop(tile: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Bitmap {
        require(!tile.isRecycled) { "O tile de entrada já foi liberado." }
        require(left >= 0 && top >= 0 && right <= tile.width && bottom <= tile.height &&
            right > left && bottom > top) {
            "A região central do tile está fora dos limites."
        }
        return if (left == 0 && top == 0 && right == tile.width && bottom == tile.height) {
            tile
        } else {
            Bitmap.createBitmap(tile, left, top, right - left, bottom - top)
        }
    }
}

/**
 * Temporary processing result. The caller must call [delete] after export or cancellation.
 * It is deliberately not automatically deleted when exported so the user can retry saving.
 */
data class PhotoProcessingArtifact(
    val rgbaFile: File,
    val width: Int,
    val height: Int
) : Closeable {
    init {
        require(width > 0 && height > 0)
        require(rgbaFile.isFile)
    }

    override fun close() {
        delete()
    }

    fun delete(): Boolean = !rgbaFile.exists() || rgbaFile.delete()
}
