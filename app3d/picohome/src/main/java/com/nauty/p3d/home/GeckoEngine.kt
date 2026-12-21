package com.nauty.p3d.home

import android.app.Activity
import android.content.Context
import android.util.Log
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension

/**
 * Mozilla's Gecko, the engine of Firefox, carried by the app itself. It is a browser of its own and
 * says so, which is what Google asks of whoever wants to sign in.
 *
 * A session can be shown by a [GeckoView] or draw into any surface, so a video needs no detour: the
 * session is taken from the view and given the stereo screen's surface for as long as it is in
 * fullscreen.
 */
internal class GeckoEngine(private val activity: Activity, private val events: WebEngine.Events, mobile: Boolean) :
    WebEngine {
    private val session = GeckoSession(settings(mobile))
    private val page = PageView(activity)
    private var address = ""
    private var back = false
    private var forward = false
    private var fullscreen = false
    private var display: GeckoDisplay? = null

    /** The script in the page that runs ours; null on pages it is not let into. */
    private var bridge: WebExtension.Port? = null
    private val waiting = HashMap<Int, (String?) -> Unit>()
    private var lastCall = 0
    private var closed = false
    private var installingBridge = true
    private var pendingAddress: String? = null

    override val view: View
        get() = page

    init {
        // The window is one of PICO's, whose content a SurfaceView does not take part in.
        page.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
        session.scrollDelegate =
            object : GeckoSession.ScrollDelegate {
                override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) = events.onScroll()
            }
        session.contentDelegate =
            object : GeckoSession.ContentDelegate {
                override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                    if (fullscreen == fullScreen) return
                    fullscreen = fullScreen
                    if (fullScreen) events.onFullscreen() else events.onFullscreenLeft()
                }

                override fun onCrash(session: GeckoSession) = reopen("crashed")

                override fun onKill(session: GeckoSession) = reopen("was closed by the system")
            }
        session.progressDelegate =
            object : GeckoSession.ProgressDelegate {
                override fun onProgressChange(session: GeckoSession, progress: Int) =
                    events.onProgress(progress / 100f)

                override fun onPageStop(session: GeckoSession, success: Boolean) = events.onProgress(1f)
            }
        session.navigationDelegate =
            object : GeckoSession.NavigationDelegate {
                override fun onLocationChange(
                    session: GeckoSession,
                    url: String?,
                    permissions: List<GeckoSession.PermissionDelegate.ContentPermission>,
                    hasUserGesture: Boolean,
                ) {
                    address = url ?: return
                    note()
                }

                override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                    back = canGoBack
                    note()
                }

                override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                    forward = canGoForward
                    note()
                }

                /** Links for a new window open in this one. */
                override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                    session.loadUri(uri)
                    return null
                }
            }
        session.permissionDelegate =
            object : GeckoSession.PermissionDelegate {
                override fun onContentPermissionRequest(
                    session: GeckoSession,
                    permission: GeckoSession.PermissionDelegate.ContentPermission,
                ): GeckoResult<Int>? {
                    val allowed =
                        when (permission.permission) {
                            GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                            GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                            GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> true
                            else -> false
                        }
                    return GeckoResult.fromValue(
                        if (allowed) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                        else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                }
            }
        session.textInput.setDelegate(Keyboard(session.textInput.delegate))
        val runtime = runtime(activity)
        session.open(runtime)
        page.setSession(session)
        runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/gecko/bridge/", "bridge@depthflix")
            .accept({ extension -> bridgeReady(extension) }) {
                Log.w(TAG, "no script bridge", it)
                bridgeReady(null)
            }
    }

    // A document_start script connects just once. Register the delegate before the first navigation,
    // including after an extension upgrade. Browsing still works if installation fails.
    private fun bridgeReady(extension: WebExtension?) {
        if (closed) return
        installingBridge = false
        if (extension != null) listen(extension)
        pendingAddress?.let { session.loadUri(it) }
        pendingAddress = null
    }

    /**
     * PICO OS starts its keyboard only for a view that says it is being typed into, which a GeckoView
     * never says; and it looks at that with the first connection made after the keyboard was asked
     * for, while Gecko connects first and asks then.
     */
    private class PageView(context: Context) : GeckoView(context) {
        private var typing = false

        override fun onCreateInputConnection(info: EditorInfo): InputConnection? =
            super.onCreateInputConnection(info).also { typing = it != null }

        override fun onCheckIsTextEditor() = typing
    }

    /** Gecko's own handling of the keyboard, and the connection after it. See [PageView]. */
    private inner class Keyboard(private val own: GeckoSession.TextInputDelegate) :
        GeckoSession.TextInputDelegate {
        override fun showSoftInput(session: GeckoSession) {
            own.showSoftInput(session)
            val shown = session.textInput.view ?: return
            activity.getSystemService(InputMethodManager::class.java)?.restartInput(shown)
        }

        override fun hideSoftInput(session: GeckoSession) = own.hideSoftInput(session)

        override fun restartInput(session: GeckoSession, reason: Int) = own.restartInput(session, reason)

        override fun updateSelection(
            session: GeckoSession,
            selStart: Int,
            selEnd: Int,
            compositionStart: Int,
            compositionEnd: Int,
        ) = own.updateSelection(session, selStart, selEnd, compositionStart, compositionEnd)

        override fun updateExtractedText(
            session: GeckoSession,
            request: ExtractedTextRequest,
            text: ExtractedText,
        ) = own.updateExtractedText(session, request, text)

        override fun updateCursorAnchorInfo(session: GeckoSession, info: CursorAnchorInfo) =
            own.updateCursorAnchorInfo(session, info)
    }

    private fun note() = events.onAddress(address, back, forward)

    private fun reopen(why: String) {
        Log.w(TAG, "the page $why")
        disconnectBridge()
        if (closed) return
        if (fullscreen) {
            fullscreen = false
            events.onFullscreenLeft()
        }
        if (!session.isOpen) session.open(runtime(activity))
        if (address.isNotEmpty()) session.loadUri(address)
    }

    private fun disconnectBridge() {
        bridge = null
        val left = waiting.values.toList()
        waiting.clear()
        left.forEach { it(null) }
    }

    private fun listen(extension: WebExtension) =
        session.webExtensionController.setMessageDelegate(
            extension,
            object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    if (closed) return
                    disconnectBridge()
                    bridge = port
                    Log.i(TAG, "Gecko media bridge connected")
                    port.setDelegate(
                        object : WebExtension.PortDelegate {
                            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                                val answer = message as? JSONObject ?: return
                                waiting.remove(answer.optInt("id"))?.invoke(answer.optString("value", "null"))
                            }

                            override fun onDisconnect(port: WebExtension.Port) {
                                if (bridge !== port) return
                                disconnectBridge()
                            }
                        })
                }
            },
            "browser",
        )

    override fun load(address: String) {
        if (installingBridge) pendingAddress = address else session.loadUri(address)
    }

    override fun goBack() = session.goBack()

    override fun goForward() = session.goForward()

    override fun reload() = session.reload()

    override fun setMobile(mobile: Boolean) {
        session.settings.userAgentMode =
            if (mobile) GeckoSessionSettings.USER_AGENT_MODE_MOBILE else GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
        session.settings.viewportMode =
            if (mobile) GeckoSessionSettings.VIEWPORT_MODE_MOBILE else GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
        session.reload()
    }

    override fun setActive(active: Boolean) = session.setActive(active)

    override fun run(script: String, result: ((String?) -> Unit)?) =
        post(JSONObject().put("script", script), result)

    override fun findMedia(result: (String?) -> Unit) = post(JSONObject().put("findMedia", true), result)

    private fun post(message: JSONObject, result: ((String?) -> Unit)?) {
        val port = bridge
        if (port == null) {
            result?.invoke(null)
            return
        }
        val id = ++lastCall
        if (result != null) {
            waiting[id] = result
            page.postDelayed({ waiting.remove(id)?.invoke(null) }, 2_000)
        }
        try {
            port.postMessage(message.put("id", id))
        } catch (_: IllegalStateException) {
            waiting.remove(id)?.invoke(null)
        }
    }

    override fun showVideoOn(surface: Surface, width: Int, height: Int): String? =
        try {
            hideVideo()
            // The view tells the page it is hidden as it lets it go, and a hidden page leaves
            // fullscreen at once.
            session.sessionPictureInPicture.setKeepActive(true)
            page.releaseSession()
            session.sessionPictureInPicture.setKeepActive(false)
            val target = session.acquireDisplay()
            display = target
            target.surfaceChanged(GeckoDisplay.SurfaceInfo.Builder(surface).size(width, height).build())
            session.setActive(true)
            session.setFocused(true)
            Log.i(TAG, "Gecko draws the video into ${width}x$height")
            null
        } catch (e: Exception) {
            Log.e(TAG, "Gecko cannot draw the video", e)
            e.javaClass.simpleName
        }

    override fun hideVideo() {
        val target = display ?: return
        display = null
        runCatching { target.surfaceDestroyed() }.onFailure { Log.w(TAG, "letting go of the surface", it) }
        runCatching { session.releaseDisplay(target) }.onFailure { Log.w(TAG, "releasing the display", it) }
        if (!closed) page.setSession(session)
    }

    override fun leaveFullscreen() {
        hideVideo()
        if (fullscreen) {
            fullscreen = false
            session.exitFullScreen()
        }
    }

    override fun destroy() {
        closed = true
        hideVideo()
        bridge = null
        waiting.clear()
        page.releaseSession()
        (page.parent as? ViewGroup)?.removeView(page)
        session.close()
    }

    companion object {
        private const val TAG = "DepthFlixWeb"
        private var shared: GeckoRuntime? = null

        /** One for the whole process; it cannot be made twice. */
        private fun runtime(activity: Activity): GeckoRuntime =
            shared
                ?: GeckoRuntime.create(
                        activity.applicationContext,
                        GeckoRuntimeSettings.Builder()
                            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
                            .aboutConfigEnabled(false)
                            .build(),
                    )
                    .also { shared = it }

        private fun settings(mobile: Boolean) =
            GeckoSessionSettings.Builder()
                .userAgentMode(
                    if (mobile) GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                    else GeckoSessionSettings.USER_AGENT_MODE_DESKTOP)
                .viewportMode(
                    if (mobile) GeckoSessionSettings.VIEWPORT_MODE_MOBILE
                    else GeckoSessionSettings.VIEWPORT_MODE_DESKTOP)
                .suspendMediaWhenInactive(true)
                .build()
    }
}
