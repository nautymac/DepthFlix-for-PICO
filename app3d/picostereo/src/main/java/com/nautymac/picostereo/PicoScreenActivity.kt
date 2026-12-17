package com.nautymac.picostereo

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import com.pico.spatial.ui.platform.stub.SpatialStubActivity

/**
 * The activity behind the stereo screen window.
 *
 * Looking at the screen gives this window the focus, so keys and gamepad input arrive here
 * rather than at the app's own window. They are passed straight on to whoever owns the screen.
 */
class PicoScreenActivity : SpatialStubActivity() {
    private var seen = false

    companion object {
        /** The window, shown or folded away; null if there is none. */
        internal var current: PicoScreenActivity? = null
            private set
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        // The app's theme may paint its windows. This one is only there to be moved, resized and
        // pointed at; what it has beyond the picture must not be seen.
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        // Watching is not touching anything, and the app's own window may be out of sight.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStart() {
        super.onStart()
        if (seen) ScreenHub.current?.windowVisible(true)
        seen = true
    }

    override fun onStop() {
        super.onStop()
        // A window about to be replaced in another place is not the viewer turning away.
        if (!isFinishing && !isChangingConfigurations && !PicoStereo.isBeingReplaced(this)) {
            ScreenHub.current?.windowVisible(false)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (ScreenHub.current?.dispatchKey(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (ScreenHub.current?.dispatchMotion(event) == true) return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onDestroy() {
        if (current === this) current = null
        if (isFinishing && !PicoStereo.replaced(this)) {
            // Tell the owner before the window's content is torn down, so it can stop drawing
            // while the surface is still there.
            ScreenHub.current?.let { screen ->
                Log.i(PicoStereo.TAG, "stereo screen closed by the viewer")
                ScreenHub.current = null
                screen.detach(notify = true)
            }
        }
        super.onDestroy()
    }
}
