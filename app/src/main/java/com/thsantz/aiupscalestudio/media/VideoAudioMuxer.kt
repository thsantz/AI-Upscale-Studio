package com.thsantz.aiupscalestudio.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import java.io.File
import java.nio.ByteBuffer

/**
 * MP4 muxer that preserves the source audio bitstream while accepting encoded
 * H.264 video samples. Only one compressed audio packet is buffered at a time.
 *
 * Call order:
 * 1) construct (audio track is discovered but muxer is not started);
 * 2) onVideoFormat() after the encoder reports its output format;
 * 3) writeVideoSample() for each encoded video sample;
 * 4) finish() after encoder EOS, which flushes remaining audio packets.
 *
 * Video timestamps must be monotonic. H264FrameEncoder disables B-frames so
 * its output order follows the input presentation order on supported codecs.
 */
class VideoAudioMuxer(
    context: Context,
    sourceUri: Uri,
    private val outputFile: File,
    rotationDegrees: Int = 0
) : AutoCloseable {

    private val extractor = MediaExtractor()
    private val muxer: MediaMuxer
    private val audioTrackIndex: Int
    private var videoTrackIndex = -1
    private var started = false
    private var finished = false
    private var audioBuffer = ByteBuffer.allocateDirect(INITIAL_AUDIO_BUFFER_BYTES)
    private var audioInfo: MediaCodec.BufferInfo? = null
    private var lastVideoPtsUs = -1L
    private var lastAudioPtsUs = -1L

    init {
        require(rotationDegrees in setOf(0, 90, 180, 270)) {
            "Rotação MP4 inválida."
        }
        outputFile.parentFile?.let { parent ->
            require(parent.exists() || parent.mkdirs()) { "Não foi possível criar a pasta de exportação." }
        }
        if (outputFile.exists() && !outputFile.delete()) {
            throw IllegalStateException("Não foi possível substituir o arquivo MP4 existente.")
        }
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            if (rotationDegrees != 0) muxer.setOrientationHint(rotationDegrees)
            extractor.setDataSource(context, sourceUri, null)
            val audioIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: -1
            audioTrackIndex = audioIndex
            if (audioIndex >= 0) {
                val audioFormat = extractor.getTrackFormat(audioIndex)
                muxer.addTrack(audioFormat)
                extractor.selectTrack(audioIndex)
                readNextAudioPacket()
            }
        } catch (failure: Throwable) {
            runCatching { extractor.release() }
            runCatching { muxer.release() }
            outputFile.delete()
            throw failure
        }
    }

    val hasAudio: Boolean get() = audioTrackIndex >= 0

    /** Adds the encoder's negotiated AVC format and starts the MP4 muxer. */
    fun onVideoFormat(format: MediaFormat) {
        check(!started && !finished) { "O muxer já foi iniciado ou finalizado." }
        require(format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC) {
            "O muxer recebeu um formato de vídeo diferente de H.264."
        }
        videoTrackIndex = muxer.addTrack(format)
        muxer.start()
        started = true
    }

    /** Writes one encoded AVC sample and advances audio to the same timeline. */
    fun writeVideoSample(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        check(started && !finished) { "O muxer não está ativo." }
        if (info.size <= 0 || (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) return
        require(info.presentationTimeUs >= 0L && info.presentationTimeUs > lastVideoPtsUs) {
            "Os timestamps do vídeo precisam ser estritamente crescentes."
        }
        writeAudioThrough(info.presentationTimeUs)
        val sample = data.duplicate()
        sample.position(0)
        sample.limit(info.size)
        muxer.writeSampleData(videoTrackIndex, sample, info)
        lastVideoPtsUs = info.presentationTimeUs
    }

    /** Flushes the rest of audio after the encoder has emitted EOS. */
    fun finish() {
        check(started && !finished) { "O muxer não pode ser finalizado neste estado." }
        // Keep audio aligned with the video actually exported (also for bounded test exports).
        while (audioInfo?.presentationTimeUs?.let { it <= lastVideoPtsUs } == true) {
            writeCurrentAudioPacket()
        }
        muxer.stop()
        finished = true
    }

    private fun writeAudioThrough(videoPtsUs: Long) {
        while (audioInfo?.presentationTimeUs?.let { it <= videoPtsUs } == true) {
            writeCurrentAudioPacket()
        }
    }

    private fun writeCurrentAudioPacket() {
        val info = audioInfo ?: return
        require(info.presentationTimeUs >= 0L && info.presentationTimeUs > lastAudioPtsUs) {
            "Os timestamps do áudio de origem não são crescentes."
        }
        audioBuffer.position(0)
        audioBuffer.limit(info.size)
        muxer.writeSampleData(audioTrackIndex, audioBuffer, info)
        lastAudioPtsUs = info.presentationTimeUs
        readNextAudioPacket()
    }

    private fun readNextAudioPacket() {
        if (audioTrackIndex < 0 || extractor.sampleTrackIndex < 0) {
            audioInfo = null
            return
        }
        if (extractor.sampleTrackIndex != audioTrackIndex) {
            // Only the selected audio track is enabled in this extractor.
            audioInfo = null
            return
        }
        val sampleSize = extractor.sampleSize
        if (sampleSize < 0L) {
            audioInfo = null
            return
        }
        require(sampleSize <= MAX_AUDIO_PACKET_BYTES) {
            "Um pacote de áudio excede o limite seguro de 16 MB."
        }
        ensureAudioCapacity(sampleSize.toInt())
        audioBuffer.clear()
        val bytesRead = extractor.readSampleData(audioBuffer, 0)
        if (bytesRead <= 0) {
            audioInfo = null
            return
        }
        val pts = extractor.sampleTime
        // MediaExtractor and MediaCodec flag bit assignments are not equivalent.
        // Audio packets are passed through unchanged; do not reinterpret container flags.
        audioInfo = MediaCodec.BufferInfo().apply {
            set(0, bytesRead, pts, 0)
        }
        extractor.advance()
    }

    private fun ensureAudioCapacity(required: Int) {
        if (audioBuffer.capacity() >= required) return
        var capacity = audioBuffer.capacity()
        while (capacity < required) capacity = (capacity * 2).coerceAtMost(MAX_AUDIO_PACKET_BYTES)
        audioBuffer = ByteBuffer.allocateDirect(capacity)
    }

    override fun close() {
        if (finished) {
            runCatching { extractor.release() }
            runCatching { muxer.release() }
            return
        }
        if (started) runCatching { muxer.stop() }
        runCatching { extractor.release() }
        runCatching { muxer.release() }
        if (outputFile.exists()) outputFile.delete()
        finished = true
    }

    companion object {
        private const val INITIAL_AUDIO_BUFFER_BYTES = 256 * 1024
        private const val MAX_AUDIO_PACKET_BYTES = 16 * 1024 * 1024
    }
}
