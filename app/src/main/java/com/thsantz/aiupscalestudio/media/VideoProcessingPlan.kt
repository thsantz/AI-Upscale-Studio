package com.thsantz.aiupscalestudio.media

/**
 * Validated, allocation-free description of a video upscale job.
 * Planning only: no frame decode, upscale, encode, or export is performed here.
 */
data class VideoProcessingPlan(
    val inputWidth: Int,
    val inputHeight: Int,
    val outputWidth: Int,
    val outputHeight: Int,
    val frameRate: Double,
    val outputBitrate: Int,
    val scale: Int,
    val estimatedDecodedFrameBytes: Long,
    val estimatedOutputFrameBytes: Long
) {
    val outputPixelCount: Long get() = outputWidth.toLong() * outputHeight.toLong()

    companion object {
        const val DEFAULT_MAX_OUTPUT_PIXELS = 33_177_600L // 7680 × 4320 (8K UHD)
        const val DEFAULT_MAX_FRAME_RATE = 60.0
        const val MIN_BITRATE = 500_000
        const val MAX_BITRATE = 100_000_000

        fun create(
            inspection: VideoInspection,
            scale: Int = 2,
            requestedFrameRate: Double? = null,
            requestedBitrate: Int? = null,
            maxOutputPixels: Long = DEFAULT_MAX_OUTPUT_PIXELS
        ): VideoProcessingPlan {
            require(inspection.isValid) { "O arquivo não contém metadados válidos de vídeo." }
            require(scale in setOf(2, 3, 4, 5)) { "Escala de vídeo deve ser 2x, 3x, 4x ou 5x." }
            require(maxOutputPixels > 0L) { "O limite de pixels precisa ser positivo." }

            val rotation = ((inspection.rotationDegrees % 360) + 360) % 360
            val swapsAxes = rotation == 90 || rotation == 270
            val inputWidth = if (swapsAxes) inspection.height else inspection.width
            val inputHeight = if (swapsAxes) inspection.width else inspection.height
            val outputWidth = Math.multiplyExact(inputWidth, scale)
            val outputHeight = Math.multiplyExact(inputHeight, scale)
            val outputPixels = Math.multiplyExact(outputWidth.toLong(), outputHeight.toLong())
            require(outputPixels <= maxOutputPixels) {
                "Saída solicitada excede o limite de $maxOutputPixels pixels. Reduza a escala ou a resolução."
            }

            val frameRate = (requestedFrameRate ?: inspection.frameRate?.toDouble() ?: 30.0)
                .coerceAtMost(DEFAULT_MAX_FRAME_RATE)
            require(frameRate in 1.0..DEFAULT_MAX_FRAME_RATE) {
                "A taxa de quadros deve estar entre 1 e 60 FPS."
            }

            val bitrate = requestedBitrate ?: inspection.bitrate
                ?.coerceIn(MIN_BITRATE.toLong(), MAX_BITRATE.toLong())?.toInt()
                ?: estimateBitrate(outputPixels, frameRate)
            require(bitrate in MIN_BITRATE..MAX_BITRATE) {
                "Bitrate de saída deve estar entre 500 kbps e 100 Mbps."
            }

            return VideoProcessingPlan(
                inputWidth = inputWidth,
                inputHeight = inputHeight,
                outputWidth = outputWidth,
                outputHeight = outputHeight,
                frameRate = frameRate,
                outputBitrate = bitrate,
                scale = scale,
                estimatedDecodedFrameBytes = Math.multiplyExact(
                    Math.multiplyExact(inputWidth.toLong(), inputHeight.toLong()), 4L
                ),
                estimatedOutputFrameBytes = Math.multiplyExact(outputPixels, 4L)
            )
        }

        private fun estimateBitrate(pixels: Long, frameRate: Double): Int {
            val estimate = (pixels.toDouble() * frameRate * 0.08).toLong()
            return estimate.coerceIn(MIN_BITRATE.toLong(), MAX_BITRATE.toLong()).toInt()
        }
    }
}
