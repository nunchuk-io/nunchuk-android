package com.nunchuk.android.core.manager

import android.app.Activity
import android.app.Application
import android.content.pm.ActivityInfo
import android.os.Bundle

/**
 * Keeps phones in portrait while letting large screens (tablets, unfolded foldables, desktop
 * windows) use any orientation and size.
 *
 * Google Play adaptive quality Tier 3 forbids letterboxing on large screens, which a manifest
 * `android:screenOrientation="portrait"` causes. So no activity declares an orientation in its
 * manifest; this callback locks portrait only when the smallest width is below 600dp, as Google
 * recommends. It runs again on every recreation (fold/unfold, resize), so the lock follows the
 * current window. Android ignores the request in multi-window mode and on large screens from
 * Android 16 on.
 */
object OrientationPolicy : Application.ActivityLifecycleCallbacks {
    private const val LARGE_SCREEN_MIN_WIDTH_DP = 600

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        val isCompact = activity.resources.configuration.smallestScreenWidthDp < LARGE_SCREEN_MIN_WIDTH_DP
        activity.requestedOrientation = if (isCompact) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
