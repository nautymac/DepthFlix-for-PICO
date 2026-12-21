package com.nauty.p3d.home

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    /** Made with the first page: it takes a moment, and many visits are for files only. */
    var page by mutableStateOf<WebEngine?>(null)
        private set

    var url by mutableStateOf("")
        private set

    /** Pages kept with the star, shown on the Online page. */
    val favorites = WebFavorites { prefs }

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
    private var watching: Job? = null
    private var menuJob: Job? = null
    private var converterBroken = false

    private var layout = WebLayout.CONVERT

    /** How deep the headset's 2D to 3D conversion goes: its own three steps. */
    var depth by mutableIntStateOf(PicoScreen.DEPTH_MODERATE)
        private set
    private var captionsOn = true

    /**
     * "Page 3D": the video being watched goes through the headset's 2D to 3D where it is on the page,
     * at its own size, without the page's text. It ends when the video leaves sight or is pinched.
     */
    var pageThreeD by mutableStateOf(false)
        private set

    /**
     * Where on the page the video or photo in 3D is, as parts of the page's visible size. For a video,
     * [picture] is the page as it was, shown while the page itself has nothing but the video; for a
     * photo, [photo] is its part of the page, which goes through the 2D to 3D in its place.
     */
    class InPage(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val picture: ImageBitmap?,
        val photo: android.graphics.Bitmap? = null,
    )

    /** The video or photo in 3D where it is on the page, while there is one. */
    var inPage by mutableStateOf<InPage?>(null)
        private set
    private var asked: InPage? = null
    private var looking: Job? = null
    private var paused = false
    private var touchedAt = 0L
    private var photoJob: Job? = null

    private fun loadChoices() {
        depth =
            prefs.getInt(KEY_DEPTH, PicoScreen.DEPTH_MODERATE)
                .coerceIn(PicoScreen.DEPTH_SUBTLE, PicoScreen.DEPTH_STRONG)
        captionsOn = prefs.getBoolean(KEY_CAPTIONS, true)
        pageThreeD = prefs.getBoolean(KEY_PAGE_3D, false)
    }

    // ---- pages --------------------------------------------------------------------------------

    /** Goes to an address, or searches when [input] is not one. */
    fun open(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val address = addressOf(text)
        // For trying things on the emulator, where Gecko does not run:
        // adb shell setprop log.tag.DepthFlixWebView DEBUG
        val gecko = wantsGecko(address) && !Log.isLoggable("DepthFlixWebView", Log.DEBUG)
        page?.let { if ((it is GeckoEngine) != gecko) close() }
        val engine = page ?: create(gecko).also { page = it }
        engine.setActive(true)
        engine.load(address)
        if (pageThreeD) lookForVideo()
    }

    // ---- page 3D ------------------------------------------------------------------------------

    fun togglePageThreeD() {
        pageThreeD = !pageThreeD
        prefs.edit().putBoolean(KEY_PAGE_3D, pageThreeD).apply()
        if (pageThreeD) {
            lookForVideo()
        } else {
            looking?.cancel()
            if (inPage != null) leaveScreen()
        }
    }

    /** The three steps of the conversion's depth, one after the other. */
    fun nextDepth() {
        depth = if (depth >= PicoScreen.DEPTH_STRONG) PicoScreen.DEPTH_SUBTLE else depth + 1
        prefs.edit().putInt(KEY_DEPTH, depth).apply()
        screen?.setDepth(depth)
    }

    fun depthName() = text(DEPTH_NAMES[depth - 1])

    /** Out of the 3D where it is, back to the page. It comes back once the page is left alone. */
    fun leaveInPage() {
        touchedAt = SystemClock.uptimeMillis()
        if (inPage != null) leaveScreen()
    }

    /** The page is touched: no 3D comes about while someone is at work on it. */
    fun touched() {
        touchedAt = SystemClock.uptimeMillis()
    }

    private fun lookForVideo() {
        if (looking?.isActive == true) return
        looking =
            scope.launch {
                while (isActive && pageThreeD && page != null) {
                    delay(LOOK_MS)
                    val idle = SystemClock.uptimeMillis() - touchedAt > LEFT_ALONE_MS
                    if (screen == null && asked == null && !paused && idle) tryInPage()
                    else if (inPage?.photo != null) followPhoto()
                }
            }
    }

    private fun place(raw: String?): Pair<String, List<Float>>? {
        val parts = (raw?.trim('"') ?: "").split(',')
        val n = parts.drop(1).mapNotNull { it.toFloatOrNull() }
        if (n.size < 4 || n[2] <= 0f || n[3] <= 0f) return null
        return parts[0] to n
    }

    private suspend fun tryInPage() {
        val (kind, n) = place(js(PageScripts.INPAGE_FIND)) ?: return
        val engine = page ?: return
        val shot = suspendCancellableCoroutine<android.graphics.Bitmap?> { waiting ->
            engine.snapshot { if (waiting.isActive) waiting.resume(it) }
        }
        if (screen != null || page !== engine || !pageThreeD) return
        if (kind == "img") {
            val photo = shot?.let { cut(it, n) } ?: return
            asked = InPage(n[0], n[1], n[2], n[3], null, photo)
            openScreen()
            return
        }
        val chosen = InPage(n[0], n[1], n[2], n[3], shot?.asImageBitmap())
        asked = chosen
        engine.run(PageScripts.USE_CHOSEN + PageScripts.ARM_FULLSCREEN) { result ->
            val parts = (result?.trim('"') ?: "").split(':')
            if (parts[0] != "armed") {
                asked = null
                return@run
            }
            tap(
                engine.view,
                parts.getOrNull(1)?.toFloatOrNull() ?: .5f,
                parts.getOrNull(2)?.toFloatOrNull() ?: .5f,
            )
            // No fullscreen for it: that video is passed over from now on.
            main.postDelayed({
                if (asked === chosen && screen == null) {
                    asked = null
                    run(PageScripts.INPAGE_SKIP)
                }
            }, 1800)
        }
    }

    private fun create(gecko: Boolean): WebEngine {
        loadChoices()
        Log.i(TAG, "pages by " + if (gecko) "Gecko" else "the WebView")
        return if (gecko) GeckoEngine(activity, PageEvents(), mobile)
        else WebViewEngine(activity, PageEvents(), mobile)
    }

    private inner class PageEvents : WebEngine.Events {
        override fun onAddress(url: String, canGoBack: Boolean, canGoForward: Boolean) {
            this@WebPlayer.url = url
            this@WebPlayer.canGoBack = canGoBack
            this@WebPlayer.canGoForward = canGoForward
        }

        override fun onProgress(progress: Float) {
            this@WebPlayer.progress = progress
        }

        override fun onFullscreen() = openScreen()

        override fun onFullscreenLeft() = leaveScreen()
    }

    /** Leaves the web altogether: the page is let go, the sign-ins stay. */
    fun close() {
        leaveScreen()
        val engine = page ?: return
        page = null
        url = ""
        progress = 1f
        canGoBack = false
        canGoForward = false
        engine.destroy()
    }

    fun goBack() {
        page?.goBack()
    }

    fun goForward() {
        page?.goForward()
    }

    fun reload() {
        page?.reload()
    }

    fun toggleMobile() {
        mobile = !mobile
        page?.setMobile(mobile)
        favorites.seenAs(url, mobile)
    }

    /** A kept page: as the phone's or the computer's page, the way it was kept. */
    fun open(input: String, asPhone: Boolean) {
        if (mobile != asPhone) {
            mobile = asPhone
            page?.setMobile(asPhone)
        }
        open(input)
    }

    /** Another tab, or nobody is looking: the page is not to go on playing. */
    /** The photo's part of the page as it is seen; even sizes, which the converter wants. */
    private fun cut(page: android.graphics.Bitmap, n: List<Float>): android.graphics.Bitmap? {
        val x = (n[0] * page.width).toInt().coerceIn(0, page.width - 2)
        val y = (n[1] * page.height).toInt().coerceIn(0, page.height - 2)
        val w = ((n[2] * page.width).toInt().coerceAtMost(page.width - x)) / 2 * 2
        val h = ((n[3] * page.height).toInt().coerceAtMost(page.height - y)) / 2 * 2
        if (w < 64 || h < 64) return null
        return runCatching { android.graphics.Bitmap.createBitmap(page, x, y, w, h) }.getOrNull()
    }

    /** A photo in 3D stays only while it stays where it is: the page may be scrolled by a stick. */
    private suspend fun followPhoto() {
        val shown = inPage ?: return
        val now = place(js(PageScripts.INPAGE_WHERE))?.second
        if (inPage !== shown) return
        val moved =
            now == null ||
                abs(now[0] - shown.left) > .01f ||
                abs(now[1] - shown.top) > .01f ||
                abs(now[2] - shown.width) > .01f
        if (moved) leaveScreen()
    }

    /** The photo, over and over: the converter works on a stream of frames. */
    private fun drawPhoto(surface: Surface, photo: android.graphics.Bitmap) {
        photoJob?.cancel()
        photoJob =
            scope.launch {
                while (isActive && surface.isValid) {
                    runCatching {
                        val canvas = surface.lockHardwareCanvas()
                        try {
                            canvas.drawColor(android.graphics.Color.BLACK)
                            canvas.drawBitmap(photo, 0f, 0f, null)
                        } finally {
                            surface.unlockCanvasAndPost(canvas)
                        }
                    }
                    delay(PHOTO_MS)
                }
            }
    }

    fun pause() {
        paused = true
        if (inPage != null) leaveScreen()
        if (screen != null) run(PageScripts.PAUSE)
        page?.setActive(false)
    }

    fun resume() {
        paused = false
        page?.setActive(true)
    }

    fun destroy() {
        close()
        scope.cancel()
        main.removeCallbacksAndMessages(null)
    }

    // ---- the stereo screen --------------------------------------------------------------------

    /** Puts the page's main video on the stereo screen. */
    fun watch() {
        val engine = page ?: return
        if (screen != null) leaveScreen()
        asked = null
        engine.run(PageScripts.ARM_FULLSCREEN) { raw ->
            val parts = (raw?.trim('"') ?: "").split(':')
            when (parts[0]) {
                // A page may go into fullscreen only while it is being tapped.
                "armed" -> {
                    tap(
                        engine.view,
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

    private fun tap(view: View, x: Float, y: Float) {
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
            { if (page?.view === view) send(MotionEvent.ACTION_UP, SystemClock.uptimeMillis()) }, 60)
    }

    private fun config(): PicoScreen.Config {
        // Where it is on the page: the picture has the shape it has there.
        val place = inPage ?: asked
        place?.photo?.let { photo ->
            return PicoScreen.Config(
                photo.width, photo.height, photo.width.toFloat() / photo.height,
                PicoScreen.LAYOUT_MONO, true, true, 30f)
        }
        val view = page?.view
        val aspect =
            if (place != null && view != null && view.height > 0)
                (place.width * view.width / (place.height * view.height)).coerceIn(.3f, 4f)
            else FRAME_W.toFloat() / FRAME_H
        val high = (FRAME_W / aspect).toInt().coerceIn(240, 2160) / 2 * 2
        return PicoScreen.Config(
            FRAME_W,
            high,
            aspect,
            when (layout) {
                WebLayout.SIDE_BY_SIDE -> PicoScreen.LAYOUT_SBS
                WebLayout.TOP_BOTTOM -> PicoScreen.LAYOUT_TB
                else -> PicoScreen.LAYOUT_MONO
            },
            layout == WebLayout.CONVERT || inPage != null || asked != null,
            true,
            60f,
        )
    }

    private fun openScreen() {
        if (screen != null) return
        // Asked for by page 3D: shown where the video is, with no bar of its own.
        inPage = asked
        asked = null
        state = PlayerState()
        converterBroken = false
        // A pair of pictures is a matter of the one video; the next is most likely flat again.
        layout = if (prefs.getBoolean(KEY_FLAT, false)) WebLayout.FLAT else WebLayout.CONVERT
        val opened = PicoStereo.openInside(activity, config(), ScreenEvents())
        opened.setDepth(depth)
        opened.keepsWindowShape = inPage == null
        screen = opened
        updateBar()
        // A photo has no time, no title and nothing to follow.
        watching = if (inPage?.photo != null) null else scope.launch { follow() }
    }

    /** Back to the page, with the video going on in it. */
    fun leaveScreen() {
        val closing = screen ?: return
        screen = null
        photoJob?.cancel()
        val photo = inPage?.photo != null
        inPage = null
        if (photo) {
            // The page never left; there is nothing to bring back.
            closing.close()
            return
        }
        watching?.cancel()
        menuJob?.cancel()
        caption = ""
        skip = ""
        page?.leaveFullscreen()
        closing.close()
    }

    private inner class ScreenEvents : PicoScreen.Listener {
        private var downX = 0f
        private var downY = 0f

        override fun onSurfaceReady(surface: Surface, width: Int, height: Int) {
            val photo = inPage?.photo
            if (photo != null) drawPhoto(surface, photo)
            else page?.showVideoOn(surface, width, height)?.let { say(it) }
        }

        override fun onSurfaceLost() {
            photoJob?.cancel()
            if (inPage?.photo == null) page?.hideVideo()
        }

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
            } else if (inPage != null && action == MotionEvent.ACTION_UP) {
                // A pinch on the video where it is: back to the page.
                leaveInPage()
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
                // The video in 3D where it is came to its end, or was stopped: back to the page.
                if (inPage != null && now.paused && rounds > 3) {
                    leaveInPage()
                    return
                }
                caption = if (captionsOn) now.caption else ""
                skip = now.skip
                val before = state
                state = now
                if (before.lasting() != now.lasting()) updateBar()
                if (inPage == null && now.title.isNotEmpty() && now.title != before.title) shown.showMessage(now.title)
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
        if (inPage != null) {
            shown.setBar(PicoScreen.BAR_NONE, emptyList(), emptyList())
            return
        }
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
        page?.run(script)
    }

    private suspend fun js(script: String): String? =
        suspendCancellableCoroutine { waiting ->
            val engine = page
            if (engine == null) waiting.resume(null)
            else engine.run(script) { if (waiting.isActive) waiting.resume(it) }
        }

    companion object {
        private const val TAG = "DepthFlixWeb"
        private const val FRAME_W = 1920
        private const val FRAME_H = 1080
        private const val POLL_MS = 300L
        private const val TAP = .02f
        private const val KEY_FLAT = "flat"
        private const val KEY_DEPTH = "depth"
        private const val KEY_PAGE_3D = "page_3d"
        private const val LOOK_MS = 700L
        private const val LEFT_ALONE_MS = 2_500L
        private const val PHOTO_MS = 66L
        private const val KEY_CAPTIONS = "captions"
        private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
        private val DEPTH_NAMES =
            listOf(R.string.web_depth_subtle, R.string.web_depth_moderate, R.string.web_depth_strong)

        /**
         * Gecko for every site but those whose video is locked (Prime Video and the Amazon sign-in it
         * leads to, Netflix): only the WebView has the headset's Widevine. Gecko is the newer engine,
         * Google lets one sign in there, and the headset's keyboard comes up for it (GeckoEngine.PageView);
         * in the WebView a site such as Instagram showed nothing after signing in, and its boxes took
         * no typing on the headset.
         */
        internal fun wantsGecko(address: String): Boolean {
            val host =
                address.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
            val labels = host.split('.')
            return "amazon" !in labels && WEBVIEW_HOSTS.none { host == it || host.endsWith(".$it") }
        }

        private val WEBVIEW_HOSTS = listOf("primevideo.com", "netflix.com")

        internal fun addressOf(text: String): String =
            when {
                text.contains("://") || text.startsWith("about:") -> text
                !text.contains(' ') && Regex("[^.\\s]\\.[^.\\s]{2,}").containsMatchIn(text) ->
                    "https://$text"
                else -> "https://www.google.com/search?q=" + URLEncoder.encode(text, "UTF-8")
            }
    }
}
