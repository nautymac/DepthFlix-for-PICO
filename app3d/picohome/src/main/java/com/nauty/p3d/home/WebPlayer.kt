package com.nauty.p3d.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.nautymac.picostereo.PicoButton
import com.nautymac.picostereo.PicoIcons
import com.nautymac.picostereo.PicoRow
import com.nautymac.picostereo.PicoScreen
import com.nautymac.picostereo.PicoStereo
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** How the two eyes' pictures are in the page's video. */
internal enum class WebLayout {
    /** Flat, and shown so. */
    FLAT,
    /** Flat, made into a pair by the headset's own converter. */
    CONVERT,
    SIDE_BY_SIDE,
    TOP_BOTTOM,
}

/**
 * The web page of the Online tab, and its video on the stereo screen. Main thread only.
 *
 * Pages are shown in the app's window as in any browser. When a video goes into fullscreen, by the
 * page's own button or by [watch], the window becomes the screen: the video is drawn into it for
 * each eye, with the same bar and panel under and beside it as a file has.
 */
internal class WebPlayer(private val activity: Activity, private val say: (String) -> Unit) {
    private val prefs by lazy { activity.getSharedPreferences("web", Context.MODE_PRIVATE) }
    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    private val pageSurface = PageSurface(activity)

    /** Made with the first page: it takes a moment, and many visits are for files only. */
    var webView by mutableStateOf<WebView?>(null)
        private set

    var url by mutableStateOf("")
        private set

    /** 0 to 1 while a page loads, 1 when there is nothing to wait for. */
    var progress by mutableFloatStateOf(1f)
        private set

    var canGoBack by mutableStateOf(false)
        private set

    var canGoForward by mutableStateOf(false)
        private set

    /** The page as a phone would get it. Most sites have their full player only for computers. */
    var mobile by mutableStateOf(false)
        private set

    /** The stereo screen while a video is on it. */
    var screen by mutableStateOf<PicoScreen?>(null)
        private set

    /** What the site would have written over its video. */
    var caption by mutableStateOf("")
        private set

    /** The label of the site's button that skips the intro, while it offers one. */
    var skip by mutableStateOf("")
        private set

    private var state = PlayerState()
    private var video: View? = null
    private var videoClosed: WebChromeClient.CustomViewCallback? = null
    private var watching: Job? = null
    private var menuJob: Job? = null
    private var mobileAgent = ""
    private var desktopAgent = ""
    private var engine = ""
    private var converterBroken = false

    private var layout = WebLayout.CONVERT
    private var depth = PicoScreen.DEPTH_MODERATE
    private var captionsOn = true

    private fun loadChoices() {
        mobile = prefs.getBoolean(KEY_MOBILE, false)
        depth =
            prefs.getInt(KEY_DEPTH, PicoScreen.DEPTH_MODERATE)
                .coerceIn(PicoScreen.DEPTH_SUBTLE, PicoScreen.DEPTH_STRONG)
        captionsOn = prefs.getBoolean(KEY_CAPTIONS, true)
    }

    // ---- pages --------------------------------------------------------------------------------

    /** Goes to an address, or searches when [input] is not one. */
    fun open(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val view = webView ?: createWebView().also { webView = it }
        view.onResume()
        view.loadUrl(addressOf(text))
    }

    /** Leaves the web altogether: the page is let go, the sign-ins stay. */
    fun close() {
        leaveScreen()
        val view = webView ?: return
        webView = null
        url = ""
        progress = 1f
        (view.parent as? ViewGroup)?.removeView(view)
        CookieManager.getInstance().flush()
        view.stopLoading()
        view.destroy()
    }

    fun goBack() {
        webView?.takeIf { it.canGoBack() }?.goBack()
    }

    fun goForward() {
        webView?.takeIf { it.canGoForward() }?.goForward()
    }

    fun reload() {
        webView?.reload()
    }

    fun toggleMobile() {
        mobile = !mobile
        prefs.edit().putBoolean(KEY_MOBILE, mobile).apply()
        webView?.run {
            introduce(settings)
            reload()
        }
    }

    /** Another tab, or nobody is looking: the page is not to go on playing. */
    fun pause() {
        if (screen != null) run(PageScripts.PAUSE)
        webView?.onPause()
        if (webView != null) CookieManager.getInstance().flush()
    }

    fun resume() {
        webView?.onResume()
    }

