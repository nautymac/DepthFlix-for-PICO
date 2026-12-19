package com.nautymac.picostereo

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.platform.containers.openWindowContainer
import com.pico.spatial.ui.platform.stub.delegate.SpatialActivityDelegate
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import java.lang.ref.WeakReference

/**
 * An app's own activity in a window the Spatial SDK looks after, with the stereo picture inside
 * it: one window where there were two.
 *
 * PICO OS gives an activity that an app starts by itself a plain window. Such a window cannot be
 * told to keep its shape, and a second window for the picture leaves the first to be hidden,
 * which PICO OS undoes behind the app's back: after the task list the hidden window stands in
 * the room again with its last picture. A window opened through the SDK has neither trouble, so
 * the activity opens itself anew that way ([passOn]) and shows its own views in it
 * ([setContent]). [PicoStereo.open] then puts the picture into this window.
 *
 * Name the activity in [PicoStereo.install]. Then, in it:
 * ```
 * override fun onCreate(state: Bundle?) {
 *     if (PicoHost.passOn(this)) { super.onCreate(null); finish(); return }   // and nothing in onDestroy
 *     super.onCreate(state)
 *     ...
 *     if (!PicoHost.setContent(this, root)) setContentView(root)
 * }
 * override fun onNewIntent(intent: Intent) { val intent = PicoHost.unwrap(intent); ... }
 * ```
 */
object PicoHost {
    internal const val CONTAINER_ID = "PicoStereoHost"
    private const val CONTAINER_TAG = "host"

    /** PICO OS puts what [openWindowContainer] was given into this one extra. */
    private const val CARRIED = "pico_os_extra_data_bundle"
    private const val ACTION = "picostereo.host.action"
    private const val DATA = "picostereo.host.data"

    /** The activity class named in [PicoStereo.install]; null where there is none. */
    internal var hostClass: Class<out ComponentActivity>? = null

    private var host = WeakReference<ComponentActivity>(null)
    private var delegate: Lazy<SpatialActivityDelegate>? = null
    private var background: Drawable? = null

    /** What the activity would have given to setContentView. */
    internal var root by mutableStateOf<View?>(null)
        private set

    /** The activity that holds the window now; null if the app's own is a plain one. */
    internal val active: ComponentActivity?
        get() = host.get()?.takeIf { root != null && !it.isFinishing && !it.isDestroyed }

    /** The activity in the SDK's window now, if any. */
    @JvmStatic
    fun current(): ComponentActivity? = active

    /**
     * [intent] as if it had come through the SDK's window: for handing a new one straight to the
     * activity that is in it already (then recreated), rather than asking PICO OS for the window
     * again, which replaced that activity and then closed the window.
     */
    @JvmStatic
    fun asHosted(intent: Intent): Intent = Intent(intent).putExtra(CARRIED, Bundle.EMPTY)

    /** Whether [activity] came up in the SDK's window. */
    @JvmStatic
    fun isHosted(activity: ComponentActivity): Boolean = activity.intent?.hasExtra(CARRIED) == true

    /**
     * First thing in onCreate, before super.onCreate. True: this instance was started the plain
     * way and has asked for the SDK's window instead; it must finish at once and do nothing more,
     * in onDestroy either. False: carry on, in the SDK's window or (where that is not to be had)
     * in the plain one, with [ComponentActivity.getIntent] as the app sent it.
     */
    @JvmStatic
    fun passOn(activity: ComponentActivity): Boolean {
        val intent = activity.intent ?: return false
        if (intent.hasExtra(CARRIED)) {
            activity.intent = unwrap(intent)
            return false
        }
        if (hostClass != activity.javaClass) return false
        val carry = Bundle(intent.extras ?: Bundle.EMPTY)
        intent.action?.let { carry.putString(ACTION, it) }
        intent.dataString?.let { carry.putString(DATA, it) }
        val asked =
            runCatching { activity.applicationContext.openWindowContainer(CONTAINER_ID, CONTAINER_TAG, carry) }
                .onFailure { Log.w(PicoStereo.TAG, "the SDK's window for ${activity.javaClass.simpleName}", it) }
                .isSuccess
        Log.i(PicoStereo.TAG, "host: ${activity.javaClass.simpleName} " + if (asked) "passed on to the SDK's window" else "stays in a plain window")
        return asked
    }

    /**
     * The intent as the app sent it, from one that came through the SDK's window (as onNewIntent
     * gets it when the activity is started again while it is up). Others come back as they are.
     */
    @JvmStatic
    fun unwrap(intent: Intent): Intent {
        @Suppress("DEPRECATION")
        val carried = intent.extras?.get(CARRIED) as? Bundle ?: return intent
        // Unwrapped before: only the marker is left of it.
        if (carried.isEmpty) return intent
        val plain = Intent(intent)
        plain.replaceExtras(Bundle(carried).apply { remove(ACTION); remove(DATA) })
        // The marker stays, for isHosted.
        plain.putExtra(CARRIED, Bundle.EMPTY)
        plain.action = carried.getString(ACTION)
        carried.getString(DATA)?.let { plain.data = android.net.Uri.parse(it) }
        return plain
    }

    /**
     * In place of setContentView. False where the activity is in a plain window: call
     * setContentView then.
     */
    @JvmStatic
    fun setContent(activity: ComponentActivity, view: View): Boolean {
        if (!isHosted(activity)) return false
        val made = activity.spatialActivityDelegate()
        val shown =
            runCatching {
                    host = WeakReference(activity)
                    delegate = made
                    background = activity.window.decorView.background
                    root = view
                    made.value.setSpatialContent()
                }
                .onFailure {
                    Log.w(PicoStereo.TAG, "host: the SDK's window would not take the content", it)
                    root = null
                    host = WeakReference(null)
                }
                .isSuccess
        if (shown) Log.i(PicoStereo.TAG, "host: ${activity.javaClass.simpleName} is in the SDK's window")
        return shown
    }

    /** The activity is going: its views are no longer the window's. Safe to call for any activity. */
    @JvmStatic
    fun release(activity: ComponentActivity) {
        if (host.get() !== activity) return
        ScreenHub.current?.takeIf { it.hosted }?.let { screen ->
            ScreenHub.current = null
            screen.detach(notify = true)
        }
        root = null
        delegate = null
        host = WeakReference(null)
    }

    /** With the picture up nothing of the window itself is to be seen; without it, it is the app's own again. */
    internal fun pictureShown(shown: Boolean) {
        val activity = host.get() ?: return
        activity.window.setBackgroundDrawable(if (shown) ColorDrawable(Color.TRANSPARENT) else background)
    }
}

/** The host window's content: the activity's own views, and in their place the picture while there is one. */
@Composable
internal fun HostRoot() {
    val own = PicoHost.root
    val screen = ScreenHub.current?.takeIf { it.hosted }
    Box(Modifier.fillMaxSize()) {
        if (own != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { _ ->
                    (own.parent as? ViewGroup)?.removeView(own)
                    own
                },
                // Out of sight under the picture: what it draws would show at the picture's edges.
                update = { it.visibility = if (screen != null) View.INVISIBLE else View.VISIBLE },
            )
        }
        if (screen != null) {
            DisposableEffect(screen) {
                PicoHost.pictureShown(true)
                onDispose { PicoHost.pictureShown(false) }
            }
            ScreenRoot()
        }
    }
}
