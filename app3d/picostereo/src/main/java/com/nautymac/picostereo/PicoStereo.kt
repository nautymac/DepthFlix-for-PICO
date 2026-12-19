package com.nautymac.picostereo

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.launch
import com.pico.spatial.ui.platform.containers.closeWindowContainer
import com.pico.spatial.ui.platform.containers.openWindowContainer
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction

/**
 * The stereo screen of a PICO headset, for an app that is otherwise an ordinary Android app.
 *
 * The app keeps its own activities, which PICO OS shows as flat windows. What it gains here is
 * one more window, the screen: a panel that takes a video [android.view.Surface] and shows the
 * left and right halves of each frame to the matching eye. The app decodes or draws into that
 * surface exactly as it would into a SurfaceView. Nothing is captured from the display.
 *
 * Call [install] once from Application.onCreate, then [open] when there is something to show.
 */
object PicoStereo {
    internal const val TAG = "PicoStereo"
    internal const val CONTAINER_ID = "PicoStereoScreen"
    private const val CONTAINER_TAG = "screen"
    private const val REPLACE_MS = 900L

    private val main = Handler(Looper.getMainLooper())

    /** The width the window is registered with; later changes go through [PicoScreen.changeSize]. */
    internal var startWidth = ScreenSize.DEFAULT
        private set

    /**
     * Registers the screen window with PICO OS. It opens only when [open] is called.
     *
     * @param more the windows the app has of its own; an app registers all of them at once
     */
    @JvmStatic
    @JvmOverloads
    fun install(app: Application, more: ((SpatialAppScope) -> Unit)? = null) = install(app, null, more)

    /**
     * The same, and [host] (see [PicoHost]) becomes the activity of a window of the SDK's, in which
     * the picture is then shown instead of in a window of its own.
     */
    @JvmStatic
    fun install(
        app: Application,
        host: Class<out androidx.activity.ComponentActivity>?,
        more: ((SpatialAppScope) -> Unit)?,
    ) {
        PicoHost.hostClass = host
        startWidth = ScreenSize.load(app)
        PicoAssistant.watch(app)
        app.launch {
            more?.invoke(this)
            picoStereoApp(this)
        }
        app.registerActivityLifecycleCallbacks(OwnWindows)
        Log.i(TAG, "stereo screen registered")
    }

    /**
     * Opens the screen (or takes over the one already open) for one stream or one video.
     * Main thread. The surface arrives through [PicoScreen.Listener.onSurfaceReady].
     */
    @JvmStatic
    fun open(context: Context, config: PicoScreen.Config, listener: PicoScreen.Listener): PicoScreen {
        check(Looper.myLooper() == Looper.getMainLooper()) { "PicoStereo.open: main thread only" }
        val screen = PicoScreen(context.applicationContext, config, listener)
        ScreenHub.current?.let { previous ->
            Log.i(TAG, "replacing the screen's previous owner")
            previous.detach(notify = true)
        }
        if (PicoHost.active != null) {
            // The app's own window is one of the SDK's: the picture goes into it.
            screen.hosted = true
            ScreenHub.current = screen
            Log.i(TAG, "the picture goes into the app's own window: $config")
            return screen
        }
        ScreenHub.current = screen
        Log.i(TAG, "opening the stereo screen: $config")
        show(context)
        return screen
    }

    /**
     * A screen inside a window the app already has, for a picture that only lives as long as that
     * window is in sight, such as a web page's. Put [PicoScreenInside] in that window; it has the
     * same bar, panel, size and converter as the window [open] opens.
     */
    @JvmStatic
    fun openInside(context: Context, config: PicoScreen.Config, listener: PicoScreen.Listener): PicoScreen {
        check(Looper.myLooper() == Looper.getMainLooper()) { "PicoStereo.openInside: main thread only" }
        Log.i(TAG, "a stereo screen inside the app's window: $config")
        return PicoScreen(context.applicationContext, config, listener, inside = true)
    }

    /** Closes the screen if [screen] still owns it. Safe from any thread and more than once. */
    internal fun close(context: Context, screen: PicoScreen) {
        main.post {
            if (ScreenHub.current !== screen) return@post
            ScreenHub.current = null
            if (screen.hosted) {
                Log.i(TAG, "the picture is out of the app's own window")
                return@post
            }
            val window = PicoScreenActivity.current
            folded = OwnWindows.any && window?.moveTaskToBack(true) == true
            Log.i(TAG, "the screen is " + if (folded) "folded away" else "closed")
            if (!folded) closeWindow(context)
        }
    }

    /**
     * The window is still there, out of sight, waiting for the next picture. Closed and opened
     * again it would be back where PICO OS puts new windows, not where the viewer had moved it:
     * an app can neither read nor set a window's place. (The SDK's own minimize works only in Full
     * Space.)
     */
    private var folded = false

    /** A window closed only to be opened in another place. */
    private var replacedWindow: Activity? = null

