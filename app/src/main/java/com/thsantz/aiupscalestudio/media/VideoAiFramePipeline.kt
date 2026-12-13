package com.thsantz.aiupscalestudio.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.io.File

/**
 * Back-pressured decode -> AI frame pipeline.
 *
 * At most one decoded Bitmap and one frame's disk-backed AI artifact are active
 * at a time. [onProcessedFrame] must consume the artifact during the callback;
 * the artifact is deleted immediately afterward. This keeps long videos from
 * accumulating decoded frames or full-resolution outputs in memory/storage.
 */
class VideoAiFramePipeline(
    private val decoder: VideoFrameDecoder = VideoFrameDecoder,
    private val processor: VideoFrameAiProcessor
) {
    suspend fun process(
        context: Context,
        uri: Uri,
        inspection: VideoInspection,
        maxFrames: Int,
        requestedScale: Int,
        tileEdge: Int,
        overlap: Int,
        inference: TileInference<Bitmap>,
        onProcessedFrame: suspend (VideoFrameArtifact, completedFrames: Int) -> Unit,
        onProgress: (completedFrames: Int, maxFrames: Int) -> Unit = { _, _ -> }
    ): Int {
        require(maxFrames > 0) { "O limite de quadros deve ser maior que zero." }
        var completed = 0
        decoder.decode(
            context = context,
            uri = uri,
            inspection = inspection,
            maxFrames = maxFrames
        ) { decoded ->
            var artifact: VideoFrameArtifact? = null
            try {
                artifact = processor.process(
                    sourceFrame = decoded.bitmap,
                    presentationTimeUs = decoded.presentationTimeUs,
                    rotationDegrees = decoded.rotationDegrees,
                    requestedScale = requestedScale,
                    tileEdge = tileEdge,
                    overlap = overlap,
                    fourXInference = inference
                )
                completed++
                onProcessedFrame(artifact, completed)
                onProgress(completed, maxFrames)
            } finally {
                artifact?.delete()
                if (!decoded.bitmap.isRecycled) decoded.bitmap.recycle()
            }
        }
        return completed
    }
}
