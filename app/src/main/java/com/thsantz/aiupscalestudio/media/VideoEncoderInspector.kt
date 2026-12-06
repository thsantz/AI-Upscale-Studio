package com.thsantz.aiupscalestudio.media

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.media.MediaFormat
import android.util.Range

/**
 * Queries hardware/software encoder capabilities without creating an encoder or allocating
 * video buffers. The result is advisory; the actual configure() call remains authoritative.
 */
data class VideoEncoderCapability(
    val codecName: String,
    val mimeType: String,
    val isHardwareAccelerated: Boolean,
    val isSoftwareOnly: Boolean,
    val isVendor: Boolean,
    val widthAlignment: Int,
    val heightAlignment: Int,
    val widthRange: Range<Int>,
    val heightRange: Range<Int>,
    val bitrateRange: Range<Int>,
    val maxSupportedFrameRate: Double
) {
    fun supports(width: Int, height: Int, frameRate: Double): Boolean {
        if (width <= 0 || height <= 0 || frameRate <= 0.0) return false
        if (!widthRange.contains(width) || !heightRange.contains(height)) return false
        return runCatching {
            width % widthAlignment == 0 &&
                height % heightAlignment == 0 &&
                frameRate <= maxSupportedFrameRate &&
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                    .firstOrNull { it.name == codecName }
                    ?.getCapabilitiesForType(mimeType)
                    ?.videoCapabilities
                    ?.areSizeAndRateSupported(width, height, frameRate) == true
        }.getOrDefault(false)
    }
}

object VideoEncoderInspector {
    const val MIME_H264 = "video/avc"

    /**
     * Returns the first regular encoder advertising H.264. Hardware acceleration is
     * reported separately so callers can prefer it without assuming every device has one.
     */
    fun findH264Encoders(): List<VideoEncoderCapability> {
        return MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .asSequence()
            .filter { it.isEncoder }
            .mapNotNull { info -> capabilityOrNull(info, MIME_H264) }
            .sortedWith(\n                compareByDescending<VideoEncoderCapability> { it.isHardwareAccelerated }\n                    .thenByDescending { it.isVendor }\n                    .thenBy { it.isSoftwareOnly }\n            )
            .toList()
    }

    private fun capabilityOrNull(
        info: MediaCodecInfo,
        mime: String
    ): VideoEncoderCapability? = runCatching {
        val type = info.supportedTypes.firstOrNull { it.equals(mime, ignoreCase = true) }
            ?: return null
        val video = info.getCapabilitiesForType(type).videoCapabilities ?: return null
        val rates = video.supportedFrameRates
        VideoEncoderCapability(
            codecName = info.name,
            mimeType = type,
            isHardwareAccelerated = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated else false,
            isSoftwareOnly = if (Build.VERSION.SDK_INT >= 29) info.isSoftwareOnly else false,
            isVendor = if (Build.VERSION.SDK_INT >= 29) info.isVendor else false,
            widthAlignment = video.widthAlignment.coerceAtLeast(1),
            heightAlignment = video.heightAlignment.coerceAtLeast(1),
            widthRange = video.supportedWidths,
            heightRange = video.supportedHeights,
            bitrateRange = video.bitrateRange,
            maxSupportedFrameRate = rates.upper.toDouble()
        )
    }.getOrNull()
}
