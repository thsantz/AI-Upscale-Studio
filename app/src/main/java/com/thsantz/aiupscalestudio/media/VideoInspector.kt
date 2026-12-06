package com.thsantz.aiupscalestudio.media

import android.content.ContentResolver
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * Lightweight, streaming-safe metadata inspection for the future video pipeline.
 * This class does not decode frames or allocate a bitmap.
 */
data class VideoInspection(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val rotationDegrees: Int,
    val mimeType: String?,
    val bitrate: Long?,
    val frameRate: Float?,
    val hasVideo: Boolean,
    val hasAudio: Boolean
) {
    val durationSeconds: Double get() = durationMs.coerceAtLeast(0L) / 1000.0
    val isPortrait: Boolean get() = height > width
    val isValid: Boolean get() = hasVideo && width > 0 && height > 0 && durationMs > 0L

    fun recommendedOutputWidth(scale: Int = 4): Int {
        require(scale in SUPPORTED_SCALES)
        return Math.multiplyExact(width, scale)
    }

    fun recommendedOutputHeight(scale: Int = 4): Int {
        require(scale in SUPPORTED_SCALES)
        return Math.multiplyExact(height, scale)
    }

    companion object {
        val SUPPORTED_SCALES = setOf(2, 3, 4, 5)
    }
}

object VideoInspector {
    fun inspect(contentResolver: ContentResolver, uri: Uri): VideoInspection {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(VideoDataSource(contentResolver, uri))
            fun metadata(key: Int): String? = retriever.extractMetadata(key)
            val width = metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val duration = metadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rotation = metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val mime = metadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            val bitrate = metadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            val frameRate = metadata(MediaDataSourceKeys.FRAME_RATE)?.toFloatOrNull()
            val hasVideo = width > 0 && height > 0
            // Track-presence metadata is not consistently exposed by MediaMetadataRetriever.
            // Do not guess: unknown is represented as false until MediaExtractor inspection exists.
            val hasAudio = false
            return VideoInspection(
                width = width,
                height = height,
                durationMs = duration,
                rotationDegrees = ((rotation % 360) + 360) % 360,
                mimeType = mime,
                bitrate = bitrate,
                frameRate = frameRate,
                hasVideo = hasVideo,
                hasAudio = hasAudio
            )
        } finally {
            retriever.release()
        }
    }

    private object VideoDataSource {
        operator fun invoke(resolver: ContentResolver, uri: Uri): android.media.MediaDataSource {
            val descriptor = resolver.openAssetFileDescriptor(uri, "r")
                ?: throw IllegalArgumentException("Não foi possível abrir o vídeo selecionado.")
            return object : android.media.MediaDataSource() {
                private val file = java.io.FileInputStream(descriptor.fileDescriptor)
                private val offset = descriptor.startOffset
                private val length = descriptor.length
                override fun readAt(position: Long, buffer: ByteArray, offsetInBuffer: Int, size: Int): Int {
                    if (position >= length && length >= 0) return -1
                    val available = if (length >= 0) minOf(size.toLong(), length - position).toInt() else size
                    synchronized(file) {
                        file.channel.position(offset + position)
                        return file.read(buffer, offsetInBuffer, available)
                    }
                }
                override fun getSize(): Long = length
                override fun close() {
                    try { file.close() } finally { descriptor.close() }
                }
            }
        }
    }

    private object MediaDataSourceKeys {
        // Optional vendor/container metadata key. Most providers return null.
        const val FRAME_RATE = 25
    }
}
