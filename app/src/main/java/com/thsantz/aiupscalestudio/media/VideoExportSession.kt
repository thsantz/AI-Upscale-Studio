package com.thsantz.aiupscalestudio.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.io.File

/**
 * Connects bounded decode -> tiled AI processing -> hardware H.264 -> MP4 muxing.
 *
 * This is the first end-to-end export coordinator. It intentionally keeps the
 * inference session injected so the app can reuse its existing ONNX model
 * instance without loading a second copy of the network for video.
 */
class VideoExportSession(
    private val context: Context,
    private val cacheDirectory: File
) {
    suspend fun export(
        sourceUri: Uri,
        outputFile: File,
        inspection: VideoInspection,
        requestedScale: Int,
        tileEdge: Int,
        overlap: Int,
        maxFrames: Int,
        inference: TileInference<Bitmap>,
        onProgress: (completedFrames: Int, maxFrames: Int) -> Unit = { _, _ -> }
    ): VideoExportResult {
        require(inspection.isValid) { "O vídeo de origem não possui metadados válidos." }
        require(requestedScale in VideoInspection.SUPPORTED_SCALES) { "Escala de vídeo inválida." }
        require(maxFrames > 0) { "O limite de quadros deve ser positivo." }
        require(cacheDirectory.exists() || cacheDirectory.mkdirs()) {
            "Não foi possível criar a pasta temporária do processamento."
        }

        val fps = (inspection.frameRate?.toInt() ?: 30).coerceIn(1, 60)
        val plan = VideoProcessingPlan.create(
            inspection = inspection,
            scale = requestedScale,
            requestedFrameRate = fps.toDouble()
        )
        var encoder: H264FrameEncoder? = null
        var muxer: VideoAudioMuxer? = null
        var outputFormatReceived = false
        var processedFrames = 0

        try {
            muxer = VideoAudioMuxer(
                context = context,
                sourceUri = sourceUri,
                outputFile = outputFile,
                rotationDegrees = inspection.rotationDegrees
            )

            val framePipeline = VideoAiFramePipeline(
                processor = VideoFrameAiProcessor(cacheDirectory)
            )
            processedFrames = framePipeline.process(
                context = context,
                uri = sourceUri,
                inspection = inspection,
                maxFrames = maxFrames,
                requestedScale = requestedScale,
                tileEdge = tileEdge,
                overlap = overlap,
                inference = inference,
                onProcessedFrame = { artifact, completed ->
                    if (encoder == null) {
                        val created = H264FrameEncoder(
                            width = artifact.width,
                            height = artifact.height,
                            frameRate = fps,
                            bitrate = plan.outputBitrate,
                            onOutputFormat = { format ->
                                check(!outputFormatReceived) {
                                    "O encoder H.264 informou o formato de saída mais de uma vez."
                                }
                                muxer!!.onVideoFormat(format)
                                outputFormatReceived = true
                            },
                            onEncodedSample = { data, info ->
                                check(outputFormatReceived) {
                                    "O encoder produziu quadros antes de informar o formato H.264."
                                }
                                muxer!!.writeVideoSample(data, info)
                            }
                        )
                        created.start()
                        encoder = created
                    }
                    encoder!!.encode(artifact)
                    onProgress(completed, maxFrames)
                }
            )

            require(processedFrames > 0) { "Nenhum quadro foi decodificado; o MP4 não foi exportado." }
            val activeEncoder = checkNotNull(encoder) {
                "O encoder H.264 não foi inicializado."
            }
            activeEncoder.finish()
            check(outputFormatReceived) { "O encoder não forneceu o formato H.264." }
            muxer.finish()

            return VideoExportResult(
                outputFile = outputFile,
                processedFrames = processedFrames,
                frameRate = fps,
                outputWidth = Math.multiplyExact(inspection.width, requestedScale),
                outputHeight = Math.multiplyExact(inspection.height, requestedScale),
                audioPreserved = muxer.hasAudio
            )
        } catch (failure: Throwable) {
            outputFile.delete()
            throw failure
        } finally {
            runCatching { encoder?.close() }
            runCatching { muxer?.close() }
        }
    }
}

data class VideoExportResult(
    val outputFile: File,
    val processedFrames: Int,
    val frameRate: Int,
    val outputWidth: Int,
    val outputHeight: Int,
    val audioPreserved: Boolean
)
