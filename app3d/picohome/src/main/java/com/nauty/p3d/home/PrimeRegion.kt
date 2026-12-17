package com.nauty.p3d.home

import android.content.Context

/**
 * Where an account's Prime Video is. Amazon keeps the one of these countries on its shop's own site:
 * primevideo.com does not know such an account and offers to make a new one.
 */
internal enum class PrimeRegion(val label: Int, val address: String) {
    JAPAN(R.string.prime_japan, "https://www.amazon.co.jp/gp/video/storefront"),
    USA(R.string.prime_usa, "https://www.amazon.com/gp/video/storefront"),
    UK(R.string.prime_uk, "https://www.amazon.co.uk/gp/video/storefront"),
    GERMANY(R.string.prime_germany, "https://www.amazon.de/gp/video/storefront"),
    ELSEWHERE(R.string.prime_elsewhere, "https://www.primevideo.com/");

    companion object {
        private const val KEY = "prime_region"

        private fun prefs(context: Context) = context.getSharedPreferences("web", Context.MODE_PRIVATE)

        /** Null until it has been chosen. */
        fun saved(context: Context): PrimeRegion? =
            prefs(context).getString(KEY, null)?.let { name -> entries.firstOrNull { it.name == name } }

        fun save(context: Context, region: PrimeRegion) {
            prefs(context).edit().putString(KEY, region.name).apply()
        }
    }
}
