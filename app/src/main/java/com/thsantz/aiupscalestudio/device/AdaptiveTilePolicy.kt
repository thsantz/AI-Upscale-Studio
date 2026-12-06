package com.thsantz.aiupscalestudio.device

/**
 * Chooses a source tile size from free RAM and current thermal headroom.
 *
 * The model's published tile edge remains a hard upper bound. Keep the full
 * recommended tile available on devices with a healthy post-model memory reserve:
 * very small tiles multiply ONNX invocation overhead without reducing total pixels.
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
            ThermalLevel.MODERATE, ThermalLevel.UNKNOWN -> minOf(96, recommendedTileEdge)
            ThermalLevel.SEVERE, ThermalLevel.CRITICAL,
            ThermalLevel.EMERGENCY, ThermalLevel.SHUTDOWN -> minimumTileEdge
        }
        return minOf(memoryBasedEdge, thermalLimitedEdge)
            .coerceIn(minimumTileEdge, recommendedTileEdge)
    }

    private const val MIB = 1024L * 1024L
}
