package com.thsantz.aiupscalestudio.device

data class ProcessingRecommendation(
    val profileName: String,
    val maxRecommendedScale: Int,
    val preferredTileEdge: Int,
    val allowHighMemoryModels: Boolean,
    val notes: List<String>
)

object ProcessingAdvisor {
    fun recommend(device: DeviceProfile): ProcessingRecommendation {
        val notes = mutableListOf<String>()
        val availableRamGiB = device.availableRamGiB
        val lowRam = device.isLowRamDevice || device.ramGiB < 4.0

        return when {
            lowRam || availableRamGiB < 1.0 -> {
                notes += "Use compact models and small tiles; avoid simultaneous jobs."
                notes += "Prefer CPU fallback unless a tested accelerator is available."
                ProcessingRecommendation("Economy", 2, 128, false, notes)
            }
            device.ramGiB < 8.0 || availableRamGiB < 2.5 -> {
                notes += "Use tiled processing and one active inference session."
                ProcessingRecommendation("Balanced", 4, 192, false, notes)
            }
            else -> {
                notes += "Larger models may be tested; monitor thermal and memory pressure."
                ProcessingRecommendation("Quality", 4, 256, true, notes)
            }
        }
    }
}
