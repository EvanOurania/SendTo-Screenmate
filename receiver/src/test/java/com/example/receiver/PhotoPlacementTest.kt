package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PhotoPlacementTest {

    private val wide = PhotoPlacement(photoWidth = 2000, photoHeight = 1000)
    private val margin = (1 - PhotoPlacement.VISIBLE_PART) / 2

    @Test
    fun atFirstItFillsTheSquareFromTheMiddle() {
        assertEquals(0f, wide.top, TOLERANCE)
        assertEquals(1f, wide.height, TOLERANCE)
        assertEquals(-0.5f, wide.left, TOLERANCE)
        assertEquals(2f, wide.width, TOLERANCE)
    }

    @Test
    fun thePointBetweenTheFingersStaysThere() {
        // The part of the photo at 0.2, 0.1 from the square's middle
        fun PhotoPlacement.photoXAt(x: Float) = (0.5f + x - left) / width
        fun PhotoPlacement.photoYAt(y: Float) = (0.5f + y - top) / height
        val bigger = wide.changed(zoom = 1.5f, atX = 0.2f, atY = 0.1f)
        assertEquals(1.5f, bigger.size, TOLERANCE)
        assertEquals(wide.photoXAt(0.2f), bigger.photoXAt(0.2f), TOLERANCE)
        assertEquals(wide.photoYAt(0.1f), bigger.photoYAt(0.1f), TOLERANCE)
    }

    @Test
    fun aBigPhotoAlwaysCoversThePartThatShows() {
        val random = Random(1)
        var placement = wide
        repeat(1000) {
            placement = placement.changed(
                zoom = 0.5f + random.nextFloat(), atX = random.nextFloat() - 0.5f, atY = random.nextFloat() - 0.5f,
                dx = random.nextFloat() - 0.5f, dy = random.nextFloat() - 0.5f,
            )
            assertTrue(placement.size in placement.minSize..PhotoPlacement.MAX_SIZE)
            for ((start, length) in listOf(placement.left to placement.width, placement.top to placement.height)) {
                val end = start + length
                if (length >= PhotoPlacement.VISIBLE_PART) assertTrue(start <= margin + TOLERANCE && end >= 1 - margin - TOLERANCE)
                else assertTrue("All of it shows", start >= margin - TOLERANCE && end <= 1 - margin + TOLERANCE)
            }
        }
    }

    @Test
    fun theSmallestFitsInTheCircle() {
        for (photo in listOf(wide, PhotoPlacement(1000, 1000), PhotoPlacement(1000, 3000))) {
            val smallest = photo.withZoomLevel(0f)
            val diagonal = kotlin.math.hypot(smallest.width, smallest.height)
            assertTrue("$diagonal", diagonal <= PhotoPlacement.VISIBLE_PART)
        }
    }

    @Test
    fun theSliderAndItsLevel() {
        for (level in listOf(0f, 0.3f, 1f)) assertEquals(level, wide.withZoomLevel(level).zoomLevel, TOLERANCE)
        assertEquals(PhotoPlacement.MAX_SIZE, wide.withZoomLevel(1f).size, TOLERANCE)
    }

    private companion object {
        const val TOLERANCE = 0.001f
    }
}
