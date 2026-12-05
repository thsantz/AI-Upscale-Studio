package com.thsantz.aiupscalestudio.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class OutputStoragePolicyTest {
    @Test
    fun requiresOutputSizePlusSafetyReserve() {
        val outputBytes = 500L * 1024L * 1024L
        val reserve = 64L * 1024L * 1024L
        assertEquals(outputBytes + reserve, OutputStoragePolicy.requiredAvailableBytes(outputBytes, reserve))
        assertTrue(OutputStoragePolicy.hasCapacity(outputBytes + reserve, outputBytes, reserve))
        assertFalse(OutputStoragePolicy.hasCapacity(outputBytes + reserve - 1L, outputBytes, reserve))
    }

    @Test
    fun rejectsInvalidAndOverflowingSizes() {
        assertThrows(IllegalArgumentException::class.java) { OutputStoragePolicy.requiredAvailableBytes(0L) }
        assertThrows(IllegalArgumentException::class.java) { OutputStoragePolicy.requiredAvailableBytes(1L, -1L) }
        assertThrows(ArithmeticException::class.java) { OutputStoragePolicy.requiredAvailableBytes(Long.MAX_VALUE, 1L) }
    }

    @Test
    fun zeroReserveAllowsExactOutputCapacity() {
        assertTrue(OutputStoragePolicy.hasCapacity(1024L, 1024L, 0L))
        assertFalse(OutputStoragePolicy.hasCapacity(1023L, 1024L, 0L))
    }
}
