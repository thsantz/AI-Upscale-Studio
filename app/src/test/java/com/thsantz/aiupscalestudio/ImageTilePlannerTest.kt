package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.media.ImageTilePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ImageTilePlannerTest {
    @Test
    fun plansTilesWithinRequestedMaximumEdge() {
        val tiles = ImageTilePlanner.plan(
            imageWidth = 500,
            imageHeight = 300,
            tileEdge = 256,
            overlap = 16
        )
        assertTrue(tiles.isNotEmpty())
        assertTrue(tiles.all { it.width <= 256 && it.height <= 256 })
        assertEquals(0, tiles.first().sourceLeft)
        assertEquals(0, tiles.first().sourceTop)
        assertEquals(500, tiles.maxOf { it.sourceRight })
        assertEquals(300, tiles.maxOf { it.sourceBottom })
    }

    @Test
    fun singleSmallImageProducesOneTile() {
        val tiles = ImageTilePlanner.plan(120, 80, 256, 16)
        assertEquals(1, tiles.size)
        assertEquals(120, tiles.single().width)
        assertEquals(80, tiles.single().height)
        assertEquals(0, tiles.single().cropLeft)
        assertEquals(0, tiles.single().cropRight)
    }

    @Test
    fun rejectsInvalidOverlap() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageTilePlanner.plan(1000, 1000, 256, 128)
        }
    }
}