    fun destroy() {
        close()
        scope.cancel()
        main.removeCallbacksAndMessages(null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView {
        loadChoices()
        return WebView(activity).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                // Sign-in pages open as windows; they come in the place of the page instead.
                setSupportMultipleWindows(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            val own = settings.userAgentString ?: ""
            engine = Regex("Chrome/([0-9.]+)").find(own)?.groupValues?.get(1) ?: "120.0.0.0"
            mobileAgent = own.replace("; wv)", ")").replace(" Version/4.0", "")
            desktopAgent =
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Chrome/$engine Safari/537.36"
            introduce(settings)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = PageClient()
            webChromeClient = ChromeClient()
        }
    }

    /**
     * Tells sites what this is: a browser with Chromium inside. Left alone the view names the app
     * with every request, as a page shown within some other app would, and Google then refuses to
     * sign anyone in. The engine's name and version are the true ones; it does not pose as Chrome.
     */
    private fun introduce(settings: WebSettings) {
        settings.userAgentString = if (mobile) mobileAgent else desktopAgent
        val unnamed = WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)
        val hints = WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)
        Log.i(TAG, "engine $engine, can leave out the app's name: $unnamed, can set hints: $hints")
        if (unnamed) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
        if (hints) {
            val chromium =
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Chromium")
                    .setMajorVersion(engine.substringBefore('.'))
                    .setFullVersion(engine)
                    .build()
            WebSettingsCompat.setUserAgentMetadata(
                settings,
                UserAgentMetadata.Builder()
                    .setBrandVersionList(listOf(chromium))
                    .setFullVersion(engine)
                    .setPlatform(if (mobile) "Android" else "Linux")
                    .setMobile(mobile)
                    .build(),
            )
        }
    }

    private inner class PageClient : WebViewClient() {
        // Links that would open other apps go nowhere.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            request.url.scheme?.lowercase() !in WEB_SCHEMES

        override fun onPageStarted(view: WebView, pageUrl: String?, favicon: Bitmap?) =
            note(view, pageUrl)

        override fun onPageFinished(view: WebView, pageUrl: String?) = note(view, pageUrl)

        override fun doUpdateVisitedHistory(view: WebView, pageUrl: String?, isReload: Boolean) =
            note(view, pageUrl)

        private fun note(view: WebView, pageUrl: String?) {
            pageUrl?.let { url = it }
            canGoBack = view.canGoBack()
            canGoForward = view.canGoForward()
        }
    }

