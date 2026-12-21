package com.nauty.p3d.home

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.util.Log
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
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * What draws and runs a page. There are two, because no one of them does everything: Android's own
 * WebView plays Prime Video's protected films, and Gecko is a browser Google lets one sign in with.
 */
internal interface WebEngine {
    interface Events {
        fun onAddress(url: String, canGoBack: Boolean, canGoForward: Boolean)

        /** 0 to 1. */
        fun onProgress(progress: Float)

        /** A video of the page went into fullscreen and waits for [showVideoOn]. */
        fun onFullscreen()

        fun onFullscreenLeft()
    }

    val view: View

    fun load(address: String)

    fun goBack()

    fun goForward()

    fun reload()

    /** The page as a phone would get it, or as a computer would. */
    fun setMobile(mobile: Boolean)

    /** False while nobody can see the page. */
    fun setActive(active: Boolean)

    /** Runs a script in the page. [result] gets what it returned as JSON, or null. */
    fun run(script: String, result: ((String?) -> Unit)? = null)

    /** Draws what is in fullscreen into [surface]. Returns null, or why it cannot. */
    fun showVideoOn(surface: Surface, width: Int, height: Int): String?

    /** The page as it is seen now, or null. Main thread. */
    fun snapshot(done: (android.graphics.Bitmap?) -> Unit)

    /** Lets go of the surface; it is released right after. */
    fun hideVideo()

    /** Puts the video back into its page. */
    fun leaveFullscreen()

    fun destroy()
}

/** Android's WebView. */
internal class WebViewEngine(private val activity: Activity, private val events: WebEngine.Events, mobile: Boolean) :
    WebEngine {
    private var mobile = mobile
    private var mobileAgent = ""
    private var desktopAgent = ""
    private var engine = ""
    private val pageSurface = PageSurface(activity)
    private var video: View? = null
    private var videoClosed: WebChromeClient.CustomViewCallback? = null

    private val web: WebView = createWebView()

    override val view: View
        get() = web

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() =
        WebView(activity).apply {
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

    /**
     * Tells sites what this is: a browser with Chromium inside. Left alone the view names the app
     * with every request, as a page shown within some other app would. The engine's name and version
     * are the true ones; it does not pose as Chrome.
     */
    private fun introduce(settings: WebSettings) {
        settings.userAgentString = if (mobile) mobileAgent else desktopAgent
        val unnamed = WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)
        val hints = WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)
        Log.i(TAG, "engine $engine, can leave out the app's name: $unnamed, can set hints: $hints")
        if (unnamed) WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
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

        override fun onPageStarted(view: WebView, pageUrl: String?, favicon: Bitmap?) = note(view, pageUrl)

        override fun onPageFinished(view: WebView, pageUrl: String?) = note(view, pageUrl)

        override fun doUpdateVisitedHistory(view: WebView, pageUrl: String?, isReload: Boolean) =
            note(view, pageUrl)

        private fun note(view: WebView, pageUrl: String?) {
            if (pageUrl != null) events.onAddress(pageUrl, view.canGoBack(), view.canGoForward())
        }
    }

    private inner class ChromeClient : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = events.onProgress(newProgress / 100f)

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (video != null) {
                callback.onCustomViewHidden()
                return
            }
            video = view
            videoClosed = callback
            events.onFullscreen()
        }

        override fun onHideCustomView() {
            videoClosed = null
            video = null
            events.onFullscreenLeft()
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            // Films are protected and the player asks for that; no page gets camera or microphone.
            val protectedMedia =
                request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
            if (protectedMedia.isEmpty()) request.deny()
            else request.grant(protectedMedia.toTypedArray())
        }
    }

    override fun load(address: String) = web.loadUrl(address)

    override fun goBack() {
        if (web.canGoBack()) web.goBack()
    }

    override fun goForward() {
        if (web.canGoForward()) web.goForward()
    }

    override fun reload() = web.reload()

    override fun setMobile(mobile: Boolean) {
        this.mobile = mobile
        introduce(web.settings)
        web.reload()
    }

    override fun setActive(active: Boolean) {
        if (active) web.onResume()
        else {
            web.onPause()
            CookieManager.getInstance().flush()
        }
    }

    override fun run(script: String, result: ((String?) -> Unit)?) =
        web.evaluateJavascript(script, if (result == null) null else { value -> result(value) })

    override fun showVideoOn(surface: Surface, width: Int, height: Int): String? {
        val shown = video ?: return "no video"
        return pageSurface.show(shown, surface, width, height)
    }

    override fun hideVideo() = pageSurface.dismiss()

    override fun snapshot(done: (android.graphics.Bitmap?) -> Unit) {
        val w = web.width
        val h = web.height
        if (w <= 0 || h <= 0) return done(null)
        done(
            runCatching {
                    android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also {
                        web.draw(android.graphics.Canvas(it))
                    }
                }
                .getOrNull()
        )
    }

    override fun leaveFullscreen() {
        pageSurface.dismiss()
        video = null
        val callback = videoClosed ?: return
        videoClosed = null
        run(PageScripts.EXIT_FULLSCREEN)
        runCatching { callback.onCustomViewHidden() }
    }

    override fun destroy() {
        pageSurface.dismiss()
        (web.parent as? ViewGroup)?.removeView(web)
        CookieManager.getInstance().flush()
        web.stopLoading()
        web.destroy()
    }

    private companion object {
        const val TAG = "DepthFlixWeb"
        val WEB_SCHEMES = setOf("http", "https", "about", "data", "blob", "javascript", "file")
    }
}
