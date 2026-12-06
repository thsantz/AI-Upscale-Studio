package com.thsantz.aiupscalestudio.device

/**
 * Smooths thermal status changes between tiles. Hotter states take effect immediately;
 * recovery requires two consecutive cooler samples to avoid oscillating throughput.
 */
class ThermalPacingController(initialLevel: ThermalLevel = ThermalLevel.UNKNOWN) {
    var effectiveLevel: ThermalLevel = initialLevel
        private set

    private var coolerSamples = 0

    fun observe(sample: ThermalLevel): ThermalLevel {
        if (sample == ThermalLevel.UNKNOWN) return effectiveLevel
        if (effectiveLevel == ThermalLevel.UNKNOWN) {
            effectiveLevel = sample
            coolerSamples = 0
            return effectiveLevel
        }

        val sampleRank = sample.rank()
        val currentRank = effectiveLevel.rank()
        when {
            sampleRank > currentRank -> {
                effectiveLevel = sample
                coolerSamples = 0
            }
            sampleRank < currentRank -> {
                coolerSamples++
                if (coolerSamples >= RECOVERY_SAMPLES) {
                    effectiveLevel = sample
                    coolerSamples = 0
                }
            }
            else -> coolerSamples = 0
        }
        return effectiveLevel
    }

    fun delayBeforeNextTileMs(): Long = when (effectiveLevel) {
        ThermalLevel.MODERATE -> 180L
        ThermalLevel.SEVERE -> 650L
        ThermalLevel.CRITICAL -> 1_200L
        ThermalLevel.EMERGENCY, ThermalLevel.SHUTDOWN -> 2_000L
        ThermalLevel.NORMAL, ThermalLevel.LIGHT, ThermalLevel.UNKNOWN -> 0L
    }

    private fun ThermalLevel.rank(): Int = when (this) {
        ThermalLevel.NORMAL, ThermalLevel.LIGHT -> 0
        ThermalLevel.MODERATE -> 1
        ThermalLevel.SEVERE -> 2
        ThermalLevel.CRITICAL -> 3
        ThermalLevel.EMERGENCY -> 4
        ThermalLevel.SHUTDOWN -> 5
        ThermalLevel.UNKNOWN -> -1
    }

    companion object {
        private const val RECOVERY_SAMPLES = 2
    }
}
