package com.nautymac.picostereo

import android.content.Context
import kotlin.math.abs
import kotlin.math.atan

/**
 * How large the screen window is, as its width in dp (its height follows at 16:9).
 *
 * PICO OS keeps a window's apparent size when it is pushed away or pulled near, and it stops at
 * a distance of its own choosing. So the width is the only thing that makes the picture look
 * larger, and it is the app's to offer: the window's own corner handle is hard to find.
 */
internal object ScreenSize {
    /**
     * 78 degrees across. PICO's design guide calls 67 comfortable and 84 the most for content
     * that has to be read; the first version had 66 and felt narrow with a film.
     */
    const val DEFAULT = 1600
    private val STEPS = intArrayOf(960, 1280, 1600, 1920, 2240, 2560)

    /**
     * By how much the system enlarges a window at the distance it opens it at (1.685 m), over
     * the length its dp stand for. Measured: 1920 dp, 1.536 m by the converter, reach 44.25
     * degrees to either side.
     */
    const val SYSTEM_SCALE = 2.14f
    private const val TAN_PER_DP = 0.974f / 1920f

    private const val PREFS = "picostereo"
    private const val KEY = "window_width"

    fun load(context: Context): Int =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY, DEFAULT)
            .coerceIn(STEPS.first(), STEPS.last())

    fun save(context: Context, width: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, width).apply()

    /** The next size from [width] on, which may be one the viewer pulled it to by hand. */
    fun step(width: Float, steps: Int): Int {
        var at = width.toInt()
        repeat(abs(steps)) {
            at =
                if (steps > 0) STEPS.firstOrNull { it > at + 8 } ?: STEPS.last()
                else STEPS.lastOrNull { it < at - 8 } ?: STEPS.first()
        }
        return at
    }

    /** How much of one's view the width takes in. */
    fun text(width: Int) =
        "${Math.round(2 * Math.toDegrees(atan(width * TAN_PER_DP).toDouble()))}°"
}
