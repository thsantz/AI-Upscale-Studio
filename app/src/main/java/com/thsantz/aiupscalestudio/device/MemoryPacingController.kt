package com.thsantz.aiupscalestudio.device

/** Applies bounded pacing when system-wide available RAM falls during a long upscale. */
class MemoryPacingController(
    initialAvailableBytes: Long,
    private val moderateThresholdBytes: Long = 1536L * MIB,
    private val severeThresholdBytes: Long = 768L * MIB,
    private val criticalThresholdBytes: Long = 384L * MIB
) {
    enum class Pressure { NORMAL, MODERATE, SEVERE, CRITICAL }

    var pressure: Pressure = classify(initialAvailableBytes, false)
        private set
    private var coolerSamples = 0

    init {
        require(criticalThresholdBytes > 0)
        require(severeThresholdBytes > criticalThresholdBytes)
        require(moderateThresholdBytes > severeThresholdBytes)
    }

    fun observe(availableBytes: Long, lowMemory: Boolean = false): Pressure {
        val sample = classify(availableBytes, lowMemory)
        val sampleRank = sample.ordinal
        val currentRank = pressure.ordinal
        when {
            sampleRank > currentRank -> {
                pressure = sample
                coolerSamples = 0
            }
            sampleRank < currentRank -> {
                coolerSamples++
                if (coolerSamples >= RECOVERY_SAMPLES) {
                    pressure = sample
                    coolerSamples = 0
                }
            }
            else -> coolerSamples = 0
        }
        return pressure
    }

    fun delayBeforeNextTileMs(): Long = when (pressure) {
        Pressure.NORMAL -> 0L
        Pressure.MODERATE -> 150L
        Pressure.SEVERE -> 500L
        Pressure.CRITICAL -> 1_000L
    }

    private fun classify(availableBytes: Long, lowMemory: Boolean): Pressure = when {
        lowMemory || availableBytes < criticalThresholdBytes -> Pressure.CRITICAL
        availableBytes < severeThresholdBytes -> Pressure.SEVERE
        availableBytes < moderateThresholdBytes -> Pressure.MODERATE
        else -> Pressure.NORMAL
    }

    companion object {
        private const val MIB = 1024L * 1024L
        private const val RECOVERY_SAMPLES = 2
    }
}
