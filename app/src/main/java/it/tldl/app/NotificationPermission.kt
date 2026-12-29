package it.tldl.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Asks for the notifications once, when there is something to be notified about. */
object NotificationPermission {
    /** The permission to request, which exists since Android 13. */
    const val NAME = "android.permission.POST_NOTIFICATIONS"
    private const val KEY_ASKED = "notifications_asked"

    private fun prefs(context: Context) = context.getSharedPreferences("tldl_prefs", Context.MODE_PRIVATE)

    fun shouldAsk(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs(context).getBoolean(KEY_ASKED, false)

    /** Whatever the answer, the user is not asked again. */
    fun markAsked(context: Context) = prefs(context).edit().putBoolean(KEY_ASKED, true).apply()
}