    private inner class ChromeClient : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress = newProgress / 100f
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (video != null) {
                callback.onCustomViewHidden()
                return
            }
            video = view
            videoClosed = callback
            openScreen()
        }

        override fun onHideCustomView() {
            videoClosed = null
            leaveScreen()
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            // Films are protected and the player asks for that; no page gets camera or microphone.
            val protectedMedia =
                request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
            if (protectedMedia.isEmpty()) request.deny()
            else request.grant(protectedMedia.toTypedArray())
        }
    }

    // ---- the stereo screen --------------------------------------------------------------------

    /** Puts the page's main video on the stereo screen. */
    fun watch() {
        val view = webView ?: return
        if (screen != null) return
        view.evaluateJavascript(PageScripts.ARM_FULLSCREEN) { raw ->
            val parts = (raw?.trim('"') ?: "").split(':')
            when (parts[0]) {
                // A page may go into fullscreen only while it is being tapped.
                "armed" -> {
                    tap(
                        view,
                        parts.getOrNull(1)?.toFloatOrNull() ?: .5f,
                        parts.getOrNull(2)?.toFloatOrNull() ?: .5f,
                    )
                    main.postDelayed({ if (screen == null) say(text(R.string.web_use_page_button)) }, 1800)
                }
                "novideo" -> say(text(R.string.web_no_video))
                else -> say(text(R.string.web_use_page_button))
            }
        }
    }

    private fun tap(view: WebView, x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, at: Long) {
            val e =
                MotionEvent.obtain(
                    down,
                    at,
                    action,
                    view.width * x.coerceIn(.05f, .95f),
                    view.height * y.coerceIn(.05f, .95f),
                    0,
                )
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            view.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, down)
        main.postDelayed(
            { if (webView === view) send(MotionEvent.ACTION_UP, SystemClock.uptimeMillis()) }, 60)
    }

    private fun config() =
        PicoScreen.Config(
            FRAME_W,
            FRAME_H,
            FRAME_W.toFloat() / FRAME_H,
            when (layout) {
                WebLayout.SIDE_BY_SIDE -> PicoScreen.LAYOUT_SBS
                WebLayout.TOP_BOTTOM -> PicoScreen.LAYOUT_TB
                else -> PicoScreen.LAYOUT_MONO
            },
            layout == WebLayout.CONVERT,
            true,
            60f,
        )

    private fun openScreen() {
        state = PlayerState()
        converterBroken = false
        // A pair of pictures is a matter of the one video; the next is most likely flat again.
        layout = if (prefs.getBoolean(KEY_FLAT, false)) WebLayout.FLAT else WebLayout.CONVERT
        val opened = PicoStereo.openInside(activity, config(), ScreenEvents())
        opened.setDepth(depth)
        screen = opened
        updateBar()
        watching = scope.launch { follow() }
    }

    /** Back to the page, with the video going on in it. */
    fun leaveScreen() {
        val closing = screen ?: return
        screen = null
        watching?.cancel()
        menuJob?.cancel()
        caption = ""
        skip = ""
        pageSurface.dismiss()
        video = null
        closing.close()
        videoClosed?.let { callback ->
            videoClosed = null
            run(PageScripts.EXIT_FULLSCREEN)
            runCatching { callback.onCustomViewHidden() }
        }
    }

    private inner class ScreenEvents : PicoScreen.Listener {
        private var downX = 0f
        private var downY = 0f

        override fun onSurfaceReady(surface: Surface, width: Int, height: Int) {
            val view = video ?: return
            pageSurface.show(view, surface, width, height)?.let { say(it) }
        }

        override fun onSurfaceLost() = pageSurface.dismiss()

        override fun onScreenClosed() = leaveScreen()

        override fun onScreenVisible(visible: Boolean) = Unit

        override fun onConverterFailed(reason: String): Boolean {
            Log.w(TAG, "no 2D to 3D: $reason")
            converterBroken = true
            screen?.showMessage(text(R.string.web_no_converter))
            return true
        }

        override fun onTouch(action: Int, x: Float, y: Float): Boolean {
            if (action == MotionEvent.ACTION_DOWN) {
                downX = x
                downY = y
            } else if (action == MotionEvent.ACTION_UP && abs(x - downX) < TAP && abs(y - downY) < TAP) {
                screen?.toggleBar()
                // Prime Video has its title and buttons on the page only now and then.
                if (state.prime) run(PageScripts.PRIME_WAKE)
            }
            return true
        }

        override fun onKeyEvent(event: KeyEvent) = false

        override fun onMotionEvent(event: MotionEvent) = false

        override fun onText(text: CharSequence) = false

        override fun onDeleteText(before: Int) = false
    }

    /** Keeps the bar, the subtitles and the skip button in step with the page. */
    private suspend fun follow() {
        var rounds = 0
        while (scope.isActive) {
            val now = PlayerJson.state(js(PageScripts.STATE), state)
            val shown = screen ?: return
            if (now != null) {
                // A live stream has no length; it has no timeline either.
                shown.setTimeline(
                    (now.positionSeconds * 1000).toLong(),
                    (now.durationSeconds * 1000).toLong(),
                ) { at ->
                    run(PageScripts.seekTo(at / 1000f))
                }
                caption = if (captionsOn) now.caption else ""
                skip = now.skip
                val before = state
                state = now
                if (before.lasting() != now.lasting()) updateBar()
                if (now.title.isNotEmpty() && now.title != before.title) shown.showMessage(now.title)
                // The title is there once the page's own controls have been.
                if (now.prime && rounds == 0) run(PageScripts.PRIME_WAKE)
                rounds++
            }
            delay(POLL_MS)
        }
    }

    // ---- the bar and the panel ----------------------------------------------------------------

    private fun text(id: Int) = activity.getString(id)

    private fun updateBar() {
        val shown = screen ?: return
        val left =
            listOf(
                PicoButton(PicoIcons.BACK, text(R.string.web_to_page), true, ::leaveScreen),
                PicoButton(
                    PicoIcons.REWIND,
                    text(R.string.web_back_10),
                    false,
                    { run(PageScripts.seekBy(-10)) },
                    false,
                    true,
                ),
                PicoButton(
                    if (state.paused) PicoIcons.PLAY else PicoIcons.PAUSE,
                    text(if (state.paused) R.string.web_play else R.string.web_pause),
                    false,
                    { run(PageScripts.TOGGLE_PLAY) },
                ),
                PicoButton(
                    PicoIcons.FORWARD,
                    text(R.string.web_forward_10),
                    false,
                    { run(PageScripts.seekBy(10)) },
                    false,
                    true,
                ),
            )
        val right = mutableListOf<PicoButton>()
        if (state.hasNext) {
            right += PicoButton(PicoIcons.NEXT, text(R.string.web_next), false, ::nextEpisode)
        }
        if (state.prime) {
            right +=
                PicoButton(PicoIcons.SUBTITLES, text(R.string.web_subtitles), false, {
                    openMenu(PlayerMenu.SUBTITLES)
                })
            right +=
                PicoButton(R.drawable.home_sound, text(R.string.web_audio), false, {
                    openMenu(PlayerMenu.AUDIO)
                })
        }
        right +=
            PicoButton(PicoIcons.SETTINGS, text(R.string.web_settings), true, {
                if (shown.isPanelOpen) shown.closePanel() else showSettings()
            })
        shown.setBar(PicoScreen.BAR_AUTO_HIDE, left, right)
        shown.holdBar(state.paused)
    }

    private fun showSettings() {
        val shown = screen ?: return
        menuJob?.cancel()
        val rows = mutableListOf<PicoRow>()
        rows += PicoRow.header(text(R.string.web_3d))
        rows += layoutRow(WebLayout.CONVERT, R.string.web_layout_convert, R.string.web_layout_convert_when)
        if (layout == WebLayout.CONVERT && !converterBroken) {
            rows +=
                PicoRow.stepper(
                    text(R.string.web_depth), text(DEPTH_NAMES[depth - 1]), { turnDepth(-1) }, { turnDepth(1) })
        }
        rows += layoutRow(WebLayout.SIDE_BY_SIDE, R.string.web_layout_sbs, 0)
        rows += layoutRow(WebLayout.TOP_BOTTOM, R.string.web_layout_tb, 0)
        rows += layoutRow(WebLayout.FLAT, R.string.web_layout_flat, 0)
        rows += PicoRow.header(text(R.string.web_playback))
        if (state.prime) {
            PlayerMenu.entries.forEach { menu ->
                rows += PicoRow.action(menuName(menu), "") { openMenu(menu) }
            }
        } else {
            rows += PicoRow.action(text(R.string.web_speed), "", ::showSpeeds)
        }
        rows +=
            PicoRow.toggle(text(R.string.web_captions), captionsOn) {
                captionsOn = !captionsOn
                prefs.edit().putBoolean(KEY_CAPTIONS, captionsOn).apply()
                showSettings()
            }
        rows += PicoRow.header(text(R.string.web_screen))
        rows += PicoRow.stepper(text(R.string.web_size), shown.sizeText, { resize(-1) }, { resize(1) })
        shown.showPanel(text(R.string.web_settings), rows, null)
    }

    private fun resize(steps: Int) {
        screen?.changeSize(steps)
        showSettings()
    }

    private fun layoutRow(wanted: WebLayout, label: Int, hint: Int) =
        PicoRow.option(text(label), if (hint == 0) "" else text(hint), layout == wanted) { choose(wanted) }

    private fun choose(wanted: WebLayout) {
        val shown = screen ?: return
        val rebuild = layout == WebLayout.CONVERT || wanted == WebLayout.CONVERT
        layout = wanted
        if (wanted == WebLayout.FLAT || wanted == WebLayout.CONVERT) {
            prefs.edit().putBoolean(KEY_FLAT, wanted == WebLayout.FLAT).apply()
        }
        converterBroken = false
        if (rebuild) shown.reconfigure(config()) else shown.setLayout(config().layout)
        showSettings()
    }

    private fun turnDepth(steps: Int) {
        depth = (depth + steps).coerceIn(PicoScreen.DEPTH_SUBTLE, PicoScreen.DEPTH_STRONG)
        prefs.edit().putInt(KEY_DEPTH, depth).apply()
        screen?.setDepth(depth)
        showSettings()
    }

    private fun showSpeeds() {
        scope.launch {
            val now = js(PageScripts.SPEED)?.toFloatOrNull() ?: 1f
            val rows =
                SPEEDS.map { rate ->
                    PicoRow.option("${rate}x", abs(rate - now) < .01f) {
                        run(PageScripts.setSpeed(rate))
                        showSpeeds()
                    }
                }
            screen?.showPanel(text(R.string.web_speed), rows) { showSettings() }
        }
    }

    // ---- Prime Video's own settings -----------------------------------------------------------

    private fun menuName(menu: PlayerMenu) =
        text(
            when (menu) {
                PlayerMenu.SUBTITLES -> R.string.web_subtitles
                PlayerMenu.AUDIO -> R.string.web_audio
                PlayerMenu.SPEED -> R.string.web_speed
                PlayerMenu.QUALITY -> R.string.web_quality
            })

    private fun openMenu(menu: PlayerMenu) {
        val shown = screen ?: return
        menuJob?.cancel()
        shown.showPanel(menuName(menu), listOf(PicoRow.text(text(R.string.web_loading))), ::showSettings)
        menuJob = scope.launch { showMenu(menu, loadMenu(menu)) }
    }

    private fun showMenu(menu: PlayerMenu, choices: List<PlayerChoice>) {
        val shown = screen ?: return
        val rows =
            if (choices.isEmpty()) listOf(PicoRow.text(text(R.string.web_nothing_to_pick)))
            else choices.map { c -> PicoRow.option(c.label, c.detail, c.selected) { pick(menu, c) } }
        shown.showPanel(menuName(menu), rows, ::showSettings)
    }

    private fun pick(menu: PlayerMenu, choice: PlayerChoice) {
        menuJob?.cancel()
        menuJob =
            scope.launch {
                // The page may have put its settings away in the meantime.
                if (js(PageScripts.primePick(choice.key)) != "true") {
                    loadMenu(menu)
                    js(PageScripts.primePick(choice.key))
                }
                delay(400)
                js(PageScripts.PRIME_WAKE)
                val now = PlayerJson.choices(js(PageScripts.PRIME_READ))
                showMenu(menu, now.ifEmpty { loadMenu(menu) })
            }
    }

    /** Opens one page of the site's settings, unseen behind the video, and reads what is on it. */
    private suspend fun loadMenu(menu: PlayerMenu): List<PlayerChoice> {
        for (i in 0 until 4) {
            js(PageScripts.PRIME_WAKE)
            if (js(PageScripts.PRIME_CLOSE) != "true") break
            delay(350)
        }
        waitFor { js(PageScripts.PRIME_WAKE) == "true" }
        js(PageScripts.clickId(PageScripts.PRIME_SETTINGS))
        waitFor { js(PageScripts.clickId(PageScripts.primeMenu(menu))) == "true" }
        var found = emptyList<PlayerChoice>()
        waitFor {
            found = PlayerJson.choices(js(PageScripts.PRIME_READ))
            found.isNotEmpty()
        }
        return found
    }

    private suspend fun waitFor(done: suspend () -> Boolean) {
        repeat(8) {
            if (done()) return
            delay(250)
        }
    }

    private fun nextEpisode() {
        scope.launch {
            waitFor { js(PageScripts.PRIME_WAKE) == "true" }
            js(PageScripts.clickId(PageScripts.PRIME_NEXT))
        }
    }

    fun skipIntro() = run(PageScripts.CLICK_SKIP)

    // ---- scripts ------------------------------------------------------------------------------

    private fun run(script: String) {
        webView?.evaluateJavascript(script, null)
    }

    private suspend fun js(script: String): String? =
        suspendCancellableCoroutine { waiting ->
            val view = webView
            if (view == null) waiting.resume(null)
            else view.evaluateJavascript(script) { if (waiting.isActive) waiting.resume(it) }
        }

    companion object {
        private const val TAG = "DepthFlixWeb"
        private const val FRAME_W = 1920
        private const val FRAME_H = 1080
        private const val POLL_MS = 300L
        private const val TAP = .02f
        private const val KEY_MOBILE = "mobile"
        private const val KEY_FLAT = "flat"
        private const val KEY_DEPTH = "depth"
        private const val KEY_CAPTIONS = "captions"
        private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
        private val DEPTH_NAMES =
            listOf(R.string.web_depth_subtle, R.string.web_depth_moderate, R.string.web_depth_strong)
        private val WEB_SCHEMES = setOf("http", "https", "about", "data", "blob", "javascript", "file")

        internal fun addressOf(text: String): String =
            when {
                text.contains("://") || text.startsWith("about:") -> text
                !text.contains(' ') && Regex("[^.\\s]\\.[^.\\s]{2,}").containsMatchIn(text) ->
                    "https://$text"
                else -> "https://www.google.com/search?q=" + URLEncoder.encode(text, "UTF-8")
            }
    }
}
