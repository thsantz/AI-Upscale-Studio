package com.thsantz.aiupscalestudio.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * Reads container/track metadata only. No frame decoding or video-sized bitmap allocation.
 */
data class VideoInspection(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val rotationDegrees: Int,
    val mimeType: String?,
    val bitrate: Long?,
    val hasVideo: Boolean,
    val hasAudio: Boolean?,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val frameRate: Float? = null,
    val colorStandard: Int? = null,
    val colorTransfer: Int? = null,
    val colorRange: Int? = null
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

        internal fun resolveDurationMs(trackDurationUs: Long?, retrieverDurationMs: Long?): Long {
            val trackMs = trackDurationUs?.takeIf { it > 0L }?.div(1_000L) ?: 0L
            val fallbackMs = retrieverDurationMs?.takeIf { it > 0L } ?: 0L
            return if (trackMs > 0L) trackMs else fallbackMs
        }
    }
}

object VideoInspector {
    fun inspect(context: Context, uri: Uri): VideoInspection {
        val extractor = MediaExtractor()
        var videoFormat: MediaFormat? = null
        var audioFormat: MediaFormat? = null
        try {
            extractor.setDataSource(context, uri, null)
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                when {
                    mime.startsWith("video/") && videoFormat == null -> videoFormat = format
                    mime.startsWith("audio/") && audioFormat == null -> audioFormat = format
                }
            }
        } finally {
            extractor.release()
        }

        val video = videoFormat
        val width = video?.intOrNull(MediaFormat.KEY_WIDTH) ?: 0
        val height = video?.intOrNull(MediaFormat.KEY_HEIGHT) ?: 0
        val trackDurationUs = video?.longOrNull(MediaFormat.KEY_DURATION)

        // Some document providers omit KEY_DURATION from the track format. Read
        // container duration and rotation together as a fallback, releasing promptly.
        val containerMetadata = runCatching {
            readContainerMetadata(context, uri)
        }.getOrDefault(ContainerMetadata(null, 0))
        val durationMs = VideoInspection.resolveDurationMs(
            trackDurationUs,
            containerMetadata.durationMs
        )

        return VideoInspection(
            width = width,
            height = height,
            durationMs = durationMs,
            rotationDegrees = ((containerMetadata.rotationDegrees % 360) + 360) % 360,
            mimeType = video?.getStringOrNull(MediaFormat.KEY_MIME),
            bitrate = video?.intOrNull(MediaFormat.KEY_BIT_RATE)?.toLong(),
            hasVideo = video != null && width > 0 && height > 0,
            hasAudio = audioFormat != null,
            videoCodec = video?.getStringOrNull(MediaFormat.KEY_MIME),
            audioCodec = audioFormat?.getStringOrNull(MediaFormat.KEY_MIME),
            frameRate = video?.intOrNull(MediaFormat.KEY_FRAME_RATE)?.toFloat(),
            colorStandard = video?.intOrNull(MediaFormat.KEY_COLOR_STANDARD),
            colorTransfer = video?.intOrNull(MediaFormat.KEY_COLOR_TRANSFER),
            colorRange = video?.intOrNull(MediaFormat.KEY_COLOR_RANGE)
        )
    }

    private data class ContainerMetadata(val durationMs: Long?, val rotationDegrees: Int)

    private fun readContainerMetadata(context: Context, uri: Uri): ContainerMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            ContainerMetadata(
                durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION
                )?.toLongOrNull(),
                rotationDegrees = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
                )?.toIntOrNull() ?: 0
            )
        } finally {
            retriever.release()
        }
    }

    private fun MediaFormat.intOrNull(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

    private fun MediaFormat.longOrNull(key: String): Long? =
        if (containsKey(key)) runCatching { getLong(key) }.getOrNull() else null

    private fun MediaFormat.getStringOrNull(key: String): String? =
        if (containsKey(key)) runCatching { getString(key) }.getOrNull() else null
}
