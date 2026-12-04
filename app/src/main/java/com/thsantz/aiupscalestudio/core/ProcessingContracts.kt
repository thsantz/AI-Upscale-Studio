package com.thsantz.aiupscalestudio.core

enum class MediaKind { PHOTO, VIDEO }
enum class QualityPreset { SMART_QUALITY, ULTRA_QUALITY, MANUAL }
enum class AccelerationPreference { AUTOMATIC, GPU_PREFERRED, CPU_ONLY }

data class ProcessingRequest(
    val inputUri: String,
    val outputUri: String?,
    val mediaKind: MediaKind,
    val scale: Int,
    val qualityPreset: QualityPreset,
    val acceleration: AccelerationPreference = AccelerationPreference.AUTOMATIC,
    val modelId: String? = null
) {
    init {
        require(inputUri.isNotBlank()) { "Input URI must not be blank." }
        require(scale in setOf(2, 4, 8)) { "Scale must be 2x, 4x or 8x." }
    }
}

sealed interface ProcessingState {
    data object Queued : ProcessingState
    data class Preparing(val message: String) : ProcessingState
    data class Running(val progressPercent: Int, val message: String) : ProcessingState {
        init { require(progressPercent in 0..100) }
    }
    data object Completed : ProcessingState
    data class Failed(val reason: String, val recoverable: Boolean) : ProcessingState
    data object Cancelled : ProcessingState
}

data class EngineCapabilities(
    val supportedScales: Set<Int>,
    val supportsTiling: Boolean,
    val supportedAccelerators: Set<AccelerationPreference>
)

interface AiProcessingEngine {
    val id: String
    suspend fun capabilities(): EngineCapabilities
    suspend fun process(
        request: ProcessingRequest,
        onProgress: (ProcessingState.Running) -> Unit
    ): ProcessingState
}

interface ModelCatalog {
    suspend fun availableModels(mediaKind: MediaKind): List<ModelDescriptor>
}

data class ModelDescriptor(
    val id: String,
    val displayName: String,
    val version: String,
    val mediaKinds: Set<MediaKind>,
    val scaleFactors: Set<Int>,
    val downloadSizeBytes: Long,
    val licenseName: String,
    val requiresNetworkDownload: Boolean = true
)
