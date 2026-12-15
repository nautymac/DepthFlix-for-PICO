package com.nautymac.picostereo

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureAreaTest {
    private val wide = 16f / 9f

    @Test
    fun `without the panel the picture fills the window`() {
        val area = PictureArea.whole(1280f, 720f, wide)
        assertEquals(0f, area.left, 0.01f)
        assertEquals(1280f, area.width, 0.01f)
        assertEquals(720f, area.height, 0.01f)
    }

    @Test
    fun `the panel and the picture never lie over each other`() {
        for (window in listOf(500f, 640f, 800f, 1280f, 1600f, 2000f, 2560f)) {
            for (aspect in listOf(0.5f, 4f / 3f, wide, 21f / 9f)) {
                val area =
                    PictureArea.besidePanel(
                        window, window / wide, aspect, PANEL_SPACE.value, TOGETHER.value)
                val panelLeft =
                    window + PictureArea.panelShift(window.dp).value - PANEL_WIDTH.value
                assertTrue("window $window aspect $aspect", area.left + area.width <= panelLeft - 31f)
                assertTrue(area.left >= 0f && area.top >= -0.01f)
            }
        }
    }

    @Test
    fun `in a large window the panel stays near the middle`() {
        assertEquals(0.dp, PictureArea.panelShift(1280.dp))
        assertEquals((-540).dp, PictureArea.panelShift(2560.dp))
        assertTrue(PictureArea.panelShift(600.dp) > 0.dp)
    }

    @Test
    fun `black bars are not the picture`() {
        val area = PictureArea.whole(1280f, 720f, 4f / 3f)
        assertFalse(area.contains(100f, 360f))
        assertTrue(area.contains(640f, 360f))
    }

    @Test
    fun `sizes step through what the eye can take in`() {
        assertEquals("66°", ScreenSize.text(1280))
        assertEquals("78°", ScreenSize.text(1600))
        assertEquals(1920, ScreenSize.step(1600f, 1))
        assertEquals(1280, ScreenSize.step(1400f, -1))
        assertEquals(2560, ScreenSize.step(2560f, 1))
    }
}
