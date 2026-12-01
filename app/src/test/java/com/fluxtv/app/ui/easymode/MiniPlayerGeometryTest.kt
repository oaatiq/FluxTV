package com.fluxtv.app.ui.easymode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniPlayerGeometryTest {

    /** Where [transform] draws the clipped part of [frame] on the screen: left, top, right, bottom. */
    private fun drawn(frame: PixelRect, transform: PictureTransform): FloatArray = with(transform) {
        val left = frame.left + translationX + scale * clipLeft
        val top = frame.top + translationY + scale * clipTop
        floatArrayOf(left, top, left + scale * (clipRight - clipLeft), top + scale * (clipBottom - clipTop))
    }

    private fun assertCovers(expected: PixelRect, actual: FloatArray) {
        assertEquals("left", expected.left.toFloat(), actual[0], 0.5f)
        assertEquals("top", expected.top.toFloat(), actual[1], 0.5f)
        assertEquals("right", expected.right.toFloat(), actual[2], 0.5f)
        assertEquals("bottom", expected.bottom.toFloat(), actual[3], 1f)
    }

    // A Pixel 10 Pro XL: 1344 x 2992 px at 3 px per dp, status bar 162 px, gesture bar 72 px.
    private val upright = miniPlayerBounds(1344, 2992, 0, 162, 0, 72, density = 3f, portrait = true, rtl = false)
    private val uprightFrame = PixelRect(0, 162, 1344, 756)

    @Test
    fun uprightItSitsInTheBottomRightCornerAboveTheGestureBar() {
        val margin = (MINI_PLAYER_MARGIN_DP * 3f).toInt()
        assertEquals(1344 - margin, upright.right)
        assertEquals(2992 - 72 - margin, upright.bottom)
        // About half the width, 16:9.
        assertTrue(upright.width in 600..640)
        assertEquals(upright.width * 9f / 16f, upright.height.toFloat(), 1f)
    }

    @Test
    fun inARightToLeftLanguageItSitsOnTheLeft() {
        val rtl = miniPlayerBounds(1344, 2992, 0, 162, 0, 72, density = 3f, portrait = true, rtl = true)
        assertEquals((MINI_PLAYER_MARGIN_DP * 3f).toInt(), rtl.left)
        assertEquals(upright.top, rtl.top)
        assertEquals(upright.width, rtl.width)
    }

    @Test
    fun sidewaysItStaysSmallAndClearOfTheCutOut() {
        // Sideways, with the camera cut-out on the left and the bars hidden.
        val sideways = miniPlayerBounds(2992, 1344, 130, 0, 0, 0, density = 3f, portrait = false, rtl = false)
        assertTrue("not taller than 38% of the height", sideways.height <= 1344 * 0.38f)
        assertTrue("at most 320 dp wide", sideways.width <= 320 * 3)
        assertEquals(2992 - 36, sideways.right)
        assertEquals(1344 - 36, sideways.bottom)
    }

    @Test
    fun aTinyWindowStillFitsIt() {
        val tiny = miniPlayerBounds(400, 300, 0, 0, 0, 0, density = 3f, portrait = false, rtl = false)
        assertTrue(tiny.left >= 0)
        assertTrue(tiny.top >= 0)
    }

    @Test
    fun atTheStartThePictureIsDrawnAsItIsLaidOut() {
        val t = pictureTransform(uprightFrame, upright, progress = 0f)
        assertEquals(1f, t.scale, 0f)
        assertEquals(0f, t.translationX, 0f)
        assertEquals(0f, t.translationY, 0f)
        assertCovers(uprightFrame, drawn(uprightFrame, t))
    }

    @Test
    fun uprightThePictureEndsExactlyOnTheSmallPlayer() {
        assertCovers(upright, drawn(uprightFrame, pictureTransform(uprightFrame, upright, progress = 1f)))
    }

    @Test
    fun sidewaysTheMiddleOfTheScreenBecomesTheSmallPlayer() {
        val frame = PixelRect(0, 0, 2992, 1344)
        val mini = miniPlayerBounds(2992, 1344, 0, 0, 0, 0, density = 3f, portrait = false, rtl = false)
        val t = pictureTransform(frame, mini, progress = 1f)
        assertCovers(mini, drawn(frame, t))
        // The bars beside a 16:9 picture are cut off: what is kept is 16:9 and in the middle.
        assertEquals(1344 * 16f / 9f, t.clipRight - t.clipLeft, 0.5f)
        assertEquals(2992f - t.clipRight, t.clipLeft, 0.5f)
        // And whole at the start: a picture wider than 16:9 fills the screen as before.
        val start = pictureTransform(frame, mini, progress = 0f)
        assertEquals(0f, start.clipLeft, 0f)
        assertEquals(2992f, start.clipRight, 0f)
    }

    @Test
    fun onTheWayItShrinksSteadily() {
        var last = Float.MAX_VALUE
        for (step in 0..10) {
            val t = pictureTransform(uprightFrame, upright, progress = step / 10f)
            val width = drawn(uprightFrame, t).let { it[2] - it[0] }
            assertTrue("step $step: $width after $last", width < last)
            last = width
        }
    }

    @Test
    fun closedItIsBelowTheScreen() {
        val t = pictureTransform(uprightFrame, upright, progress = 1f, away = 1f, screenHeight = 2992)
        assertEquals(2992f, drawn(uprightFrame, t)[1], 0.5f)
    }
}
