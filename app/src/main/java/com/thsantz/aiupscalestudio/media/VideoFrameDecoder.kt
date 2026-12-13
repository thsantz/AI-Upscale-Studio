package com.thsantz.aiupscalestudio.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer

/**
 * A single decoded video frame. The callback owns [bitmap] and must recycle it
 * when it has finished processing the frame.
 */
data class DecodedVideoFrame(
    val bitmap: Bitmap,
    val presentationTimeUs: Long,
    val rotationDegrees: Int
)

/**
 * Hardware-preferred, bounded-memory frame decoder.
 *
 * Decodes only the selected video track and delivers one Bitmap at a time.
 * It deliberately does not upscale or encode. Audio is not decoded; callers
 * must preserve/remux the original audio track in a later muxing stage.
 *
 * Some devices/codecs do not expose output through getOutputImage(). Those
 * inputs fail with a clear error rather than silently returning corrupt frames.
 */
object VideoFrameDecoder {

    private const val TIMEOUT_US = 10_000L
    private const val DEFAULT_MAX_FRAMES = 120
    private const val MAX_DECODED_FRAME_PIXELS = 8_294_400L // 4K UHD

    suspend fun decode(
        context: Context,
        uri: Uri,
        inspection: VideoInspection,
        maxFrames: Int = DEFAULT_MAX_FRAMES,
        onFrame: suspend (DecodedVideoFrame) -> Unit
    ): Int {
        require(inspection.isValid) { "Os metadados do vídeo são inválidos." }
        require(maxFrames > 0) { "O limite de quadros precisa ser maior que zero." }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var started = false
        var decodedFrames = 0

        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index)
                    .getString(MediaFormat.KEY_MIME)
                    ?.startsWith("video/") == true
            } ?: throw IllegalArgumentException("Nenhuma faixa de vídeo foi encontrada.")

            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("O codec de vídeo não foi identificado.")
            extractor.selectTrack(trackIndex)

            // createDecoderByType lets Android choose the preferred implementation;
            // the platform normally selects the vendor hardware decoder when available.
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()
            started = true

            var inputEos = false
            var outputEos = false
            var outputColorStandard = inputFormat.intOrNull(MediaFormat.KEY_COLOR_STANDARD)
            var outputColorRange = inputFormat.intOrNull(MediaFormat.KEY_COLOR_RANGE)

            while (!outputEos && decodedFrames < maxFrames) {
                currentCoroutineContext().ensureActive()

                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                            ?: throw IllegalStateException("Buffer de entrada indisponível.")
                        inputBuffer.clear()
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            val pts = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(
                                inputIndex, 0, sampleSize, pts, extractor.sampleFlags
                            )
                            extractor.advance()
                        }
                    }
                }

                val info = MediaCodec.BufferInfo()
                when (val outputIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        // Prefer the decoder's negotiated output metadata over the
                        // container's input hints when the codec exposes it.
                        val outputFormat = codec.outputFormat
                        outputColorStandard = outputFormat.intOrNull(MediaFormat.KEY_COLOR_STANDARD)
                            ?: outputColorStandard
                        outputColorRange = outputFormat.intOrNull(MediaFormat.KEY_COLOR_RANGE)
                            ?: outputColorRange
                    }
                    MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                    else -> if (outputIndex >= 0) {
                        try {
                            if (info.size > 0) {
                                val image = codec.getOutputImage(outputIndex)
                                    ?: throw UnsupportedOperationException(
                                        "Este decodificador não disponibilizou quadros YUV por getOutputImage()."
                                    )
                                try {
                                    val bitmap = image.toArgbBitmap(
                                        outputColorStandard,
                                        outputColorRange
                                    )
                                    var ownershipTransferred = false
                                    try {
                                        onFrame(
                                            DecodedVideoFrame(
                                                bitmap = bitmap,
                                                presentationTimeUs = info.presentationTimeUs,
                                                rotationDegrees = inspection.rotationDegrees
                                            )
                                        )
                                        ownershipTransferred = true
                                        decodedFrames++
                                    } finally {
                                        if (!ownershipTransferred && !bitmap.isRecycled) bitmap.recycle()
                                    }
                                } finally {
                                    image.close()
                                }
                            }
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputEos = true
                            }
                        } finally {
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
            }
            return decodedFrames
        } finally {
            if (started) runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun Image.toArgbBitmap(colorStandard: Int?, colorRange: Int?): Bitmap {
        require(format == ImageFormat.YUV_420_888) {
            "Formato de imagem decodificada não suportado: $format."
        }
        require(planes.size >= 3) { "A imagem YUV não contém três planos." }

        val crop = cropRect
        val width = crop.width()
        val height = crop.height()
        require(width > 0 && height > 0) { "O quadro decodificado está vazio." }
        require(width.toLong() * height.toLong() <= MAX_DECODED_FRAME_PIXELS) {
            "Quadro acima do limite seguro de 4K para esta etapa do processamento."
        }

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuffer = yPlane.buffer.duplicate()
        val uBuffer = uPlane.buffer.duplicate()
        val vBuffer = vPlane.buffer.duplicate()
        val pixels = IntArray(width * height)

        val isFullRange = colorRange == MediaFormat.COLOR_RANGE_FULL
        val isBt709 = colorStandard == MediaFormat.COLOR_STANDARD_BT709

        for (row in 0 until height) {
            val sourceY = row + crop.top
            for (column in 0 until width) {
                val sourceX = column + crop.left
                val y = yBuffer.get(sourceY * yPlane.rowStride + sourceX * yPlane.pixelStride).toInt() and 0xff
                val chromaX = sourceX / 2
                val chromaY = sourceY / 2
                val u = (uBuffer.get(chromaY * uPlane.rowStride + chromaX * uPlane.pixelStride).toInt() and 0xff) - 128
                val v = (vBuffer.get(chromaY * vPlane.rowStride + chromaX * vPlane.pixelStride).toInt() and 0xff) - 128

                val yy = if (isFullRange) y.toDouble() else ((y - 16).coerceAtLeast(0) * 1.164383)
                val red: Double
                val green: Double
                val blue: Double
                if (isFullRange && isBt709) {
                    red = yy + 1.5748 * v
                    green = yy - 0.1873 * u - 0.4681 * v
                    blue = yy + 1.8556 * u
                } else if (isFullRange) {
                    red = yy + 1.402 * v
                    green = yy - 0.344136 * u - 0.714136 * v
                    blue = yy + 1.772 * u
                } else if (isBt709) {
                    red = yy + 1.7927 * v
                    green = yy - 0.2132 * u - 0.5329 * v
                    blue = yy + 2.1124 * u
                } else {
                    red = yy + 1.596027 * v
                    green = yy - 0.391762 * u - 0.812968 * v
                    blue = yy + 2.017232 * u
                }

                pixels[row * width + column] =
                    (0xff shl 24) or
                    (red.toInt().coerceIn(0, 255) shl 16) or
                    (green.toInt().coerceIn(0, 255) shl 8) or
                    blue.toInt().coerceIn(0, 255)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun MediaFormat.intOrNull(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

}
