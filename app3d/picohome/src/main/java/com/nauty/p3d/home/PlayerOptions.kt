package com.nauty.p3d.home

import org.json.JSONArray
import org.json.JSONObject

/** The pages of Prime Video's own settings that the panel beside the picture can show. */
internal enum class PlayerMenu {
    SUBTITLES,
    AUDIO,
    SPEED,
    QUALITY,
}

/** One choice of a page. [key] is what the page script finds it by again. */
internal data class PlayerChoice(
    val key: String,
    val label: String,
    val detail: String = "",
    val selected: Boolean = false,
)

/** What the page's player says about itself, read a few times a second. */
internal data class PlayerState(
    val positionSeconds: Float = 0f,
    val durationSeconds: Float = 0f,
    val paused: Boolean = false,
    val title: String = "",
    /** Subtitles the site draws itself. They lie over the video, so the picture does not have them. */
    val caption: String = "",
    /** The label of a button that skips the intro or goes on to the next part; empty when there is none. */
    val skip: String = "",
    val hasNext: Boolean = false,
    /** The page is Prime Video's player, whose own menus can be worked from the bar. */
    val prime: Boolean = false,
) {
    /** Without what changes all the time; the bar is made anew only when the rest does. */
    fun lasting() = copy(positionSeconds = 0f, durationSeconds = 0f, caption = "", skip = "")
}

internal object PlayerJson {
    /** @return null when the page has no video. */
    fun state(json: String?, previous: PlayerState): PlayerState? {
        val o = parse(json) ?: return null
        val title = o.optString("title")
        return PlayerState(
            positionSeconds = o.optDouble("t", 0.0).finite(),
            durationSeconds = o.optDouble("d", 0.0).finite(),
            paused = o.optBoolean("paused"),
            // Prime Video takes title and next episode off the page while its controls are hidden.
            title = title.ifEmpty { previous.title },
            caption = o.optString("cap"),
            skip = o.optString("skip"),
            hasNext = if (o.optBoolean("awake")) o.optBoolean("next") else previous.hasNext,
            prime = o.optBoolean("prime"),
        )
    }

    fun choices(json: String?): List<PlayerChoice> {
        val a = runCatching { JSONArray(json ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            PlayerChoice(o.optString("k"), o.optString("l"), o.optString("d"), o.optBoolean("s"))
                .takeIf { it.label.isNotEmpty() }
        }
    }

    private fun parse(json: String?): JSONObject? =
        if (json == null || json == "null") null else runCatching { JSONObject(json) }.getOrNull()

    private fun Double.finite(): Float = if (isNaN() || isInfinite()) 0f else toFloat()
}
