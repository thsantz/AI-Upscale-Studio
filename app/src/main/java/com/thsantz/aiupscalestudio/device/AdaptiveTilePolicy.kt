package com.thsantz.aiupscalestudio.device

/**
 * Chooses a source tile size from free RAM and current thermal headroom.
 *
 * Thresholds are intentionally expressed in GiB and leave room for the ONNX
 * session plus Android bitmap/tensor allocations. In particular, devices with
 * roughly 1.7 GiB free after model load can use 96px tiles instead of falling
 * all the way back to 64px because they are a few MiB below 2 GiB.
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
            availableRamBytes < 1536L * MIB -> minimumTileEdge
            availableRamBytes < 1792L * MIB -> minOf(96, recommendedTileEdge)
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

    private const val MIB = 1024L * 1024L
}
