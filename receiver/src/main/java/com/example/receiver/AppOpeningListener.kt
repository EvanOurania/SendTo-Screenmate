package com.example.receiver

import android.app.ActivityOptions
import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel

/**
 * Calls [onOpening], on any thread, when the app started with [options] shows up on the screen: when the
 * animation that shows it begins, with its first window (or splash screen) ready. No permission is needed,
 * unlike for the other ways to know which app is on the screen.
 *
 * Android has this in `ActivityOptions.makeCustomAnimation`, but hidden from the apps: here the options
 * are written as it would. If a version of Android ignored them, the app would open all the same and
 * [onOpening] would never be called, so don't wait for it without a time limit.
 */
class AppOpeningListener(private val onOpening: () -> Unit) : Binder() {

    /** An `IRemoteCallback`, whose only method has no result. */
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
        onOpening()
        return true
    }

    /** For `startActivity`. The animation only counts on old versions: the later ones keep their own between apps. */
    fun options(context: Context): Bundle =
        ActivityOptions.makeCustomAnimation(context, android.R.anim.fade_in, android.R.anim.fade_out).toBundle()
            .apply { putBinder("android:activity.animStartListener", this@AppOpeningListener) }
}
