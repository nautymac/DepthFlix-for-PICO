package com.nauty.p3d.home

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * Makes a view of the page, its video in fullscreen, draw into a [Surface] instead of the window.
 *
 * The view stays in the activity's window, or the page would stop playing it, but nothing of it is
 * drawn there: every frame goes straight into the surface, which is the stereo screen's or the
 * converter's. Nothing on the headset's display is captured.
 */
internal class PageSurface(private val activity: Activity) {
    private var layout: RedirectLayout? = null

    /** @return null on success, otherwise a short reason. */
    fun show(view: View, surface: Surface, width: Int, height: Int): String? {
        dismiss()
        return try {
            val host = RedirectLayout(activity, surface)
            (view.parent as? ViewGroup)?.removeView(view)
            host.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
            activity.addContentView(host, FrameLayout.LayoutParams(width, height))
            layout = host
            null
        } catch (t: Throwable) {
            Log.e(TAG, "the page's video cannot be drawn", t)
            dismiss()
            t.javaClass.simpleName + ": " + (t.message ?: "")
        }
    }

    fun dismiss() {
        val host = layout ?: return
        layout = null
        host.target = null
        runCatching { host.removeAllViews() }
        runCatching { (host.parent as? ViewGroup)?.removeView(host) }
        Log.i(TAG, "page video: ${host.frames} frames drawn")
    }

    private class RedirectLayout(context: Context, var target: Surface?) : FrameLayout(context) {
        var frames = 0L
            private set

        private var lastFrame = 0L

        /**
         * Draws on the display's beat and outside the window's own drawing. Left to itself the page
         * stops asking to be drawn once it is no longer in the window, and drawn from within the
         * window's pass it took the rest of the window's content with it, which came out black.
         */
        private val beat =
            object : Choreographer.FrameCallback {
                override fun doFrame(now: Long) {
                    if (!isAttachedToWindow || target == null) return
                    // 60 a second is what the converter takes, and more than any video has.
                    if (now - lastFrame >= 16_000_000L) {
                        lastFrame = now
                        drawPage()
                    }
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }

        init {
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            isClickable = false
            isFocusable = false
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            Choreographer.getInstance().postFrameCallback(beat)
        }

        override fun onDetachedFromWindow() {
            Choreographer.getInstance().removeFrameCallback(beat)
            super.onDetachedFromWindow()
        }

        // What is pinched is the stereo screen, never the view that feeds it.
        override fun dispatchTouchEvent(ev: MotionEvent) = false

        override fun dispatchGenericMotionEvent(ev: MotionEvent) = false

        /** The window gets nothing. */
        override fun dispatchDraw(canvas: Canvas) = Unit

        private fun drawPage() {
            val surface = target ?: return
            if (!surface.isValid || width == 0 || height == 0) return
            for (i in 0 until childCount) getChildAt(i).invalidate()
            val canvas =
                try {
                    surface.lockHardwareCanvas()
                } catch (t: Throwable) {
                    if (frames == 0L) Log.w(TAG, "the surface takes no drawing", t)
                    return
                }
            try {
                canvas.drawColor(Color.BLACK)
                // The surface may have another size than this view.
                if (canvas.width != width || canvas.height != height) {
                    canvas.scale(canvas.width.toFloat() / width, canvas.height.toFloat() / height)
                }
                super.dispatchDraw(canvas)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            if (frames++ == 0L) Log.i(TAG, "first page frame ${canvas.width}x${canvas.height}")
        }
    }

    private companion object {
        const val TAG = "DepthFlixWeb"
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }
}
