package com.thsantz.aiupscalestudio.media

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.Range

/**
 * Inspects available video decoders for a source MIME type.
 * This does not instantiate a decoder or prove real-time performance.
 */
data class VideoDecoderCapability(
    val codecName: String,
    val mimeType: String,
    val isHardwareAccelerated: Boolean,
    val isSoftwareOnly: Boolean,
    val isVendor: Boolean,
    val widthAlignment: Int,
    val heightAlignment: Int,
    val widthRange: Range<Int>,
    val heightRange: Range<Int>,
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
                    .firstOrNull { it.name == codecName && !it.isEncoder }
                    ?.getCapabilitiesForType(mimeType)
                    ?.videoCapabilities
                    ?.areSizeAndRateSupported(width, height, frameRate) == true
        }.getOrDefault(false)
    }
}

object VideoDecoderInspector {

    /**
     * Returns regular decoders advertising the requested video MIME type.
     * Hardware decoders are ordered first, but callers must still check supports().
     */
    fun findDecoders(mimeType: String): List<VideoDecoderCapability> {
        require(mimeType.startsWith("video/", ignoreCase = true)) {
            "O MIME informado não é um formato de vídeo."
        }

        return MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .asSequence()
            .filterNot { it.isEncoder }
            .mapNotNull { info -> capabilityOrNull(info, mimeType) }
            .sortedWith(
                compareByDescending<VideoDecoderCapability> { it.isHardwareAccelerated }
                    .thenByDescending { it.isVendor }
                    .thenBy { it.isSoftwareOnly }
            )
            .toList()
    }

    private fun capabilityOrNull(
        info: MediaCodecInfo,
        requestedMime: String
    ): VideoDecoderCapability? = runCatching {
        val mime = info.supportedTypes.firstOrNull {
            it.equals(requestedMime, ignoreCase = true)
        } ?: return null
        val video = info.getCapabilitiesForType(mime).videoCapabilities ?: return null
        VideoDecoderCapability(
            codecName = info.name,
            mimeType = mime,
            isHardwareAccelerated = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated else false,
            isSoftwareOnly = if (Build.VERSION.SDK_INT >= 29) info.isSoftwareOnly else false,
            isVendor = if (Build.VERSION.SDK_INT >= 29) info.isVendor else false,
            widthAlignment = video.widthAlignment.coerceAtLeast(1),
            heightAlignment = video.heightAlignment.coerceAtLeast(1),
            widthRange = video.supportedWidths,
            heightRange = video.supportedHeights,
            maxSupportedFrameRate = video.supportedFrameRates.upper.toDouble()
        )
    }.getOrNull()
}
