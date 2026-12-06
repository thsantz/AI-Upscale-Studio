package com.thsantz.aiupscalestudio.device

import android.os.Build
import com.thsantz.aiupscalestudio.core.AccelerationPreference

/**
 * Selects an accelerator only for known Qualcomm Snapdragon 8 Gen 2 Galaxy S23
 * hardware. NNAPI is the Android bridge to the vendor driver; it may dispatch
 * supported graph partitions to Qualcomm's GPU/NPU. It is not a guarantee that
 * every model node runs on the accelerator.
 */
object DeviceAccelerationPolicy {
    fun photoPreference(
        manufacturer: String,
        model: String,
        socModel: String,
        sdkInt: Int
    ): AccelerationPreference {
        if (sdkInt < Build.VERSION_CODES.O_MR1) return AccelerationPreference.AUTOMATIC
        val normalizedManufacturer = manufacturer.trim().lowercase()
        val normalizedModel = model.trim().uppercase()
        val normalizedSoc = socModel.trim().uppercase()
        val knownSnapdragon8Gen2 =
            normalizedSoc.contains("SM8550") ||
            normalizedSoc.contains("SNAPDRAGON 8 GEN 2") ||
            (normalizedManufacturer == "samsung" && normalizedModel.startsWith("SM-S911"))
        return if (knownSnapdragon8Gen2) {
            AccelerationPreference.GPU_PREFERRED
        } else {
            AccelerationPreference.AUTOMATIC
        }
    }

    fun currentPhotoPreference(): AccelerationPreference = photoPreference(
        manufacturer = Build.MANUFACTURER.orEmpty(),
        model = Build.MODEL.orEmpty(),
        socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else "",
        sdkInt = Build.VERSION.SDK_INT
    )
}
