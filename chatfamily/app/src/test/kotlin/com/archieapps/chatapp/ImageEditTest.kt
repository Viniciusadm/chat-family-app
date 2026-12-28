package com.archieapps.chatapp

import com.archieapps.chatapp.core.media.Area
import com.archieapps.chatapp.core.media.CropHandle
import com.archieapps.chatapp.core.media.Extent
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.core.media.PixelCrop
import com.archieapps.chatapp.core.media.centeredCrop
import com.archieapps.chatapp.core.media.decodeSide
import com.archieapps.chatapp.core.media.fitInside
import com.archieapps.chatapp.core.media.flippedHorizontally
import com.archieapps.chatapp.core.media.isFull
import com.archieapps.chatapp.core.media.moveCrop
import com.archieapps.chatapp.core.media.normalized
import com.archieapps.chatapp.core.media.resizeCrop
import com.archieapps.chatapp.core.media.rotateClockwiseOnScreen
import com.archieapps.chatapp.core.media.rotated
import com.archieapps.chatapp.core.media.rotatedClockwise
import com.archieapps.chatapp.core.media.scaledTo
import com.archieapps.chatapp.core.media.toPixels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageEditTest {
    private val bounds = Extent(300f, 200f)
    private val start = Area(50f, 50f, 100f, 100f)
    private val rect = Area(0.1f, 0.2f, 0.3f, 0.4f)

    private fun assertArea(expected: Area, actual: Area) {
        assertEquals(expected.x, actual.x, 0.001f)
        assertEquals(expected.y, actual.y, 0.001f)
        assertEquals(expected.width, actual.width, 0.001f)
        assertEquals(expected.height, actual.height, 0.001f)
    }

    @Test
    fun swapsDimensionsForQuarterTurns() {
        assertEquals(Extent(30f, 40f), Extent(40f, 30f).rotated(90))
        assertEquals(Extent(40f, 30f), Extent(40f, 30f).rotated(180))
    }

    @Test
    fun fitsContentKeepingTheRatio() = assertArea(Area(0f, 50f, 200f, 100f), fitInside(Extent(400f, 200f), Extent(200f, 200f)))

    @Test
    fun rotatesTheOtherWayInDataWhenFlipped() {
        assertEquals(90, rotateClockwiseOnScreen(0, false))
        assertEquals(270, rotateClockwiseOnScreen(0, true))
        assertEquals(0, rotateClockwiseOnScreen(270, false))
    }

    @Test
    fun keepsAMovedCropInsideTheBounds() =
        assertArea(Area(200f, 0f, 100f, 100f), moveCrop(Area(10f, 10f, 100f, 100f), 500f, -50f, bounds))

    @Test
    fun resizesFreelyFromTheCorner() =
        assertArea(Area(50f, 50f, 120f, 110f), resizeCrop(start, CropHandle.BOTTOM_RIGHT, 20f, 10f, bounds, 40f, null))

    @Test
    fun respectsTheMinimumSize() =
        assertArea(Area(110f, 110f, 40f, 40f), resizeCrop(start, CropHandle.TOP_LEFT, 200f, 200f, bounds, 40f, null))

    @Test
    fun stopsAtTheImageEdges() =
        assertArea(Area(50f, 50f, 250f, 100f), resizeCrop(start, CropHandle.RIGHT, 1_000f, 0f, bounds, 40f, null))

    @Test
    fun keepsALockedRatio() {
        val resized = resizeCrop(start, CropHandle.BOTTOM_RIGHT, 60f, 0f, bounds, 40f, 2f)
        assertEquals(2f, resized.width / resized.height, 0.001f)
        assertEquals(50f, resized.x, 0.001f)
        assertEquals(50f, resized.y, 0.001f)
    }

    @Test
    fun limitsALockedCropToTheAvailableSpace() =
        assertArea(Area(50f, 50f, 150f, 150f), resizeCrop(start, CropHandle.BOTTOM_RIGHT, 1_000f, 1_000f, bounds, 40f, 1f))

    @Test
    fun centersTheLargestCropOfTheRatio() {
        assertArea(Area(50f, 0f, 200f, 200f), centeredCrop(bounds, 1f))
        assertArea(Area(0f, 0f, 300f, 200f), centeredCrop(bounds, null))
    }

    @Test
    fun turnsNormalizedCrops() {
        assertArea(Area(0.4f, 0.1f, 0.4f, 0.3f), rect.rotatedClockwise())
        assertArea(rect, rect.rotatedClockwise().rotatedClockwise().rotatedClockwise().rotatedClockwise())
        assertEquals(0.6f, rect.flippedHorizontally().x, 0.001f)
        assertArea(start, start.normalized(bounds).scaledTo(bounds))
    }

    @Test
    fun detectsAFullCrop() {
        assertTrue(Area.Full.isFull)
        assertFalse(rect.isFull)
        assertTrue(ImageEdits().isEmpty)
        assertFalse(ImageEdits(rotation = 90).isEmpty)
    }

    @Test
    fun convertsToPixelsInsideTheImage() =
        assertEquals(PixelCrop(51, 26, 50, 25), Area(0.5f, 0.5f, 0.6f, 0.6f).toPixels(101, 51))

    @Test
    fun decodesOnlyWhatTheResultNeeds() {
        val camera = Extent(4_000f, 3_000f)
        assertEquals(1_600, decodeSide(camera, ImageEdits(), 1_600, 4_096))
        assertEquals(3_200, decodeSide(camera, ImageEdits(crop = Area(0f, 0f, 0.5f, 0.5f)), 1_600, 4_096))
        assertEquals(4_000, decodeSide(camera, ImageEdits(rotation = 90, crop = Area(0f, 0f, 0.1f, 0.1f)), 1_600, 4_096))
        assertEquals(4_096, decodeSide(Extent(12_000f, 9_000f), ImageEdits(crop = Area(0f, 0f, 0.1f, 0.1f)), 1_600, 4_096))
        assertEquals(800, decodeSide(Extent(800f, 600f), ImageEdits(), 1_600, 4_096))
    }
}
