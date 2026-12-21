package com.lagradost.cloudstream3

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Small Android compatibility surface for extensions built against the
 * CloudStream application. This is not a replacement for its UI or player.
 */
object CommonActivity {
    val activity: Activity?
        get() = AcraApplication.getActivity()

    fun setActivityInstance(activity: Activity?) {
        AcraApplication.setActivity(activity)
    }

    fun showToast(message: String?, duration: Int? = null) =
        showToast(activity, message, duration)

    fun showToast(message: Int, duration: Int? = null) =
        showToast(activity, message, duration)

    fun showToast(act: Activity?, message: String?, duration: Int? = null) {
        if (message.isNullOrBlank()) return
        val context = act ?: AcraApplication.context ?: return
        val length = if (duration == Toast.LENGTH_LONG) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        val show = Runnable { Toast.makeText(context.applicationContext, message, length).show() }
        if (Looper.myLooper() == Looper.getMainLooper()) show.run()
        else Handler(Looper.getMainLooper()).post(show)
    }

    fun showToast(act: Activity?, message: Int, duration: Int? = null) {
        val context = act ?: AcraApplication.context ?: return
        showToast(act, context.getString(message), duration)
    }
}
