package com.winlator.cmod.core

import com.winlator.cmod.renderer.ViewTransformation
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PictureMappingTest {
    private fun mapping(view: Pair<Int, Int> = 2400 to 1080, buffer: Pair<Int, Int> = view, screen: Pair<Int, Int> = 1280 to 720,
                        crop: IntArray? = null, stretched: Boolean = false, integer: Boolean = false) =
        PictureMapping(view.first, view.second, buffer.first, buffer.second, screen.first, screen.second, crop, stretched, integer)

    private fun assertPoint(x: Float, y: Float, actual: Pair<Float, Float>?) {
        assertNotNull(actual)
        assertEquals(x, actual!!.first, .01f)
        assertEquals(y, actual.second, .01f)
    }

    @Test fun pillarbox() {
        val m = mapping()
        assertArrayEquals(intArrayOf(240, 0, 2160, 1080), m.pictureRect())
        assertPoint(240f, 0f, m.toView(0f, 0f))
        assertPoint(1200f, 540f, m.toView(.5f, .5f))
        assertPoint(.25f, 1f, m.fromView(720f, 1080f))
        assertNull(m.fromView(100f, 500f))
    }

    @Test fun letterbox() {
        val m = mapping(view = 1000 to 1000, screen = 800 to 600)
        assertArrayEquals(intArrayOf(0, 125, 1000, 875), m.pictureRect())
        assertPoint(.5f, 0f, m.fromView(500f, 125f))
        assertNull(m.fromView(500f, 100f))
    }

    /** X++ composites at the game's scale: PixelCopy takes buffer pixels, touches and the screen view pixels. */
    @Test fun bufferSmallerThanView() {
        val m = mapping(buffer = 1600 to 720)
        assertArrayEquals(intArrayOf(160, 0, 1440, 720), m.pictureRect())
        assertPoint(240f, 0f, m.toView(0f, 0f))
        assertPoint(2160f, 1080f, m.toView(1f, 1f))
        assertPoint(.5f, .5f, m.fromView(1200f, 540f))
        // A Start button at guest 203 x 427 is where it is on the screen: (240 + 203 * 1.5, 427 * 1.5).
        assertPoint(544.5f, 640.5f, m.toView(203f / 1280, 427f / 720))
        assertEquals(203 to 427, m.toGuest(203.5f / 1280, 427.5f / 720))
    }

    @Test fun fitCrop() {
        // The client area of a framed 800x600 window on a 1280x720 screen.
        val m = mapping(crop = intArrayOf(3, 22, 800, 600))
        assertArrayEquals(intArrayOf(480, 0, 1920, 1080), m.pictureRect())
        assertEquals(3 to 22, m.toGuest(0f, 0f))
        assertEquals(802 to 621, m.toGuest(1f, 1f))
        assertEquals(403 to 322, m.toGuest(.5f, .5f))
    }

    /** NativeScreen::FitArea enlarges a small full-screen game: the same crop at the origin, in a smaller buffer too. */
    @Test fun automaticSmallFullscreen() {
        val m = mapping(buffer = 1600 to 720, crop = intArrayOf(0, 0, 640, 480))
        assertArrayEquals(intArrayOf(320, 0, 1280, 720), m.pictureRect())
        assertPoint(1200f, 540f, m.toView(.5f, .5f))
        assertEquals(320 to 240, m.toGuest(.5f, .5f))
    }

    @Test fun integerScaling() {
        val m = mapping(screen = 640 to 480, integer = true)
        assertArrayEquals(intArrayOf(560, 60, 1840, 1020), m.pictureRect())
        assertPoint(560f, 60f, m.toView(0f, 0f))
        // A screen larger than the output has no whole factor: fitted like normal.
        assertArrayEquals(intArrayOf(240, 0, 2160, 1080), mapping(screen = 3840 to 2160, integer = true).pictureRect())
    }

    @Test fun stretch() {
        val m = mapping(screen = 800 to 600, stretched = true)
        assertArrayEquals(intArrayOf(0, 0, 2400, 1080), m.pictureRect())
        assertPoint(.5f, .5f, m.fromView(1200f, 540f))
        assertArrayEquals(intArrayOf(0, 0, 1600, 720), mapping(buffer = 1600 to 720, stretched = true).pictureRect())
    }

    @Test fun pointerPositionComesBackAsTheSamePixel() {
        val m = mapping(crop = intArrayOf(3, 22, 800, 600))
        for ((x, y) in listOf(3 to 22, 400 to 300, 802 to 621)) {
            val (fx, fy) = m.fromGuest(x, y)
            assertEquals(x to y, m.toGuest(fx, fy))
        }
    }

    /** Touches are mapped with ViewTransformation: both must agree to a pixel. */
    @Test fun agreesWithViewTransformation() {
        for (view in listOf(2400 to 1080, 1920 to 1200, 2560 to 1600, 1080 to 2400)) for (screen in listOf(1280 to 720, 800 to 600, 1024 to 768)) {
            val t = ViewTransformation()
            t.update(view.first, view.second, screen.first, screen.second, false)
            val (x, y) = mapping(view = view, screen = screen).toView(0f, 0f)
            assertEquals(t.viewOffsetX.toFloat(), x, 1f)
            assertEquals(t.viewOffsetY.toFloat(), y, 1f)
        }
    }

    @Test fun viewRectangleInBufferPixels() {
        assertArrayEquals(intArrayOf(160, 0, 1440, 720),
            PictureMapping.viewToBuffer(intArrayOf(240, 0, 2160, 1080), 2400, 1080, 1600, 720))
    }
}
