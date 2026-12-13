package com.thsantz.aiupscalestudio.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * Hardware-preferred AVC encoder for disk-backed RGBA frames.
 *
 * This component emits encoded video samples through callbacks. It deliberately
 * does not own a MediaMuxer: the later muxing stage must add the audio track,
 * wait for both track formats, then interleave samples by presentation timestamp.
 * The sample callback must consume/copy its ByteBuffer before it returns.
 */
class H264FrameEncoder(
    private val width: Int,
    private val height: Int,
    private val frameRate: Int,
    private val bitrate: Int,
    private val iFrameIntervalSeconds: Int = 2,
    private val onOutputFormat: (MediaFormat) -> Unit,
    private val onEncodedSample: (ByteBuffer, MediaCodec.BufferInfo) -> Unit
) : AutoCloseable {

    private var codec: MediaCodec? = null
    private var started = false
    private var inputColorFormat = 0
    private var lastPresentationTimeUs = -1L
    private var finished = false

    init {
        require(width > 0 && height > 0 && width % 2 == 0 && height % 2 == 0) {
            "O H.264 exige dimensões positivas e pares."
        }
        require(frameRate in 1..60) { "FPS de saída deve estar entre 1 e 60." }
        require(bitrate in 500_000..100_000_000) { "Bitrate H.264 fora do intervalo seguro." }
        require(iFrameIntervalSeconds >= 1)
    }

    fun start() {
        check(codec == null) { "O encoder já foi iniciado." }
        val selected = findSupportedEncoder()
        inputColorFormat = selected.second
        val encoder = MediaCodec.createByCodecName(selected.first)
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, inputColorFormat)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameIntervalSeconds)
                // Prevent presentation-order reordering so MP4 samples remain monotonic.
                if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            }
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            codec = encoder
            started = true
        } catch (failure: Throwable) {
            runCatching { encoder.release() }
            throw failure
        }
    }

    /** Encodes one complete RGBA frame and drains all currently available output. */
    fun encode(frame: VideoFrameArtifact) {
        check(started && !finished) { "O encoder não está ativo." }
        require(frame.width == width && frame.height == height) {
            "As dimensões do quadro não correspondem ao encoder."
        }
        val encoder = checkNotNull(codec)
        val inputIndex = awaitInputBuffer(encoder)
        val inputBuffer = encoder.getInputBuffer(inputIndex)
            ?: throw IllegalStateException("Buffer de entrada H.264 indisponível.")
        inputBuffer.clear()
        writeRgbaAsYuv420(frame.rgbaFile, inputBuffer, inputColorFormat)

        val pts = if (frame.presentationTimeUs > lastPresentationTimeUs) {
            frame.presentationTimeUs
        } else {
            lastPresentationTimeUs + 1L
        }
        lastPresentationTimeUs = pts
        encoder.queueInputBuffer(inputIndex, 0, inputBuffer.position(), pts, 0)
        drainAvailable(encoder, endOfStream = false)
    }

    /** Signals EOS and drains until the codec emits its final output buffer. */
    fun finish() {
        check(started && !finished) { "O encoder não está ativo." }
        val encoder = checkNotNull(codec)
        val inputIndex = awaitInputBuffer(encoder)
        encoder.queueInputBuffer(
            inputIndex, 0, 0,
            (lastPresentationTimeUs + TimeUnit.SECONDS.toMicros(1L) / frameRate).coerceAtLeast(0L),
            MediaCodec.BUFFER_FLAG_END_OF_STREAM
        )
        drainAvailable(encoder, endOfStream = true)
        finished = true
    }

    private fun awaitInputBuffer(encoder: MediaCodec): Int {
        repeat(MAX_INPUT_DEQUEUE_ATTEMPTS) {
            val index = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (index >= 0) return index
            drainAvailable(encoder, endOfStream = false)
        }
        throw IllegalStateException("Tempo esgotado aguardando buffer de entrada H.264.")
    }

    private fun drainAvailable(encoder: MediaCodec, endOfStream: Boolean) {
        val info = MediaCodec.BufferInfo()
        var idlePolls = 0
        while (true) {
            val outputIndex = encoder.dequeueOutputBuffer(info, if (endOfStream) CODEC_TIMEOUT_US else 0L)
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++idlePolls >= MAX_EOS_IDLE_POLLS) {
                        if (endOfStream && idlePolls >= MAX_EOS_IDLE_POLLS) {
                            throw IllegalStateException("O encoder não concluiu o flush de fim de fluxo.")
                        }
                        return
                    }
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    onOutputFormat(encoder.outputFormat)
                }
                outputIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                outputIndex >= 0 -> {
                    try {
                        if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            val output = encoder.getOutputBuffer(outputIndex)
                                ?: throw IllegalStateException("Buffer de saída H.264 indisponível.")
                            val sample = output.duplicate().apply {
                                position(info.offset)
                                limit(info.offset + info.size)
                            }.slice()
                            val copiedInfo = MediaCodec.BufferInfo().apply {
                                set(0, info.size, info.presentationTimeUs, info.flags)
                            }
                            onEncodedSample(sample, copiedInfo)
                        }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                    } finally {
                        encoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
                else -> return
            }
        }
    }

    private fun writeRgbaAsYuv420(file: File, target: ByteBuffer, colorFormat: Int) {
        val pixels = Math.multiplyExact(width.toLong(), height.toLong())
        val expectedBytes = Math.multiplyExact(pixels, 4L)
        require(file.isFile && file.length() == expectedBytes) {
            "O quadro RGBA temporário está incompleto."
        }
        val ySize = Math.toIntExact(pixels)
        val chromaSize = ySize / 4
        val required = ySize + chromaSize * 2
        require(target.remaining() >= required) {
            "O buffer H.264 é menor que o quadro YUV420 necessário."
        }

        val rowBytes = Math.multiplyExact(width, 4)
        val row0 = ByteArray(rowBytes)
        val row1 = ByteArray(rowBytes)
        val uPlaneOffset = ySize
        val vPlaneOffset = ySize + chromaSize

        RandomAccessFile(file, "r").use { input ->
            // Luma plane.
            for (y in 0 until height) {
                input.seek(y.toLong() * rowBytes)
                input.readFully(row0)
                for (x in 0 until width) {
                    val p = x * 4
                    val r = row0[p].toInt() and 0xff
                    val g = row0[p + 1].toInt() and 0xff
                    val b = row0[p + 2].toInt() and 0xff
                    target.put(y * width + x, rgbToY(r, g, b).toByte())
                }
            }

            // 2x2 averaged chroma samples.
            for (y in 0 until height step 2) {
                input.seek(y.toLong() * rowBytes)
                input.readFully(row0)
                input.readFully(row1)
                for (x in 0 until width step 2) {
                    var r = 0
                    var g = 0
                    var b = 0
                    for (dy in 0..1) {
                        val row = if (dy == 0) row0 else row1
                        for (dx in 0..1) {
                            val p = (x + dx) * 4
                            r += row[p].toInt() and 0xff
                            g += row[p + 1].toInt() and 0xff
                            b += row[p + 2].toInt() and 0xff
                        }
                    }
                    val index = (y / 2) * (width / 2) + (x / 2)
                    val u = rgbToU(r / 4, g / 4, b / 4).toByte()
                    val v = rgbToV(r / 4, g / 4, b / 4).toByte()
                    when (colorFormat) {
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar -> {
                            target.put(ySize + index * 2, u)
                            target.put(ySize + index * 2 + 1, v)
                        }
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar -> {
                            target.put(uPlaneOffset + index, u)
                            target.put(vPlaneOffset + index, v)
                        }
                        else -> throw UnsupportedOperationException("Formato YUV420 do encoder não suportado.")
                    }
                }
            }
        }
        target.position(required)
    }

    private fun findSupportedEncoder(): Pair<String, Int> {
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        val candidates = codecs.filter { it.isEncoder && it.supportedTypes.any { type ->
            type.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true)
        } }
        val ordered = candidates.sortedByDescending { info ->
            runCatching { info.isHardwareAccelerated }.getOrDefault(false)
        }
        for (info in ordered) {
            val capabilities = runCatching {
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            }.getOrNull() ?: continue
            val colors = capabilities.colorFormats.toSet()
            val selected = when {
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar in colors ->
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar in colors ->
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                else -> null
            } ?: continue
            val videoCaps = capabilities.videoCapabilities ?: continue
            if (!videoCaps.areSizeAndRateSupported(width, height, frameRate.toDouble())) continue
            return info.name to selected
        }
        throw UnsupportedOperationException(
            "Nenhum encoder H.264 disponível aceita YUV420 planar ou semiplanar nas dimensões e FPS solicitados."
        )
    }

    override fun close() {
        val encoder = codec ?: return
        codec = null
        started = false
        runCatching { if (!finished) encoder.stop() }
        runCatching { encoder.release() }
    }

    private fun rgbToY(r: Int, g: Int, b: Int): Int =
        ((47 * r + 157 * g + 16 * b + 128) shr 8) + 16

    private fun rgbToU(r: Int, g: Int, b: Int): Int =
        ((-26 * r - 87 * g + 112 * b + 128) shr 8) + 128

    private fun rgbToV(r: Int, g: Int, b: Int): Int =
        ((112 * r - 102 * g - 10 * b + 128) shr 8) + 128

    companion object {
        private const val CODEC_TIMEOUT_US = 10_000L
        private const val MAX_INPUT_DEQUEUE_ATTEMPTS = 100
        private const val MAX_EOS_IDLE_POLLS = 100
    }
}
