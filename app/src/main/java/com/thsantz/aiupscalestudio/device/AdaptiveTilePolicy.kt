package com.thsantz.aiupscalestudio.device

/**
 * Chooses a conservative source tile size from current free RAM.
 *
 * The model's published tile edge is a hard upper bound. Larger-than-recommended
 * tiles are never selected automatically because model-specific memory behavior
 * has not been benchmarked on every Android GPU/CPU backend.
 */
object AdaptiveTilePolicy {
    fun choose(
        availableRamBytes: Long,
        recommendedTileEdge: Int,
        minimumTileEdge: Int = 64
    ): Int {
        require(recommendedTileEdge >= minimumTileEdge) {
            "O tile recomendado pelo modelo é menor que o mínimo suportado."
        }
        require(minimumTileEdge >= 64) { "O tile mínimo deve ser pelo menos 64px." }

        val conservativeEdge = when {
            availableRamBytes < 2L * GIB -> minimumTileEdge
            availableRamBytes < 3L * GIB -> minOf(96, recommendedTileEdge)
            else -> recommendedTileEdge
        }
        return conservativeEdge.coerceIn(minimumTileEdge, recommendedTileEdge)
    }

    private const val GIB = 1024L * 1024L * 1024L
}