    private fun show(context: Context) {
        val window = PicoScreenActivity.current
        val unfolded =
            folded &&
                window != null &&
                runCatching {
                        context
                            .getSystemService(ActivityManager::class.java)
                            .moveTaskToFront(window.taskId, 0)
                    }
                    .onFailure { Log.w(TAG, "unfolding the screen", it) }
                    .isSuccess
        folded = false
        if (unfolded) Log.i(TAG, "the screen is unfolded where it was")
        else context.openWindowContainer(CONTAINER_ID, CONTAINER_TAG, null)
    }

    internal fun newPlace(context: Context, screen: PicoScreen) {
        if (ScreenHub.current !== screen) return
        // The app's own window is not this one's to close and open.
        if (screen.hosted) return
        replacedWindow = PicoScreenActivity.current
        closeWindow(context)
        // PICO OS takes a moment over closing; opened at once it would be the old window again.
        main.postDelayed({ if (ScreenHub.current === screen) show(context) }, REPLACE_MS)
    }

    internal fun isBeingReplaced(window: Activity) = replacedWindow === window

    /** True once for a window that goes away only to come back elsewhere. */
    internal fun replaced(window: Activity): Boolean {
        folded = false
        if (replacedWindow !== window) return false
        replacedWindow = null
        return true
    }

    private fun closeWindow(context: Context) {
        folded = false
        runCatching { context.closeWindowContainer(CONTAINER_ID, CONTAINER_TAG) }
            .onFailure { Log.w(TAG, "closing the stereo screen", it) }
    }

    /**
     * The app's own activities. Keeps the app to one window, and takes a folded screen away with
     * the last of them.
     */
    private object OwnWindows : Application.ActivityLifecycleCallbacks {
        private val activities = mutableListOf<Activity>()

        val any
            get() = activities.isNotEmpty()

        override fun onActivityCreated(activity: Activity, state: Bundle?) {
            if (activity is PicoScreenActivity) return
            val open =
                activities.firstOrNull {
                    it.javaClass == activity.javaClass &&
                        it.taskId != activity.taskId &&
                        !it.isFinishing
                }
            activities += activity
            if (open != null && activity.isTaskRoot && isFirst(activity)) keepOne(open, activity)
        }

        /** Whether the app's icon opens this activity. Others may well have windows of their own. */
        private fun isFirst(activity: Activity) =
            activity.packageManager.getLaunchIntentForPackage(activity.packageName)?.component ==
                activity.componentName

        /**
         * PICO OS answers the app's icon with one more window whenever the first is out of sight,
         * whatever the activity's launch mode says, and the windows pile up. What the viewer left
         * comes back instead: the picture if there is one, or else the app's window.
         */
        private fun keepOne(open: Activity, new: Activity) {
            val plain = new.intent?.run { (action ?: Intent.ACTION_MAIN) == Intent.ACTION_MAIN && extras == null }
            val screen = PicoScreenActivity.current?.takeIf { ScreenHub.current != null }
            val back =
                plain != false &&
                    runCatching {
                            new.getSystemService(ActivityManager::class.java)
                                .moveTaskToFront((screen ?: open).taskId, 0)
                        }
                        .onFailure { Log.w(TAG, "going back to the open window", it) }
                        .isSuccess
            Log.i(TAG, "already open: " + if (back) "going back to it" else "the new window takes over")
            (if (back) new else open).finishAndRemoveTask()
        }

        override fun onActivityDestroyed(activity: Activity) {
            if (activity is PicoScreenActivity) return
            activities -= activity
            if (activities.isEmpty() && folded) closeWindow(activity.applicationContext)
        }

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    }

    internal fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}

/** Which [PicoScreen] the screen window is showing. Read by the window's content. */
internal object ScreenHub {
    var current by mutableStateOf<PicoScreen?>(null)
}

private fun picoStereoApp(scope: SpatialAppScope) =
    with(scope) {
        WindowContainer(
            id = PicoStereo.CONTAINER_ID,
            form = Form.Planar,
            // The window is the picture and nothing else. The bar hangs under its edge.
            defaultSize =
                WindowContainerSize(
                    width = PicoStereo.startWidth.dp,
                    height = (PicoStereo.startWidth * 9 / 16).dp,
                ),
            defaultResizeRestriction = ContainerResizeRestriction.UniformResizable,
            enableMaterialBackground = false,
            // Where PICO OS opens any window: straight ahead, in front of the app's own one.
            // Everything needed while watching is on the screen itself, so covering that
            // window is the point.
            placement = { Placement.none() },
            targetActivity = PicoScreenActivity::class.java,
        ) {
            ScreenRoot()
        }
        // The app's own activity, where it was named: see PicoHost.
        PicoHost.hostClass?.let { host ->
            WindowContainer(
                id = PicoHost.CONTAINER_ID,
                form = Form.Planar,
                defaultSize =
                    WindowContainerSize(
                        width = PicoStereo.startWidth.dp,
                        height = (PicoStereo.startWidth * 9 / 16).dp,
                    ),
                defaultResizeRestriction = ContainerResizeRestriction.UniformResizable,
                enableMaterialBackground = false,
                placement = { Placement.none() },
                targetActivity = host,
            ) {
                HostRoot()
            }
        }
    }
