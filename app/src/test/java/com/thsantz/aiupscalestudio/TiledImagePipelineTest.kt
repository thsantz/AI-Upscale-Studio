package com.thsantz.aiupscalestudio

import com.thsantz.aiupscalestudio.media.ImageRect
import com.thsantz.aiupscalestudio.media.TileCropper
import com.thsantz.aiupscalestudio.media.TileImageSink
import com.thsantz.aiupscalestudio.media.TileImageSource
import com.thsantz.aiupscalestudio.media.TileInference
import com.thsantz.aiupscalestudio.media.TileProgress
import com.thsantz.aiupscalestudio.media.TiledImagePipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test

class TiledImagePipelineTest {
    @Test
    fun processesTilesSequentiallyAndWritesScaledCoreRegions() = runBlocking {
        val readRects = mutableListOf<ImageRect>()
        val writes = mutableListOf<Triple<Int, Int, Int>>()
        val progress = mutableListOf<TileProgress>()
        val beforeTile = mutableListOf<Pair<Int, Int>>()
        var outputSize = 0 to 0
        var finished = false
        var aborted = false

        TiledImagePipeline.process(
            imageWidth = 500,
            imageHeight = 300,
            scale = 2,
            tileEdge = 256,
            overlap = 16,
            source = object : TileImageSource<Int> {
                override suspend fun read(rect: ImageRect): Int {
                    readRects += rect
                    return rect.width * rect.height
                }
            },
            inference = object : TileInference<Int> {
                override suspend fun upscale(tile: Int, scale: Int) = tile * scale
            },
            cropper = object : TileCropper<Int> {
                override fun crop(tile: Int, left: Int, top: Int, right: Int, bottom: Int): Int {
                    assertTrue(right > left)
                    assertTrue(bottom > top)
                    return tile
                }
            },
            sink = object : TileImageSink<Int> {
                override suspend fun begin(width: Int, height: Int) {
                    outputSize = width to height
                }
                override suspend fun writeCore(tile: Int, outputLeft: Int, outputTop: Int) {
                    writes += Triple(tile, outputLeft, outputTop)
                }
                override suspend fun finish() { finished = true }
                override suspend fun abort() { aborted = true }
            },
            onProgress = { progress += it },
            onBeforeTile = { completed, total -> beforeTile += completed to total }
        )

        assertEquals(1000 to 600, outputSize)
        assertEquals(readRects.size, writes.size)
        assertEquals(readRects.size, progress.size)
        assertEquals(readRects.size, beforeTile.size)
        assertEquals(0 to readRects.size, beforeTile.first())
        assertEquals((readRects.size - 1) to readRects.size, beforeTile.last())
        assertEquals(100, progress.last().percent)
        assertTrue(finished)
        assertTrue(!aborted)
        assertEquals(0, writes.first().second)
        assertEquals(0, writes.first().third)
    }

