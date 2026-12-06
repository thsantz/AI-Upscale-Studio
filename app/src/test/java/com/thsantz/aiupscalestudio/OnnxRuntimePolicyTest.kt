package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.ai.OnnxExecutionBackend
import com.thsantz.aiupscalestudio.ai.OnnxRuntimePolicy
import com.thsantz.aiupscalestudio.core.AccelerationPreference
import org.junit.Assert.assertEquals
import org.junit.Test

class OnnxRuntimePolicyTest {
    @Test
    fun automaticUsesXnnpackWithBoundedThreadCount() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.AUTOMATIC,
            availableProcessors = 12,
            sdkInt = 35
        )
        assertEquals(OnnxExecutionBackend.XNNPACK, policy.preferredBackend)
        assertEquals(4, policy.intraOpThreads)
    }

    @Test
    fun limitsThreadsWhenAvailableMemoryIsLow() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.AUTOMATIC,
            availableProcessors = 8,
            sdkInt = 35,
            availableMemoryBytes = 1024L * 1024L * 1024L
        )
        assertEquals(1, policy.intraOpThreads)
    }

    @Test
    fun usesTwoThreadsWithModerateMemoryBudget() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.AUTOMATIC,
            availableProcessors = 8,
            sdkInt = 35,
            availableMemoryBytes = 2L * 1024L * 1024L * 1024L
        )
        assertEquals(2, policy.intraOpThreads)
    }

    @Test
    fun allowsFourThreadsWhenMemoryIsPlentiful() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.AUTOMATIC,
            availableProcessors = 8,
            sdkInt = 35,
            availableMemoryBytes = 4L * 1024L * 1024L * 1024L
        )
        assertEquals(4, policy.intraOpThreads)
    }

    @Test
    fun memoryThresholdAtOneAndHalfGibAllowsTwoThreads() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.AUTOMATIC,
            availableProcessors = 8,
            sdkInt = 35,
            availableMemoryBytes = 1536L * 1024L * 1024L
        )
        assertEquals(2, policy.intraOpThreads)
    }

    @Test
    fun memoryThresholdAtThreeGibAllowsFourThreads() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.AUTOMATIC,
            availableProcessors = 8,
            sdkInt = 35,
            availableMemoryBytes = 3L * 1024L * 1024L * 1024L
        )
        assertEquals(4, policy.intraOpThreads)
    }

    @Test
    fun cpuOnlyAlsoRespectsLowMemoryThreadLimit() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.CPU_ONLY,
            availableProcessors = 8,
            sdkInt = 35,
            availableMemoryBytes = 512L * 1024L * 1024L
        )
        assertEquals(OnnxExecutionBackend.CPU, policy.preferredBackend)
        assertEquals(1, policy.intraOpThreads)
    }

    @Test
    fun cpuOnlyNeverRequestsAccelerator() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.CPU_ONLY,
            availableProcessors = 2,
            sdkInt = 35
        )
        assertEquals(OnnxExecutionBackend.CPU, policy.preferredBackend)
        assertEquals(2, policy.intraOpThreads)
    }

    @Test
    fun nnapiIsNotRequestedBelowAndroid81() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.GPU_PREFERRED,
            availableProcessors = 0,
            sdkInt = 26
        )
        assertEquals(OnnxExecutionBackend.CPU, policy.preferredBackend)
        assertEquals(1, policy.intraOpThreads)
    }

    @Test
    fun gpuPreferenceUsesNnapiOnSupportedAndroid() {
        val policy = OnnxRuntimePolicy.forDevice(
            AccelerationPreference.GPU_PREFERRED,
            availableProcessors = 8,
            sdkInt = 35
        )
        assertEquals(OnnxExecutionBackend.NNAPI, policy.preferredBackend)
        assertEquals(4, policy.intraOpThreads)
    }
}
