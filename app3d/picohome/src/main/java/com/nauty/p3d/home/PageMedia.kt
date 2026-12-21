package com.nauty.p3d.home

import android.graphics.Color
import android.view.Surface
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only the visible part of the chosen element, in fractions of the page view. */
internal data class PageMedia(
    val video: Boolean,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    fun samePlace(other: PageMedia): Boolean =
        video == other.video && abs(left - other.left) < .001f && abs(top - other.top) < .001f &&
            abs(width - other.width) < .001f && abs(height - other.height) < .001f

    fun frameWidth(view: View) = even(width * view.width)
    fun frameHeight(view: View) = even(height * view.height)

    private fun even(pixels: Float) = pixels.roundToInt() / 2 * 2

    /**
     * Draw just this rectangle of the engine's own view on the hardware surface. The stereo panel
     * and the browser bar are siblings, never part of that view. Leave the video playing inline.
     */
    fun draw(view: View, surface: Surface) {
        val canvas = surface.lockHardwareCanvas()
        try {
            canvas.drawColor(Color.BLACK)
            canvas.scale(canvas.width / (width * view.width), canvas.height / (height * view.height))
            canvas.translate(-left * view.width, -top * view.height)
            view.draw(canvas)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    companion object {
        /** Both engines return a JSON string. Reject stale, malformed or off-page coordinates. */
        fun parse(raw: String?): PageMedia? {
            val fields = raw?.trim('"')?.split(',') ?: return null
            if (fields.size != 5 || fields[0] !in listOf("video", "img")) return null
            val (left, top, width, height) = fields.drop(1).map { it.toFloatOrNull() ?: return null }
            if (left !in 0f..1f || top !in 0f..1f || width !in 0f..1f || height !in 0f..1f ||
                width == 0f || height == 0f || left + width > 1.00001f || top + height > 1.00001f) return null
            return PageMedia(fields[0] == "video", left, top, width, height)
        }
    }
}