    @Test
    fun cancellationBeforeFirstTileAbortsOutputWithoutReadingSource() {
        var sourceReads = 0
        var aborted = false
        var finished = false
        val cancellation = CancellationException("cancel before tile")
        try {
            runBlocking {
                TiledImagePipeline.process(
                    imageWidth = 128,
                    imageHeight = 128,
                    scale = 2,
                    tileEdge = 256,
                    overlap = 16,
                    source = object : TileImageSource<Int> {
                        override suspend fun read(rect: ImageRect): Int {
                            sourceReads++
                            return 1
                        }
                    },
                    inference = object : TileInference<Int> {
                        override suspend fun upscale(tile: Int, scale: Int) = tile * scale
                    },
                    cropper = object : TileCropper<Int> {
                        override fun crop(tile: Int, left: Int, top: Int, right: Int, bottom: Int) = tile
                    },
                    sink = object : TileImageSink<Int> {
                        override suspend fun begin(width: Int, height: Int) = Unit
                        override suspend fun writeCore(tile: Int, outputLeft: Int, outputTop: Int) = Unit
                        override suspend fun finish() { finished = true }
                        override suspend fun abort() { aborted = true }
                    },
                    onBeforeTile = { _, _ -> throw cancellation }
                )
            }
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
        assertEquals(0, sourceReads)
        assertTrue(aborted)
        assertTrue(!finished)
    }

    @Test
    fun abortsOutputWhenInferenceFails() = runBlocking {
        var aborted = false
        var finished = false
        try {
            TiledImagePipeline.process(
                imageWidth = 128,
                imageHeight = 128,
                scale = 2,
                tileEdge = 256,
                overlap = 16,
                source = object : TileImageSource<Int> {
                    override suspend fun read(rect: ImageRect) = 1
                },
                inference = object : TileInference<Int> {
                    override suspend fun upscale(tile: Int, scale: Int): Int {
                        error("inference failed")
                    }
                },
                cropper = object : TileCropper<Int> {
                    override fun crop(tile: Int, left: Int, top: Int, right: Int, bottom: Int) = tile
                },
                sink = object : TileImageSink<Int> {
                    override suspend fun begin(width: Int, height: Int) = Unit
                    override suspend fun writeCore(tile: Int, outputLeft: Int, outputTop: Int) = Unit
                    override suspend fun finish() { finished = true }
                    override suspend fun abort() { aborted = true }
                }
            )
        } catch (expected: IllegalStateException) {
            assertEquals("inference failed", expected.message)
        }
        assertTrue(aborted)
        assertTrue(!finished)
    }
    @Test
    fun releasesEachDistinctTileObjectAfterWriting() = runBlocking {
        val released = mutableListOf<Any>()
        val shared = Any()
        TiledImagePipeline.process(
            imageWidth = 100,
            imageHeight = 100,
            scale = 2,
            tileEdge = 256,
            overlap = 16,
            source = object : TileImageSource<Any> {
                override suspend fun read(rect: ImageRect) = shared
            },
            inference = object : TileInference<Any> {
                override suspend fun upscale(tile: Any, scale: Int) = tile
            },
            cropper = object : TileCropper<Any> {
                override fun crop(tile: Any, left: Int, top: Int, right: Int, bottom: Int) = tile
            },
            sink = object : TileImageSink<Any> {
                override suspend fun begin(width: Int, height: Int) = Unit
                override suspend fun writeCore(tile: Any, outputLeft: Int, outputTop: Int) = Unit
                override suspend fun finish() = Unit
                override suspend fun abort() = Unit
            },
            release = { released += it }
        )
        // The source, inference and cropper all return the same object;
        // identity-based cleanup must release it exactly once.
        assertEquals(1, released.size)
        assertSame(shared, released.single())
    }

    @Test
    fun releasesDecodedTileWhenInferenceThrows() = runBlocking {
        val shared = Any()
        var releaseCount = 0
        try {
            TiledImagePipeline.process(
                imageWidth = 80,
                imageHeight = 80,
                scale = 2,
                tileEdge = 256,
                overlap = 16,
                source = object : TileImageSource<Any> {
                    override suspend fun read(rect: ImageRect) = shared
                },
                inference = object : TileInference<Any> {
                    override suspend fun upscale(tile: Any, scale: Int): Any {
                        error("model failure")
                    }
                },
                cropper = object : TileCropper<Any> {
                    override fun crop(tile: Any, left: Int, top: Int, right: Int, bottom: Int) = tile
                },
                sink = object : TileImageSink<Any> {
                    override suspend fun begin(width: Int, height: Int) = Unit
                    override suspend fun writeCore(tile: Any, outputLeft: Int, outputTop: Int) = Unit
                    override suspend fun finish() = Unit
                    override suspend fun abort() = Unit
                },
                release = { released -> if (released === shared) releaseCount++ }
            )
        } catch (expected: IllegalStateException) {
            assertEquals("model failure", expected.message)
        }
        assertEquals(1, releaseCount)
    }

    @Test
    fun releaseFailureDoesNotHideCropFailureOrSkipOtherBuffers() = runBlocking {
        val decoded = Any()
        val upscaled = Any()
        var decodedReleased = false
        try {
            TiledImagePipeline.process(
                imageWidth = 80,
                imageHeight = 80,
                scale = 2,
                tileEdge = 256,
                overlap = 16,
                source = object : TileImageSource<Any> {
                    override suspend fun read(rect: ImageRect) = decoded
                },
                inference = object : TileInference<Any> {
                    override suspend fun upscale(tile: Any, scale: Int) = upscaled
                },
                cropper = object : TileCropper<Any> {
                    override fun crop(tile: Any, left: Int, top: Int, right: Int, bottom: Int): Any {
                        error("crop failed")
                    }
                },
                sink = object : TileImageSink<Any> {
                    override suspend fun begin(width: Int, height: Int) = Unit
                    override suspend fun writeCore(tile: Any, outputLeft: Int, outputTop: Int) = Unit
                    override suspend fun finish() = Unit
                    override suspend fun abort() = Unit
                },
                release = { value ->
                    if (value === upscaled) error("release failed")
                    if (value === decoded) decodedReleased = true
                }
            )
        } catch (expected: IllegalStateException) {
            assertEquals("crop failed", expected.message)
            assertEquals(1, expected.suppressed.size)
            assertEquals("release failed", expected.suppressed.single().message)
        }
        assertTrue(decodedReleased)
    }


    @Test
    fun reportsNonNegativePerTileStageTimings() = runBlocking {
        val timings = mutableListOf<com.thsantz.aiupscalestudio.media.TileTiming>()
        TiledImagePipeline.process(
            imageWidth = 128,
            imageHeight = 96,
            scale = 2,
            tileEdge = 64,
            overlap = 8,
            source = object : TileImageSource<Int> {
                override suspend fun read(rect: ImageRect) = rect.width * rect.height
            },
            inference = object : TileInference<Int> {
                override suspend fun upscale(tile: Int, scale: Int) = tile * scale
            },
            cropper = object : TileCropper<Int> {
                override fun crop(tile: Int, left: Int, top: Int, right: Int, bottom: Int) = tile
            },
            sink = object : TileImageSink<Int> {
                override suspend fun begin(width: Int, height: Int) = Unit
                override suspend fun writeCore(tile: Int, outputLeft: Int, outputTop: Int) = Unit
                override suspend fun finish() = Unit
                override suspend fun abort() = Unit
            },
            onTileTiming = { timings += it }
        )

        assertTrue(timings.isNotEmpty())
        timings.forEach { timing ->
            assertTrue(timing.readNanos >= 0)
            assertTrue(timing.inferenceNanos >= 0)
            assertTrue(timing.cropNanos >= 0)
            assertTrue(timing.writeNanos >= 0)
        }
    }

    @Test
    fun repeatedReleaseExceptionDoesNotTriggerSelfSuppression() = runBlocking {
        val decoded = Any()
        val upscaled = Any()
        val sharedFailure = IllegalStateException("same release failure")
        try {
            TiledImagePipeline.process(
                imageWidth = 80,
                imageHeight = 80,
                scale = 2,
                tileEdge = 256,
                overlap = 16,
                source = object : TileImageSource<Any> {
                    override suspend fun read(rect: ImageRect) = decoded
                },
                inference = object : TileInference<Any> {
                    override suspend fun upscale(tile: Any, scale: Int) = upscaled
                },
                cropper = object : TileCropper<Any> {
                    override fun crop(tile: Any, left: Int, top: Int, right: Int, bottom: Int) = tile
                },
                sink = object : TileImageSink<Any> {
                    override suspend fun begin(width: Int, height: Int) = Unit
                    override suspend fun writeCore(tile: Any, outputLeft: Int, outputTop: Int) = Unit
                    override suspend fun finish() = Unit
                    override suspend fun abort() = Unit
                },
                release = { throw sharedFailure }
            )
        } catch (expected: IllegalStateException) {
            assertSame(sharedFailure, expected)
            assertEquals(0, expected.suppressed.size)
        }
    }


    @Test
    fun resumesOnlyUncommittedTilesAndPersistsAfterSinkCommit() = runBlocking {
        val planned = com.thsantz.aiupscalestudio.media.ImageTilePlanner.plan(500, 300, 256, 16)
        val skipped = setOf(0, 2)
        val processed = mutableListOf<Int>()
        val committed = mutableListOf<Int>()
        var flushCount = 0
        var progress: TileProgress? = null
        TiledImagePipeline.process(
            imageWidth = 500,
            imageHeight = 300,
            scale = 2,
            tileEdge = 256,
            overlap = 16,
            source = object : TileImageSource<Int> {
                override suspend fun read(rect: ImageRect): Int {
                    return planned.indexOfFirst {
                        it.sourceLeft == rect.left && it.sourceTop == rect.top &&
                            it.sourceRight == rect.right && it.sourceBottom == rect.bottom
                    }
                }
            },
            inference = object : TileInference<Int> {
                override suspend fun upscale(tile: Int, scale: Int) = tile
            },
            cropper = object : TileCropper<Int> {
                override fun crop(tile: Int, left: Int, top: Int, right: Int, bottom: Int) = tile
            },
            sink = object : TileImageSink<Int> {
                override suspend fun begin(width: Int, height: Int) = Unit
                override suspend fun writeCore(tile: Int, outputLeft: Int, outputTop: Int) {
                    processed += tile
                }
                override suspend fun commitTile(tileIndex: Int, outputLeft: Int, outputTop: Int, width: Int, height: Int): Long { flushCount++; return tileIndex.toLong() }
                override suspend fun finish() = Unit
                override suspend fun abort() = Unit
            },
            completedTileIndices = skipped,
            onTileCommitted = { tileIndex, checksum -> assertTrue(checksum == tileIndex.toLong()); committed += tileIndex },
            onProgress = { progress = it }
        )
        val expected = planned.indices.filterNot { it in skipped }
        assertEquals(expected, processed)
        assertEquals(expected, committed)
        assertEquals(expected.size, flushCount)
        assertEquals(planned.size, progress?.totalTiles)
        assertEquals(planned.size, progress?.completedTiles)
        assertEquals(100, progress?.percent)
    }

    @Test
    fun supportsIntermediateVideoScalesThreeAndFive() = runBlocking {
        for (scale in listOf(3, 5)) {
            var outputSize = 0 to 0
            TiledImagePipeline.process(
                imageWidth = 80,
                imageHeight = 60,
                scale = scale,
                tileEdge = 64,
                overlap = 8,
                source = object : TileImageSource<Int> {
                    override suspend fun read(rect: ImageRect) = rect.width * rect.height
                },
                inference = object : TileInference<Int> {
                    override suspend fun upscale(tile: Int, scale: Int) = tile * scale
                },
                cropper = object : TileCropper<Int> {
                    override fun crop(tile: Int, left: Int, top: Int, right: Int, bottom: Int) = tile
                },
                sink = object : TileImageSink<Int> {
                    override suspend fun begin(width: Int, height: Int) {
                        outputSize = width to height
                    }
                    override suspend fun writeCore(tile: Int, outputLeft: Int, outputTop: Int) = Unit
                    override suspend fun finish() = Unit
                    override suspend fun abort() = Unit
                }
            )
            assertEquals(80 * scale to 60 * scale, outputSize)
        }
    }

}
