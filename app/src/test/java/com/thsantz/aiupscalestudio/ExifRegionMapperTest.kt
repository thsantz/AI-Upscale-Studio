package com.thsantz.aiupscalestudio

import androidx.exifinterface.media.ExifInterface
import com.thsantz.aiupscalestudio.media.ExifRegionMapper
import com.thsantz.aiupscalestudio.media.ImageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExifRegionMapperTest {
    @Test
    fun everyExifOrientationMapsEachDisplayPixelToOneUniqueRawPixel() {
        for (orientation in ExifInterface.ORIENTATION_NORMAL..ExifInterface.ORIENTATION_ROTATE_270) {
            val mapper = ExifRegionMapper(rawWidth = 5, rawHeight = 3, orientation = orientation)
            val expectedDisplayWidth = if (orientation >= ExifInterface.ORIENTATION_TRANSPOSE) 3 else 5
            val expectedDisplayHeight = if (orientation >= ExifInterface.ORIENTATION_TRANSPOSE) 5 else 3
            assertEquals(expectedDisplayWidth, mapper.displayWidth)
            assertEquals(expectedDisplayHeight, mapper.displayHeight)

            val rawPixels = mutableSetOf<Pair<Int, Int>>()
            for (y in 0 until mapper.displayHeight) {
                for (x in 0 until mapper.displayWidth) {
                    val raw = mapper.toRaw(ImageRect(x, y, x + 1, y + 1))
                    assertEquals(1, raw.width)
                    assertEquals(1, raw.height)
                    assertTrue(rawPixels.add(raw.left to raw.top))
                }
            }
            assertEquals(15, rawPixels.size)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDisplayRectangleOutsideImage() {
        ExifRegionMapper(10, 6, ExifInterface.ORIENTATION_ROTATE_90)
            .toRaw(ImageRect(0, 0, 7, 10))
    }
}
