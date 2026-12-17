package com.nauty.p3d.home

import android.app.Activity
import android.content.Intent
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout

/**
 * Tries an engine in the emulator, which cannot run Gecko and the Spatial SDK in one process: it
 * translates ARM code for the SDK, and Gecko dies in that. A plain activity: the page at the top, and
 * where the stereo screen would be a view below it. Orders come with intents from adb:
 * `--es do load|js|watch|leave|back|mobile --es arg ...`. Answers go to the log.
 */
class EngineTestActivity : Activity(), WebEngine.Events {
    private lateinit var engine: WebEngine
    private lateinit var screen: TextureView
    private var surface: Surface? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine =
            if (intent.getStringExtra("engine") == "webview") WebViewEngine(this, this, false)
            else GeckoEngine(this, this, false)
        val root = FrameLayout(this)
        screen = TextureView(this)
        root.addView(engine.view, FrameLayout.LayoutParams(-1, -1))
        root.addView(screen, FrameLayout.LayoutParams(960, 540, 0x55))
        screen.visibility = View.GONE
        screen.surfaceTextureListener =
            object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                    texture.setDefaultBufferSize(1920, 1080)
                    val made = Surface(texture)
                    surface = made
                    say("show: " + engine.showVideoOn(made, 1920, 1080))
                }

                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    engine.hideVideo()
                    surface?.release()
                    surface = null
                    return true
                }

                private var frames = 0
                private var since = 0L

                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
                    frames++
                    val now = SystemClock.uptimeMillis()
                    if (now - since < 2000) return
                    say("frames a second: ${frames * 1000f / (now - since)}")
                    frames = 0
                    since = now
                }
            }
        setContentView(root)
        onNewIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val arg = intent.getStringExtra("arg") ?: ""
        when (intent.getStringExtra("do")) {
            "load" -> engine.load(arg)
            "js" -> engine.run(arg) { say("js: $it") }
            "state" -> engine.run(PageScripts.STATE) { say("state: $it") }
            "play" -> engine.run(PageScripts.TOGGLE_PLAY) { say("play: $it") }
            "seek" -> engine.run(PageScripts.seekTo(arg.toFloat())) { say("seek: $it") }
            "leave" -> {
                engine.leaveFullscreen()
                screen.visibility = View.GONE
            }
            "back" -> engine.goBack()
            "mobile" -> engine.setMobile(arg == "1")
            "watch" ->
                engine.run(PageScripts.ARM_FULLSCREEN) { raw ->
                    say("armed: $raw")
                    val parts = (raw?.trim('"') ?: "").split(':')
                    if (parts[0] == "armed") tap(parts[1].toFloat(), parts[2].toFloat())
                }
        }
    }

    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        val view = engine.view
        fun send(action: Int) {
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, view.width * x, view.height * y, 0)
            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            view.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN)
        view.postDelayed({ send(MotionEvent.ACTION_UP) }, 60)
    }

    private fun say(what: String) = Log.i("DepthFlixWeb", "test: $what")

    override fun onAddress(url: String, canGoBack: Boolean, canGoForward: Boolean) =
        say("at ${url.take(150)} back=$canGoBack forward=$canGoForward").let {}

    override fun onProgress(progress: Float) {
        if (progress == 1f) say("loaded")
    }

    override fun onFullscreen() {
        say("fullscreen")
        screen.visibility = View.VISIBLE
    }

    override fun onFullscreenLeft() {
        say("fullscreen left")
        engine.leaveFullscreen()
        screen.visibility = View.GONE
    }

    override fun onDestroy() {
        engine.destroy()
        super.onDestroy()
    }
}
