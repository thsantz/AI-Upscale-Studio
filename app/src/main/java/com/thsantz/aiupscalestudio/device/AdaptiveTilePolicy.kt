package com.thsantz.aiupscalestudio.device

/**
 * Chooses a conservative source tile size from free RAM and current thermal headroom.
 *
 * The model's published tile edge remains a hard upper bound. Thermal limits are
 * deliberately conservative: Android reports device-wide pressure, not model speed.
 */
object AdaptiveTilePolicy {
    fun choose(
        availableRamBytes: Long,
        recommendedTileEdge: Int,
        minimumTileEdge: Int = 64,
        thermalLevel: ThermalLevel = ThermalLevel.NORMAL
    ): Int {
        require(recommendedTileEdge >= minimumTileEdge) {
            "O tile recomendado pelo modelo é menor que o mínimo suportado."
        }
        require(minimumTileEdge >= 64) { "O tile mínimo deve ser pelo menos 64px." }

        val memoryBasedEdge = when {
            availableRamBytes < 2L * GIB -> minimumTileEdge
            availableRamBytes < 3L * GIB -> minOf(96, recommendedTileEdge)
            else -> recommendedTileEdge
        }
        val thermalLimitedEdge = when (thermalLevel) {
            ThermalLevel.NORMAL, ThermalLevel.LIGHT -> recommendedTileEdge
            ThermalLevel.MODERATE -> minOf(96, recommendedTileEdge)
            ThermalLevel.SEVERE, ThermalLevel.CRITICAL,
            ThermalLevel.EMERGENCY, ThermalLevel.SHUTDOWN -> minimumTileEdge
            ThermalLevel.UNKNOWN -> minOf(96, recommendedTileEdge)
        }
        return minOf(memoryBasedEdge, thermalLimitedEdge)
            .coerceIn(minimumTileEdge, recommendedTileEdge)
    }

    private const val GIB = 1024L * 1024L * 1024L
}
