package com.livenews.phone

import android.app.Activity
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.view.OrientationEventListener

/**
 * Orientation, the way video apps on phones behave. Normally the screen follows the phone (and
 * the system rotation lock): sideways is full screen, upright shows the guide.
 *
 * The full-screen buttons rotate the screen themselves and hold it there until the phone is
 * physically turned to match. Then, if auto-rotate is on, the screen follows the phone again.
 * Multi-view holds landscape for as long as it is open.
 */
class RotationController(private val activity: Activity) {

    private enum class Target { Landscape, Portrait }

    /** Waiting for the phone to be turned this way before following the sensor again. */
    private var target: Target? = null
    private var multiViewLock = false

    private val listener = object : OrientationEventListener(activity) {
        override fun onOrientationChanged(degrees: Int) {
            if (degrees == ORIENTATION_UNKNOWN) return
            val t = target ?: return
            val sideways = degrees in 60..120 || degrees in 240..300
            val upright = degrees <= 30 || degrees >= 330
            if ((t == Target.Landscape && sideways) || (t == Target.Portrait && upright)) {
                target = null
                disable()
                if (!multiViewLock && autoRotateOn()) follow()
            }
        }
    }

    fun enterFullscreen() {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        waitFor(Target.Landscape)
    }

    fun exitFullscreen() {
        if (multiViewLock) return
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        waitFor(Target.Portrait)
    }

    fun setMultiViewLock(locked: Boolean) {
        if (locked == multiViewLock) return
        multiViewLock = locked
        if (locked) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        } else if (target == null) {
            follow()
        }
    }

    fun release() {
        listener.disable()
    }

    private fun waitFor(t: Target) {
        target = t
        if (listener.canDetectOrientation()) listener.enable()
    }

    /** Follow the phone's orientation, respecting the system rotation lock. */
    private fun follow() {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }

    private fun autoRotateOn(): Boolean =
        Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
}
