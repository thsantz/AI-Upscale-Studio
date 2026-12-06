package com.thsantz.aiupscalestudio.media

import android.graphics.Bitmap
import android.graphics.PointF
import android.media.FaceDetector
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Conservative portrait-preservation pass.
 *
 * This does not invent facial detail or perform beautification. It gently mixes a
 * high-quality resize of the oriented source into the AI result inside detected
 * face regions, reducing the synthetic/smoothed look that can appear after SR.
 *
 * The caller owns both input bitmaps. The returned bitmap is [aiUpscaled] itself.
 * Run this only after the tiled AI result has been assembled, never independently
 * per tile (that would create face-mask seams).
 */
object PortraitPreserveProcessor {
    data class Result(
        val detectedFaces: Int,
        val appliedFaces: Int,
        val blendStrength: Float,
        val skippedReason: String? = null
    )

    data class FaceRegion(
        val centerX: Float,
        val centerY: Float,
        val radiusX: Float,
        val radiusY: Float
    )

    /**
     * Maps legacy Android FaceDetector geometry back to the original image space.
     * FaceDetector is intentionally used as a lightweight on-device locator only;
     * no identity recognition or face templates are created or stored.
     */
    fun detectFaceRegions(orientedSource: Bitmap, maxFaces: Int = 8): List<FaceRegion> {
        require(maxFaces in 1..32)
        if (orientedSource.isRecycled || orientedSource.width < 64 || orientedSource.height < 64) {
            return emptyList()
        }

        val maxDimension = max(orientedSource.width, orientedSource.height)
        val detectionScale = min(1f, 1024f / maxDimension)
        // Android FaceDetector requires an even bitmap width.
        val detectionWidth = max(2, (orientedSource.width * detectionScale).toInt().let { it - (it % 2) })
        val detectionHeight = max(1, (orientedSource.height * detectionScale).toInt())
        val scaledDetection = Bitmap.createScaledBitmap(
            orientedSource, detectionWidth, detectionHeight, true
        )
        val detectionBitmap = try {
            scaledDetection.copy(Bitmap.Config.RGB_565, false)
                ?: throw IllegalStateException("Não foi possível preparar a imagem para detecção facial.")
        } finally {
            if (scaledDetection !== orientedSource && !scaledDetection.isRecycled) {
                scaledDetection.recycle()
            }
        }

        return try {
            val detector = FaceDetector(detectionWidth, detectionHeight, maxFaces)
            val faces = arrayOfNulls<FaceDetector.Face>(maxFaces)
            val count = detector.findFaces(detectionBitmap, faces)
            val scaleBackX = orientedSource.width.toFloat() / detectionWidth
            val scaleBackY = orientedSource.height.toFloat() / detectionHeight
            buildList {
                for (index in 0 until count) {
                    val face = faces[index] ?: continue
                    if (face.confidence() < MIN_CONFIDENCE) continue
                    val eyesDistance = face.eyesDistance()
                    if (!eyesDistance.isFinite() || eyesDistance < MIN_EYES_DISTANCE) continue
                    val midpoint = PointF()
                    face.getMidPoint(midpoint)
                    val eyeDistanceX = eyesDistance * scaleBackX
                    val eyeDistanceY = eyesDistance * scaleBackY
                    val centerX = midpoint.x * scaleBackX
                    val centerY = (midpoint.y + eyesDistance * 0.72f) * scaleBackY
                    val radiusX = eyeDistanceX * 1.02f
                    val radiusY = eyeDistanceY * 1.28f
                    if (radiusX > 0f && radiusY > 0f) {
                        add(FaceRegion(centerX, centerY, radiusX, radiusY))
                    }
                }
            }
        } finally {
            detectionBitmap.recycle()
        }
    }

