package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.media.TileCheckpointStore
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TileCheckpointStoreTest {
    private fun identity(source: String = "content-v1") = TileCheckpointStore.Identity(
        sourceFingerprint = source,
        modelSha256 = "a".repeat(64),
        scale = 4,
        imageWidth = 1920,
        imageHeight = 1080,
        tileEdge = 128,
        overlap = 16
    )

    @Test
    fun persistsCompletedTilesAcrossStoreInstances() {
        val directory = Files.createTempDirectory("tile-checkpoint-test").toFile()
        try {
            val first = TileCheckpointStore(directory, identity(), 10)
            assertEquals(1, first.markCompleted(0, 0x1234L))
            assertEquals(2, first.markCompleted(7, 0x5678L))
            assertEquals(2, TileCheckpointStore(directory, identity(), 10).load())
            val restored = TileCheckpointStore(directory, identity(), 10)
            restored.load()
            assertTrue(restored.isCompleted(0))
            assertTrue(restored.isCompleted(7))
            assertTrue(restored.checksum(0) == 0x1234L)
            assertTrue(restored.checksum(7) == 0x5678L)
            assertFalse(restored.isCompleted(1))
            assertEquals(setOf(0, 7), restored.completedIndices())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun sourceIdentityPreventsReusingAnotherImagesCheckpoint() {
        val directory = Files.createTempDirectory("tile-checkpoint-identity").toFile()
        try {
            TileCheckpointStore(directory, identity("photo-A"), 4).markCompleted(0, 99L)
            val other = TileCheckpointStore(directory, identity("photo-B"), 4)
            assertEquals(0, other.load())
            assertEquals(0, other.completedCount())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun repeatedCompletionIsIdempotentAndClearRemovesJournal() {
        val directory = Files.createTempDirectory("tile-checkpoint-clear").toFile()
        try {
            val store = TileCheckpointStore(directory, identity(), 3)
            assertEquals(1, store.markCompleted(2, 55L))
            assertEquals(1, store.markCompleted(2, 55L))
            assertTrue(store.clear())
            assertEquals(emptySet<Int>(), store.completedIndices())
            assertEquals(0, TileCheckpointStore(directory, identity(), 3).load())
        } finally {
            directory.deleteRecursively()
        }
    }

    
    @Test
    fun invalidatingCorruptTilePreservesOtherCompletedTiles() {
        val directory = Files.createTempDirectory("tile-checkpoint-corruption").toFile()
        try {
            val store = TileCheckpointStore(directory, identity(), 4)
            store.markCompleted(0, 111L)
            store.markCompleted(1, 222L)
            assertTrue(store.invalidate(1))
            val restored = TileCheckpointStore(directory, identity(), 4)
            assertEquals(1, restored.load())
            assertTrue(restored.isCompleted(0))
            assertFalse(restored.isCompleted(1))
            assertTrue(restored.checksum(0) == 111L)
            assertTrue(restored.checksum(1) == null)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun invalidIdentityIsRejected() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            TileCheckpointStore.Identity("source", "bad-hash", 4, 10, 10, 64, 8)
        }
    }
}
