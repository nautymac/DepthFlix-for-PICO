package com.nautymac.picostereo

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import java.lang.ref.WeakReference

/**
 * One use of the stereo screen: a stream or a video, from [PicoStereo.open] to [close].
 *
 * All calls are main-thread unless a method says otherwise.
 */
class PicoScreen internal constructor(
    private val appContext: Context,
    config: Config,
    private val listener: Listener,
    /** Shown by [PicoScreenInside] in a window of the app's, not in the screen's own. */
    internal val inside: Boolean = false,
) {
    /**
     * What will be drawn into the screen's surface.
     *
     * @param frameWidth width of the frames the app produces, in pixels
     * @param frameHeight height of those frames
     * @param displayAspect width over height of the picture one eye should see. A half-width
     *   side-by-side 1920x1080 frame and a full-width 3840x1080 one are both 16:9 here.
     * @param layout how the two eyes sit in the frame: [LAYOUT_MONO], [LAYOUT_SBS], [LAYOUT_TB]
     * @param convert2d the frames are flat and the headset's own converter should make the pair
     * @param glProducer the app draws with OpenGL (false: a video decoder writes the frames)
     * @param frameRate frames per second the app expects to deliver
     */
    class Config
    @JvmOverloads
    constructor(
        @JvmField val frameWidth: Int,
        @JvmField val frameHeight: Int,
        @JvmField val displayAspect: Float,
        @JvmField val layout: Int,
        @JvmField val convert2d: Boolean = false,
        @JvmField val glProducer: Boolean = false,
        @JvmField val frameRate: Float = 60f,
    ) {
        fun withConvert2d(convert: Boolean) =
            Config(frameWidth, frameHeight, displayAspect, layout, convert, glProducer, frameRate)

        override fun toString() =
            "${frameWidth}x$frameHeight aspect=$displayAspect layout=$layout convert=$convert2d" +
                " gl=$glProducer fps=$frameRate"
    }

    interface Listener {
        /**
         * The surface to decode or draw into. Its frames are [width] by [height]. Called again
         * with a new surface after [onSurfaceLost] if the screen had to be rebuilt.
         */
        fun onSurfaceReady(surface: Surface, width: Int, height: Int)

        /** Stop using the surface now: it is released right after this returns. */
        fun onSurfaceLost()

        /** The viewer closed the screen window. */
        fun onScreenClosed()

        /**
         * The screen window went out of sight (the headset was taken off, or the viewer went
         * elsewhere) or came back. An app that had [hideApp] take its own window away learns of
         * it only here: its activity has been stopped all along.
         */
        fun onScreenVisible(visible: Boolean)

        /**
         * The headset's 2D-to-3D converter could not start or stopped answering.
         *
         * @return true if the app can move to a new surface now (the screen then carries on
         *   flat and calls [onSurfaceReady] again), false to leave things as they are
         */
        fun onConverterFailed(reason: String): Boolean

        /**
         * The viewer pinched on the picture (looked at a spot and pinched, or pointed a
         * controller and pulled the trigger).
         *
         * @param action [MotionEvent.ACTION_DOWN], ACTION_MOVE, ACTION_UP or ACTION_CANCEL
         * @param x where on the picture one eye sees, 0 at its left edge and 1 at its right
         * @param y 0 at the top of that picture and 1 at the bottom
         */
        fun onTouch(action: Int, x: Float, y: Float): Boolean

        /** A key pressed while the screen window had the focus. */
        fun onKeyEvent(event: KeyEvent): Boolean

        /** A gamepad, mouse or other non-touch motion while the screen window had the focus. */
        fun onMotionEvent(event: MotionEvent): Boolean

        /** Text from the on-screen keyboard that [showKeyboard] brought up. */
        fun onText(text: CharSequence): Boolean

        /** The on-screen keyboard took back [before] characters. */
        fun onDeleteText(before: Int): Boolean
    }

    /** Receives the time the viewer dragged the timeline to. */
    fun interface SeekListener {
        fun onSeek(positionMs: Long)
    }

    companion object {
        const val LAYOUT_MONO = 0
        const val LAYOUT_SBS = 1
        const val LAYOUT_TB = 2

        // The three steps of PICO's own player for its 2D-to-3D conversion.
        const val DEPTH_SUBTLE = 1
        const val DEPTH_MODERATE = 2
        const val DEPTH_STRONG = 3

        /** Nothing under the picture. */
        const val BAR_NONE = 0

        /** The bar goes away by itself while the picture plays; [toggleBar] brings it back. */
        const val BAR_AUTO_HIDE = 1

        /**
         * The bar folds into one small button under the picture. For a picture whose pinches
         * already mean something else (a click on the PC), so they cannot open the bar.
         */
        const val BAR_HANDLE = 2

        /**
         * Like [BAR_AUTO_HIDE], for a picture whose short pinches already mean something else: a
         * pinch held on the picture brings the bar, and never reaches the listener.
         * Other pinches reach it once they are let go or move, so that the two can be told apart.
         */
        const val BAR_HOLD = 3
    }

    internal var config by mutableStateOf(config)
        private set

    /** Width over height of the picture one eye sees. */
    internal val aspect: Float
        get() = if (config.displayAspect > 0f) config.displayAspect else 16f / 9f

    /** Eye layout the viewer has picked; starts as the app's. */
    internal var layout by mutableIntStateOf(config.layout)

    /** False shows the frame as it is, both halves to both eyes. */
    internal var stereoEnabled by mutableStateOf(true)

    /** The converter is running, so the picture on the panel is always side by side. */
    internal var converting by mutableStateOf(false)

    /** A line shown over the top of the picture for a few seconds. */
    internal var message by mutableStateOf<String?>(null)
        private set

    internal var messageCount by mutableIntStateOf(0)
        private set

    /** A line shown over the top of the picture until it is taken away. */
    internal var status by mutableStateOf<String?>(null)
        private set

    /** Small text above the picture, such as the figures of a stream. */
    internal var info by mutableStateOf<String?>(null)
        private set

    internal var barMode by mutableIntStateOf(BAR_NONE)
        private set

    internal var barLeading by mutableStateOf<List<PicoButton>>(emptyList())
        private set

    internal var barTrailing by mutableStateOf<List<PicoButton>>(emptyList())
        private set

    internal var barShown by mutableStateOf(true)

    /** Bumped whenever the bar is used, so that it does not leave under the viewer's hand. */
    internal var barUses by mutableIntStateOf(0)

    /** Keeps the bar from hiding, for a paused picture. */
    internal var barHeld by mutableStateOf(false)
        private set

    internal var positionMs by mutableLongStateOf(0L)
        private set

    internal var durationMs by mutableLongStateOf(0L)
        private set

    internal var timeText by mutableStateOf<String?>(null)
        private set

    internal var seekListener: SeekListener? = null
        private set

    internal var panel by mutableStateOf<PicoPanel?>(null)
        private set

    /** The viewer can resize the window; the panel is placed by its width. */
    internal var windowWidth by mutableStateOf(ScreenSize.DEFAULT.dp)
    internal var windowHeight by mutableStateOf((ScreenSize.DEFAULT * 9 / 16).dp)

    /** The width, in dp, that the window is to have. */
    internal var wantedWidth by mutableIntStateOf(ScreenSize.load(appContext))
        private set

    /**
     * Physical width of the picture one eye sees, in metres, at the distance the window opens
     * at. Pushed farther away it grows in step. 0 until the window is up.
     */
    @Volatile
    var pictureMeters = 0f
        internal set

    /** Makes the screen window larger or smaller by [steps], and remembers it for next time. */
    fun changeSize(steps: Int) =
        PicoStereo.runOnMain {
            wantedWidth = ScreenSize.step(wantedWidth.toFloat(), steps)
            ScreenSize.save(appContext, wantedWidth)
            barUses++
        }

    /**
     * The same by a word, as the assistant has it: "larger", "smaller", "largest", "smallest"
     * or "default". False for any other.
     */
    fun changeSize(how: String): Boolean {
        val steps =
            when (how) {
                "larger" -> 1
                "smaller" -> -1
                "largest" -> 99
                "smallest" -> -99
                "default" -> 0
                else -> return false
            }
        if (steps != 0) changeSize(steps)
        else PicoStereo.runOnMain {
            wantedWidth = ScreenSize.DEFAULT
            ScreenSize.save(appContext, wantedWidth)
        }
        return true
    }

    /**
     * Size and place as they were at first. The place is PICO OS's to choose, for a new window; so
     * the window is opened anew, which takes the surface away for a moment as [reconfigure] does.
     */
    fun resetPlace() =
        PicoStereo.runOnMain {
            wantedWidth = ScreenSize.DEFAULT
            ScreenSize.save(appContext, wantedWidth)
            if (inside) return@runOnMain
            // An app with nothing in sight may not open a window. The owner hides its own again when
            // the new surface comes.
            showApp()
            PicoStereo.newPlace(appContext, this)
        }

    /** How large the screen window is, for showing next to [changeSize]. */
    val sizeText: String
        get() = ScreenSize.text(wantedWidth)

    /** The viewer pulled the window's corner; that is the size to come back with. */
    internal fun resizedByHand(width: Float) {
        if (kotlin.math.abs(width - wantedWidth) < 8f) return
        wantedWidth = width.toInt()
        ScreenSize.save(appContext, wantedWidth)
    }

    /** The view inside the screen window that the on-screen keyboard types into. */
    internal var keyboardView = WeakReference<View>(null)

    /** Bumped to make the window rebuild its texture and hand out a new surface. */
    internal var generation by mutableIntStateOf(0)
        private set

    private var detached = false

    /** Which eye layout the frames have. Ignored while the converter is running. */
    fun setLayout(layout: Int) = PicoStereo.runOnMain { this.layout = layout }

    internal var depthStep by mutableIntStateOf(DEPTH_MODERATE)
        private set

    /** How deep the converter makes flat frames, [DEPTH_SUBTLE] to [DEPTH_STRONG]. Works at once. */
    fun setDepth(step: Int) =
        PicoStereo.runOnMain { depthStep = step.coerceIn(DEPTH_SUBTLE, DEPTH_STRONG) }

    /** Turns the split between the eyes on or off without touching the surface. */
    fun setStereoEnabled(enabled: Boolean) = PicoStereo.runOnMain { stereoEnabled = enabled }

    /** Shows a line over the top of the picture for a few seconds. */
    fun showMessage(text: String) =
        PicoStereo.runOnMain {
            message = text
            messageCount++
        }

    internal fun clearMessage() {
        message = null
    }

    /** Shows a line over the top of the picture until it is changed or cleared with null. */
    fun showStatus(text: String?) = PicoStereo.runOnMain { status = text }

    /** Keeps a small text above the picture, out of its way. Null takes it away. */
    fun showInfo(text: String?) = PicoStereo.runOnMain { info = text }

    /**
     * What the bar under the picture holds: buttons, the timeline if [setTimeline] was called,
     * then more buttons. Calling it again with new buttons does not bring a hidden bar back.
     *
     * @param mode [BAR_NONE], [BAR_AUTO_HIDE], [BAR_HANDLE] or [BAR_HOLD]
     */
    fun setBar(mode: Int, leading: List<PicoButton>, trailing: List<PicoButton>) =
        PicoStereo.runOnMain {
            if (barMode != mode) barShown = mode == BAR_AUTO_HIDE || mode == BAR_HOLD
            barMode = mode
            barLeading = leading
            barTrailing = trailing
        }

    /** Keeps the bar in view for as long as [held] is true. */
    fun holdBar(held: Boolean) =
        PicoStereo.runOnMain {
            if (barHeld == held) return@runOnMain
            barHeld = held
            if (held) barShown = true else barUses++
        }

    /** Brings the bar, or keeps it a while longer. */
    fun showBar() =
        PicoStereo.runOnMain {
            barShown = true
            barUses++
        }

    /** Shows or hides the bar. */
    fun toggleBar() =
        PicoStereo.runOnMain {
            barShown = !barShown
            barUses++
        }

    /** The timeline in the bar. [seek] null makes it one that cannot be dragged. */
    fun setTimeline(positionMs: Long, durationMs: Long, seek: SeekListener?) =
        PicoStereo.runOnMain {
            this.positionMs = positionMs
            this.durationMs = durationMs
            seekListener = seek
        }

    /** A short text in the place of the timeline, such as "3 / 20". Null for none. */
    fun showTimeText(text: String?) = PicoStereo.runOnMain { timeText = text }

    /**
     * Opens the panel beside the picture, or replaces what it shows. The picture moves aside
     * for it, and until it is closed a pinch on the picture closes the panel instead of
     * reaching [Listener.onTouch].
     *
     * @param onBack leads back to the page before; null on a first page
     */
    fun showPanel(title: String, rows: List<PicoRow>, onBack: Runnable?) =
        PicoStereo.runOnMain {
            panel = PicoPanel(title, rows, onBack)
            barUses++
        }

    fun closePanel() =
        PicoStereo.runOnMain {
            panel = null
            barUses++
        }

    val isPanelOpen: Boolean
        get() = panel != null

    /** Shows the on-screen keyboard over the screen window, or puts it away. Main thread. */
    fun toggleKeyboard() {
        val view = keyboardView.get() ?: return
        val input = view.context.getSystemService(InputMethodManager::class.java) ?: return
        if (view.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) {
            input.hideSoftInputFromWindow(view.windowToken, 0)
        } else {
            if (physicalKeyboardHidesKeys(view.context)) {
                showMessage(view.context.getString(R.string.picostereo_physical_keyboard))
            }
            // Still asked for: with a physical keyboard it composes what is typed there.
            view.requestFocus()
            input.showSoftInput(view, 0)
        }
    }

    /**
     * With a physical keyboard connected the system keeps the on-screen keys away unless its own
     * setting says otherwise, and an app cannot overrule that. The button would seem dead.
     */
    private fun physicalKeyboardHidesKeys(context: Context): Boolean {
        val now = context.resources.configuration
        if (now.keyboard == Configuration.KEYBOARD_NOKEYS ||
            now.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_NO
        ) {
            return false
        }
        return try {
            Settings.Secure.getInt(context.contentResolver, "show_ime_with_hard_keyboard", 0) == 0
        } catch (e: SecurityException) {
            Log.w(PicoStereo.TAG, "cannot tell if the on-screen keyboard is allowed", e)
            false
        }
    }

    /**
     * Changes what the app will draw (size, converter on or off). The current surface is taken
     * away with [Listener.onSurfaceLost] and a new one follows.
     */
    fun reconfigure(config: Config) =
        PicoStereo.runOnMain {
            if (detached) return@runOnMain
            Log.i(PicoStereo.TAG, "reconfigure: $config")
            this.config = config
            // The new frames have their own eye layout; what the viewer picked for the old
            // ones no longer applies.
            layout = config.layout
            stereoEnabled = true
            generation++
        }

    /** The converter did not start, so the frames go on as they are. */
    internal fun converterGone() {
        config = config.withConvert2d(false)
    }

    /**
     * The window takes the picture's shape. Off for a picture that stands somewhere inside a window
     * which keeps its own, such as a video where it is on a web page.
     */
    var keepsWindowShape = true

    /** The frames are HDR (scRGB, PQ or HLG buffers), and the window is to be shown as such. */
    var hdr by mutableStateOf(false)

    /** The picture is in the app's own window ([PicoHost]), not in a screen window. */
    var hosted = false
        internal set

    private var hiddenTask = -1

    /** [hideApp] took the app's own window away, so its activity is stopped without meaning it. */
    val isAppHidden: Boolean
        get() = hiddenTask != -1

    /**
     * Takes the app's own window out of sight for as long as the screen is up. PICO OS keeps it
     * open behind the screen, where it looks like a second copy of the app.
     *
     * [activity] is stopped by this and has to keep working: see [Listener.onScreenVisible].
     * [close] brings the window back, and so does the viewer closing the screen.
     */
    fun hideApp(activity: Activity) {
        // The picture is in that very window.
        if (hosted) return
        if (detached || isAppHidden) return
        val task = activity.taskId
        // Set first: the activity is told to stop before the call returns on some systems.
        hiddenTask = task
        if (!activity.moveTaskToBack(true)) hiddenTask = -1
        Log.i(PicoStereo.TAG, "the app's own window is " + if (isAppHidden) "hidden" else "left as it is")
    }

    /** Brings back what [hideApp] took away. Main thread; nothing happens if it is in sight. */
    fun showApp() {
        val task = hiddenTask
        if (task == -1) return
        hiddenTask = -1
        val manager = appContext.getSystemService(ActivityManager::class.java) ?: return
        // By its number: PICO OS no longer lists a hidden window among the app's tasks, and starting
        // the activity again would give it one more window.
        runCatching { manager.moveTaskToFront(task, 0) }
            .onFailure {
                // After the system's own close button nothing of the app is in sight, and Android
                // then refuses. The app's icon brings the window back (PicoStereo.OwnWindows).
                Log.i(PicoStereo.TAG, "the app's own window stays hidden until its icon is used")
            }
    }

    internal fun windowVisible(visible: Boolean) {
        if (detached) return
        runCatching { listener.onScreenVisible(visible) }
            .onFailure { Log.w(PicoStereo.TAG, "onScreenVisible", it) }
    }

    /** Closes the screen window. The surface is taken away first. */
    fun close() {
        PicoStereo.runOnMain { showApp() }
        PicoStereo.runOnMain { detached = true }
        if (!inside) PicoStereo.close(appContext, this)
    }

    internal val isDetached
        get() = detached

    internal fun deliverSurface(surface: Surface, width: Int, height: Int) {
        if (!detached) listener.onSurfaceReady(surface, width, height)
    }

    internal fun surfaceLost() {
        runCatching { listener.onSurfaceLost() }
            .onFailure { Log.w(PicoStereo.TAG, "onSurfaceLost", it) }
    }

    internal fun converterFailed(reason: String): Boolean =
        runCatching { listener.onConverterFailed(reason) }.getOrDefault(false)

    /** The window is gone, or another owner took it. */
    internal fun detach(notify: Boolean) {
        if (detached) return
        showApp()
        detached = true
        if (notify) {
            runCatching { listener.onScreenClosed() }
                .onFailure { Log.w(PicoStereo.TAG, "onScreenClosed", it) }
        }
    }

    internal fun dispatchTouch(action: Int, x: Float, y: Float): Boolean =
        !detached && runCatching { listener.onTouch(action, x, y) }.getOrDefault(false)

    internal fun dispatchKey(event: KeyEvent): Boolean =
        !detached && runCatching { listener.onKeyEvent(event) }.getOrDefault(false)

    internal fun dispatchMotion(event: MotionEvent): Boolean =
        !detached && runCatching { listener.onMotionEvent(event) }.getOrDefault(false)

    internal fun dispatchText(text: CharSequence): Boolean =
        !detached && runCatching { listener.onText(text) }.getOrDefault(false)

    internal fun dispatchDeleteText(before: Int): Boolean =
        !detached && runCatching { listener.onDeleteText(before) }.getOrDefault(false)
}
