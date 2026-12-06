package com.thsantz.aiupscalestudio.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * Lightweight video metadata inspection. It does not decode frames or allocate bitmaps.
 */
data class VideoInspection(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val rotationDegrees: Int,
    val mimeType: String?,
    val bitrate: Long?,
    val hasVideo: Boolean,
    val hasAudio: Boolean?
) {
    val durationSeconds: Double get() = durationMs.coerceAtLeast(0L) / 1000.0
    val isPortrait: Boolean get() = height > width
    val isValid: Boolean get() = hasVideo && width > 0 && height > 0 && durationMs > 0L

    fun outputDimensions(scale: Int = 4): Pair<Int, Int> {
        require(scale in SUPPORTED_SCALES)
        return Math.multiplyExact(width, scale) to Math.multiplyExact(height, scale)
    }

    companion object {
        val SUPPORTED_SCALES = setOf(2, 3, 4, 5)
    }
}

object VideoInspector {
    fun inspect(context: Context, uri: Uri): VideoInspection {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun metadata(key: Int): String? = retriever.extractMetadata(key)
            val width = metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val duration = metadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rotation = metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val mime = metadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            val bitrate = metadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            // null means this Android/provider combination did not expose track metadata.
            val audioFlag = metadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            val hasAudio = audioFlag?.let { it == "yes" || it == "1" }
            return VideoInspection(
                width = width,
                height = height,
                durationMs = duration,
                rotationDegrees = ((rotation % 360) + 360) % 360,
                mimeType = mime,
                bitrate = bitrate,
                hasVideo = width > 0 && height > 0,
                hasAudio = hasAudio
            )
        } finally {
            retriever.release()
        }
    }
}
