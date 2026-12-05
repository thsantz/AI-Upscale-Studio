package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.diagnostics.OperationLogBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationLogBufferTest {
    @Test
    fun keepsStackTraceNewlinesInsideSingleEvent() {
        val stackTrace = "worker failed\\n at process(Tile.kt:42)\\n at run(Worker.kt:18)"
        val stored = OperationLogBuffer.append("", stackTrace, maxEvents = 10, maxChars = 500)

        assertEquals(stackTrace, stored)
        assertTrue(stored.contains("Tile.kt:42"))
        assertTrue(stored.contains("Worker.kt:18"))
    }

    @Test
    fun removesOldestWholeEventsWhenEventLimitIsReached() {
        var stored = ""
        stored = OperationLogBuffer.append(stored, "first\\nstack", 2, 500)
        stored = OperationLogBuffer.append(stored, "second\\nstack", 2, 500)
        stored = OperationLogBuffer.append(stored, "third\\nstack", 2, 500)

        assertTrue(!stored.contains("first"))
        assertTrue(stored.contains("second\\nstack"))
        assertTrue(stored.contains("third\\nstack"))
    }

    @Test
    fun trimsOldestEventsToRespectCharacterLimit() {
        var stored = OperationLogBuffer.append("", "old-event", 10, 24)
        stored = OperationLogBuffer.append(stored, "middle-event", 10, 24)
        stored = OperationLogBuffer.append(stored, "new-event", 10, 24)

        assertTrue(stored.length <= 24)
        assertTrue(stored.contains("new-event"))
        assertTrue(!stored.contains("old-event"))
    }

    @Test
    fun keepsTailOfSingleOversizedEventWithinLimit() {
        val stored = OperationLogBuffer.append("", "0123456789ABCDEFGHIJ", 10, 8)
        assertEquals("CDEFGHIJ", stored)
    }
}