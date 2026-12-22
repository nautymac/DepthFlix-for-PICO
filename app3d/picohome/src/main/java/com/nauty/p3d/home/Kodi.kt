package com.nauty.p3d.home

import android.app.Activity
import android.content.Intent
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kodi on the same headset played Disney+ and Prime Video at 3840×2160 (measured 2026-12-22), which
 * no service's own PICO app did. DepthFlix Test only starts Kodi, takes it to the service's add-on and
 * reads back what Kodi says it is playing, through Kodi's JSON-RPC on 127.0.0.1:9090. Kodi has that on
 * by default ("Allow remote control from applications on this system"); its web server and control
 * from other devices stay off. The add-ons sign in and play by themselves; nothing of theirs passes
 * through DepthFlix.
 */
internal object Kodi {
    const val PACKAGE = "org.xbmc.kodi"
    private const val PORT = 9090

    enum class Service(val title: String, val addon: String) {
        DISNEY("Disney+", "slyguy.disney.plus"),
        PRIME("Prime Video", "plugin.video.amazon-test");

        val path: String
            get() = "plugin://$addon/"
    }

    /** What Kodi reports. [width] and [height] are 0 when it does not say. */
    class Report(val playing: Boolean, val width: Int, val height: Int, val codec: String)

    /** False when Kodi is not installed. */
    fun start(activity: Activity): Boolean {
        val intent = activity.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    /**
     * Takes Kodi to [service]'s add-on, waiting for Kodi to start. Just starting Kodi brings back
     * whatever it showed last, so success is only when Kodi itself says the add-on is open.
     */
    suspend fun goTo(service: Service): Boolean {
        val asked = JSONObject().put("window", "videos").put("parameters", JSONArray().put(service.path).put("return"))
        var tries = 0
        repeat(30) {
            val answered = withContext(Dispatchers.IO) { call("GUI.ActivateWindow", asked) } != null
            if (!answered) {
                delay(1_000)
                return@repeat
            }
            // Kodi can still be finishing its own start-up and put its home screen back.
            delay(1_500)
            val folder = withContext(Dispatchers.IO) { labels("Container.FolderPath") }?.optString("Container.FolderPath")
            if (folder != null && folder.startsWith(service.path)) return true
            if (++tries >= 3) return false
        }
        return false
    }

    /** Blocking. Null when Kodi does not answer: not running, or its control setting is off. */
    fun report(): Report? {
        val players = call("Player.GetActivePlayers")?.optJSONArray("result") ?: return null
        val video =
            (0 until players.length()).map { players.getJSONObject(it) }.firstOrNull { it.optString("type") == "video" }
                ?: return Report(false, 0, 0, "")
        val said = labels("Player.Process(videowidth)", "Player.Process(videoheight)", "VideoPlayer.VideoCodec")
        var width = number(said?.optString("Player.Process(videowidth)"))
        var height = number(said?.optString("Player.Process(videoheight)"))
        var codec = said?.optString("VideoPlayer.VideoCodec").orEmpty()
        if (width == 0 || height == 0) {
            val stream =
                call(
                    "Player.GetProperties",
                    JSONObject().put("playerid", video.optInt("playerid")).put("properties", JSONArray().put("currentvideostream")),
                )?.optJSONObject("result")?.optJSONObject("currentvideostream")
            width = stream?.optInt("width") ?: 0
            height = stream?.optInt("height") ?: 0
            if (codec.isEmpty()) codec = stream?.optString("codec").orEmpty()
        }
        return Report(true, width, height, codec)
    }

    /** Kodi writes numbers in labels for people: "3,840". */
    internal fun number(text: String?): Int = text?.filter(Char::isDigit)?.take(6)?.toIntOrNull() ?: 0

    /** A short name for a picture size: 4K for 3840×2160, otherwise the usual line count. */
    internal fun quality(width: Int, height: Int): String =
        when {
            width >= 3800 || height >= 2100 -> "4K"
            height >= 1400 || width >= 2500 -> "1440p"
            height >= 1000 || width >= 1900 -> "1080p"
            height >= 700 || width >= 1260 -> "720p"
            else -> "${height}p"
        }

    private fun labels(vararg names: String): JSONObject? =
        call("XBMC.GetInfoLabels", JSONObject().put("labels", JSONArray(names.toList())))?.optJSONObject("result")

    private var lastId = 0

    /** The whole answer, or null when Kodi is not there, does not answer in time or answers with an error. */
    @Synchronized
    private fun call(method: String, params: JSONObject? = null): JSONObject? {
        val id = ++lastId
        val request = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method)
        if (params != null) request.put("params", params)
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", PORT), 800)
                socket.soTimeout = 2_000
                socket.getOutputStream().run {
                    write(request.toString().toByteArray(Charsets.UTF_8))
                    flush()
                }
                answer(InputStreamReader(socket.getInputStream(), Charsets.UTF_8), id)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun answer(reader: InputStreamReader, id: Int): JSONObject? {
        val objects = JsonObjects()
        val buffer = CharArray(4096)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) return null
            for (text in objects.feed(buffer, count)) {
                val answer = JSONObject(text)
                // The same connection also carries Kodi's notices, such as Player.OnPlay.
                if (answer.optInt("id", -1) != id) continue
                return if (answer.has("error")) null else answer
            }
        }
    }
}

/** Cuts the stream Kodi sends, JSON objects one after another with nothing between, into whole objects. */
internal class JsonObjects {
    private val text = StringBuilder()
    private var depth = 0
    private var inString = false
    private var escaped = false

    fun feed(chars: CharArray, count: Int = chars.size): List<String> {
        val done = ArrayList<String>()
        for (i in 0 until count) {
            val c = chars[i]
            if (depth == 0 && c != '{') continue
            text.append(c)
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                inString -> {}
                c == '{' -> depth++
                c == '}' -> if (--depth == 0) {
                    done += text.toString()
                    text.setLength(0)
                }
            }
        }
        return done
    }
}
