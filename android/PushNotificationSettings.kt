package dev.wefter.bridge

import android.content.Context
import android.content.SharedPreferences

/** What the Push plugin remembers: whether the app turned push on, the last address, and taps it dealt with. */
class PushNotificationSettings(context: Context) {
    private val values: SharedPreferences =
            context.applicationContext.getSharedPreferences("dev.wefter.plugins.push-notification", Context.MODE_PRIVATE)

    var isRegistered: Boolean
        get() = values.getBoolean("registered", false)
        set(value) = values.edit().putBoolean("registered", value).apply()

    /** Whether messages are shown while the app is open. */
    var isSilentWhenOpen: Boolean
        get() = values.getBoolean("silentWhenOpen", false)
        set(value) = values.edit().putBoolean("silentWhenOpen", value).apply()

    /** The address the page knows, to notice a new one. */
    var target: String?
        get() = values.getString("target", null)
        set(value) = values.edit().putString("target", value).apply()

    /** Whether a tap on message [id] is new: Android gives a screen it rebuilds the same intent again. */
    fun use(id: String): Boolean {
        val used = values.getString("used", "").orEmpty().split("\n").filter { it.isNotEmpty() }
        if (id in used) return false
        values.edit().putString("used", (used + id).takeLast(50).joinToString("\n")).apply()
        return true
    }
}