    /**
     * Applies a low-strength source-detail preservation blend inside feathered face
     * ellipses. The source must already have the same orientation as the AI result.
     * If detection fails, the AI result is returned unchanged.
     */
    fun apply(
        orientedSource: Bitmap,
        aiUpscaled: Bitmap,
        blendStrength: Float = DEFAULT_BLEND_STRENGTH
    ): Result {
        require(blendStrength in 0f..MAX_BLEND_STRENGTH)
        require(!orientedSource.isRecycled && !aiUpscaled.isRecycled)
        require(aiUpscaled.width >= orientedSource.width && aiUpscaled.height >= orientedSource.height)

        if (blendStrength == 0f) {
            return Result(0, 0, blendStrength, "blend disabled")
        }

        val regions = detectFaceRegions(orientedSource)
        if (regions.isEmpty()) {
            return Result(0, 0, blendStrength, "no confident faces detected")
        }

        val scaleX = aiUpscaled.width.toFloat() / orientedSource.width
        val scaleY = aiUpscaled.height.toFloat() / orientedSource.height
        var applied = 0

        for (region in regions) {
            val left = floor((region.centerX - region.radiusX) * scaleX).toInt().coerceAtLeast(0)
            val top = floor((region.centerY - region.radiusY) * scaleY).toInt().coerceAtLeast(0)
            val right = ceil((region.centerX + region.radiusX) * scaleX).toInt().coerceAtMost(aiUpscaled.width)
            val bottom = ceil((region.centerY + region.radiusY) * scaleY).toInt().coerceAtMost(aiUpscaled.height)
            val width = right - left
            val height = bottom - top
            if (width < 2 || height < 2) continue

            val sourceLeft = (left / scaleX).toInt().coerceIn(0, orientedSource.width - 1)
            val sourceTop = (top / scaleY).toInt().coerceIn(0, orientedSource.height - 1)
            val sourceRight = ceil(right / scaleX).toInt().coerceIn(sourceLeft + 1, orientedSource.width)
            val sourceBottom = ceil(bottom / scaleY).toInt().coerceIn(sourceTop + 1, orientedSource.height)
            val sourceCrop = Bitmap.createBitmap(
                orientedSource, sourceLeft, sourceTop,
                sourceRight - sourceLeft, sourceBottom - sourceTop
            )
            val resizedSource = Bitmap.createScaledBitmap(sourceCrop, width, height, true)
            if (resizedSource !== sourceCrop) sourceCrop.recycle()

            try {
                // Process one scanline at a time. This keeps temporary pixel arrays
                // proportional to face width rather than face-area (important on large photos).
                val aiRow = IntArray(width)
                val sourceRow = IntArray(width)
                val centerX = region.centerX * scaleX - left
                val centerY = region.centerY * scaleY - top
                val radiusX = max(1f, region.radiusX * scaleX)
                val radiusY = max(1f, region.radiusY * scaleY)
                for (y in 0 until height) {
                    resizedSource.getPixels(sourceRow, 0, width, 0, y, width, 1)
                    aiUpscaled.getPixels(aiRow, 0, width, left, top + y, width, 1)
                    val normalizedY = (y - centerY) / radiusY
                    for (x in 0 until width) {
                        val normalizedX = (x - centerX) / radiusX
                        val distance = sqrt(normalizedX * normalizedX + normalizedY * normalizedY)
                        if (distance >= 1f) continue
                        // Feather the oval boundary to avoid visible mask edges.
                        val amount = featheredBlendAmount(distance, blendStrength)
                        if (amount <= 0f) continue
                        aiRow[x] = blend(aiRow[x], sourceRow[x], amount)
                    }
                    aiUpscaled.setPixels(aiRow, 0, width, left, top + y, width, 1)
                }
                applied++
            } finally {
                resizedSource.recycle()
            }
        }

        return Result(regions.size, applied, blendStrength,
            if (applied == 0) "face regions were outside output bounds" else null)
    }

    /**
     * Pure mask function, exposed for deterministic unit tests.
     * Returns zero outside the face oval and never exceeds the requested strength.
     */
    internal fun featheredBlendAmount(distanceFromCenter: Float, strength: Float): Float {
        require(strength in 0f..MAX_BLEND_STRENGTH)
        if (!distanceFromCenter.isFinite() || distanceFromCenter >= 1f) return 0f
        val feather = ((1f - distanceFromCenter) / FEATHER_WIDTH).coerceIn(0f, 1f)
        val smoothFeather = feather * feather * (3f - 2f * feather)
        return strength * smoothFeather
    }

    private fun blend(ai: Int, source: Int, amount: Float): Int {
        fun channel(shift: Int): Int {
            val a = (ai ushr shift) and 0xFF
            val b = (source ushr shift) and 0xFF
            return (a + (b - a) * amount).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    const val DEFAULT_BLEND_STRENGTH = 0.12f
    const val MAX_BLEND_STRENGTH = 0.20f
    private const val MIN_CONFIDENCE = 0.35f
    private const val MIN_EYES_DISTANCE = 8f
    private const val FEATHER_WIDTH = 0.22f
}
