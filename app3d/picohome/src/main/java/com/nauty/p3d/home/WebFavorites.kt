package com.nauty.p3d.home

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/** A page kept with the star in the browser's bar, shown on the Online page. */
internal class WebFavorite(val name: String, val address: String)

/**
 * The pages kept with the star. Newest first, kept in the browser's own preferences, so that they
 * outlive the page and the app.
 */
internal class WebFavorites(private val prefs: () -> SharedPreferences) {
    val all = mutableStateListOf<WebFavorite>()
    private var read = false

    fun load() {
        if (read) return
        read = true
        val text = prefs().getString(KEY, null) ?: return
        runCatching {
            val list = JSONArray(text)
            for (i in 0 until list.length()) {
                val one = list.getJSONObject(i)
                all += WebFavorite(one.getString("name"), one.getString("address"))
            }
        }
    }

    fun has(address: String): Boolean {
        load()
        val key = same(address)
        return key.isNotEmpty() && all.any { same(it.address) == key }
    }

    /** Keeps [address], or lets it go when it is kept already. */
    fun toggle(address: String) {
        if (address.isBlank() || address.startsWith("about:")) return
        load()
        val key = same(address)
        if (!all.removeAll { same(it.address) == key }) all.add(0, WebFavorite(nameOf(address), address))
        save()
    }

    fun remove(favorite: WebFavorite) {
        all.remove(favorite)
        save()
    }

    private fun save() {
        val list = JSONArray()
        all.forEach { list.put(JSONObject().put("name", it.name).put("address", it.address)) }
        prefs().edit().putString(KEY, list.toString()).apply()
    }

    companion object {
        private const val KEY = "favorites"

        /** "https://www.instagram.com/reel/abc/" and "instagram.com/reel/abc" are one page. */
        internal fun same(address: String): String =
            address.trim().substringAfter("://").removePrefix("www.").trimEnd('/').lowercase()

        /** The site's name, and the first step of the path when there is one: "instagram.com/reel". */
        internal fun nameOf(address: String): String {
            val rest = address.trim().substringAfter("://").removePrefix("www.")
            val host = rest.substringBefore('/').substringBefore('?')
            val first = rest.substringAfter('/', "").substringBefore('/').substringBefore('?')
            return if (first.isEmpty()) host else "$host/$first"
        }
    }
}
