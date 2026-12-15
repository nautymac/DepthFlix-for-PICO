package com.nautymac.picostereo

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val PANEL_WIDTH = 400.dp

/** What the panel needs beside the picture, with a gap between the two. */
internal val PANEL_SPACE = PANEL_WIDTH + 32.dp

/**
 * Picture and panel together stay within this, in the middle of the window. At the end of a
 * large window the panel would be so far to the side that one has to turn the head for it.
 */
internal val TOGETHER = 1480.dp

/**
 * Where the picture is inside the window: the largest rectangle of its shape that fits, in the
 * middle. In the unit the window's size was given in.
 */
internal class PictureArea
private constructor(val left: Float, val top: Float, val width: Float, val height: Float) {
    fun contains(x: Float, y: Float) = x in left..(left + width) && y in top..(top + height)

    companion object {
        /** However small the window is, the picture keeps this much of its width. */
        private const val SMALLEST_SHARE = 0.45f

        fun whole(windowWidth: Float, windowHeight: Float, aspect: Float) =
            fit(0f, windowWidth, windowHeight, aspect)

        /** With the panel open. [panelSpace] and [together] are the two lengths above. */
        fun besidePanel(
            windowWidth: Float,
            windowHeight: Float,
            aspect: Float,
            panelSpace: Float,
            together: Float,
        ): PictureArea {
            val used = minOf(windowWidth, together)
            val room = maxOf(used - panelSpace, used * SMALLEST_SHARE)
            return fit((windowWidth - used) / 2f, room, windowHeight, aspect)
        }

        private fun fit(from: Float, room: Float, windowHeight: Float, aspect: Float): PictureArea {
            val width = minOf(room, windowHeight * aspect)
            val height = width / aspect
            return PictureArea(from + (room - width) / 2f, (windowHeight - height) / 2f, width, height)
        }

        /** Where the panel's right edge is, measured from the window's right edge. */
        fun panelShift(windowWidth: Dp): Dp {
            val used = minOf(windowWidth, TOGETHER)
            val missing = windowWidth * SMALLEST_SHARE + PANEL_SPACE - windowWidth
            return if (missing > 0.dp) missing else (used - windowWidth) / 2f
        }
    }
}
