package com.thsantz.aiupscalestudio.device

import com.thsantz.aiupscalestudio.core.AccelerationPreference
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceAccelerationPolicyTest {
    @Test fun galaxyS23SnapdragonUsesNnapiPreference() {
        assertEquals(
            AccelerationPreference.GPU_PREFERRED,
            DeviceAccelerationPolicy.photoPreference("samsung", "SM-S911B", "SM8550", 35)
        )
    }

    @Test fun snapdragonEightGenTwoNameIsRecognized() {
        assertEquals(
            AccelerationPreference.GPU_PREFERRED,
            DeviceAccelerationPolicy.photoPreference("Qualcomm", "Reference Device", "Snapdragon 8 Gen 2", 35)
        )
    }

    @Test fun unknownChipKeepsAutomaticBackend() {
        assertEquals(
            AccelerationPreference.AUTOMATIC,
            DeviceAccelerationPolicy.photoPreference("samsung", "SM-A546B", "S5E8845", 35)
        )
    }

    @Test fun unsupportedAndroidVersionKeepsAutomaticBackend() {
        assertEquals(
            AccelerationPreference.AUTOMATIC,
            DeviceAccelerationPolicy.photoPreference("samsung", "SM-S911B", "SM8550", 26)
        )
    }
}
