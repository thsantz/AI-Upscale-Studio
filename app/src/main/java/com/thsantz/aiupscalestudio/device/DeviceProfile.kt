package com.thsantz.aiupscalestudio.device

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs

data class DeviceProfile(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val supportedAbis: List<String>,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val isLowRamDevice: Boolean,
    val availableStorageBytes: Long,
    val totalStorageBytes: Long,
    val hasVulkanFeature: Boolean,
    val socManufacturer: String = "",
    val socModel: String = ""
) {
    val ramGiB: Double get() = totalRamBytes / GIB
    val availableRamGiB: Double get() = availableRamBytes / GIB
    val availableStorageGiB: Double get() = availableStorageBytes / GIB

    companion object {
        private const val GIB = 1024.0 * 1024.0 * 1024.0
    }
}

object DeviceProfileInspector {
    fun inspect(context: Context): DeviceProfile {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
        val storage = StatFs(Environment.getDataDirectory().absolutePath)
        val packageManager = context.packageManager
        val hasVulkan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
        } else false

        return DeviceProfile(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            totalRamBytes = memoryInfo.totalMem,
            availableRamBytes = memoryInfo.availMem,
            isLowRamDevice = activityManager.isLowRamDevice,
            availableStorageBytes = storage.availableBytes,
            totalStorageBytes = storage.totalBytes,
            hasVulkanFeature = hasVulkan,
            socManufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER.orEmpty() else "",
            socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else ""
        )
    }
}
