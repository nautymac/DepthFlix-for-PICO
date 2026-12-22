package com.nauty.p3d.home

import android.app.Activity
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Rect

/** Only launches installed clients. The OS chooses the window and the client chooses the stream. */
internal enum class TvService(val title: String, val tvPackage: String, val mobilePackage: String? = null) {
    DISNEY("Disney+", "com.disney.disneyplus"),
    PRIME("Prime Video", "com.amazon.amazonvideo.livingroom"),
    NETFLIX("Netflix", "com.netflix.ninja", "com.netflix.mediaclient");

    // The resolver is injected so package selection can be tested on the JVM.
    internal fun <T : Any> resolve(
        tv: (String) -> T?,
        mobile: (String) -> T?,
    ): Pair<T, Boolean>? {
        tv(tvPackage)?.let { return it to true }
        return mobilePackage?.let(mobile)?.let { it to false }
    }

    internal fun launch(activity: Activity, large: Boolean): Int? {
        val pm = activity.packageManager
        val (intent, isTv) = resolve(pm::getLeanbackLaunchIntentForPackage, pm::getLaunchIntentForPackage)
            ?: return R.string.ott_missing
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val explicitPackage = intent.component?.packageName ?: return R.string.ott_missing
        if (explicitPackage != (if (isTv) tvPackage else mobilePackage)) return R.string.ott_missing
        val options = if (large && isTv) {
            ActivityOptions.makeBasic().setLaunchBounds(Rect(0, 0, 3840, 2160)).toBundle()
        } else null
        return try {
            activity.startActivity(intent, options)
            if (isTv) null else R.string.ott_mobile
        } catch (_: ActivityNotFoundException) {
            R.string.ott_missing
        } catch (_: SecurityException) {
            R.string.ott_blocked
        } catch (_: IllegalArgumentException) {
            R.string.ott_blocked
        }
    }
}
