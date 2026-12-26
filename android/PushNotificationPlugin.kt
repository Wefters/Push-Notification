package dev.wefter.bridge

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.firebase.FirebaseApp
import com.google.firebase.installations.FirebaseInstallations
import com.google.firebase.messaging.FirebaseMessaging
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/** Turns push messages on and off. [PushNotificationService] receives them. */
class PushNotificationPlugin(context: Context, dispatcher: BridgeDispatcher) : WefterPlugin(context, dispatcher) {
    private val app = context.applicationContext
    private val settings = PushNotificationSettings(app)

    init {
        // The screen may have been opened by a tap on a message Firebase showed.
        (context as? Activity)?.intent?.let { tapped(it, launchedApp = true) }
    }

    /** Registers with Firebase, which nothing contacts before, and returns the phone's address. */
    @WefterMethod
    fun register(payload: JSONObject, callback: (Result<Any>) -> Unit) {
        val project = FirebaseApp.getApps(app).firstOrNull()?.options?.gcmSenderId.orEmpty()
        // The number is all zeros in a placeholder file. Firebase would keep trying and never say why.
        if (project.all { it == '0' }) {
            return reject(callback, "PUSH_NOT_CONFIGURED", "The app has no Firebase project. Add your own google-services.json and sync.")
        }
        val google = GoogleApiAvailability.getInstance()
        val status = google.isGooglePlayServicesAvailable(app)
        if (status != ConnectionResult.SUCCESS) {
            return reject(callback, "PUSH_UNAVAILABLE", "Google Play services can't be used: ${google.getErrorString(status)}.")
        }
        settings.isSilentWhenOpen = payload.optString("foreground") == "silent"
        val wasRegistered = settings.isRegistered
        settings.isRegistered = true

        val isSettled = AtomicBoolean()
        fun fail(message: String) {
            if (!isSettled.compareAndSet(false, true)) return
            // A phone that was registered before stays so; it may only be offline.
            settings.isRegistered = wasRegistered
            if (!wasRegistered) FirebaseMessaging.getInstance().isAutoInitEnabled = false
            reject(callback, "PUSH_UNAVAILABLE", message)
        }
        Handler(Looper.getMainLooper()).postDelayed({ fail("Firebase didn't answer in time. Is the phone online?") }, TIMEOUT_MS)

        val messaging = FirebaseMessaging.getInstance()
        messaging.isAutoInitEnabled = true
        messaging.register().continueWithTask { registered ->
            registered.exception?.let { throw it }
            FirebaseInstallations.getInstance().id
        }.addOnCompleteListener { task ->
            val id = task.exception.let { if (it == null) task.result else null }
            if (id.isNullOrEmpty()) {
                fail("Firebase didn't register the phone: ${task.exception?.message ?: "it gave no address"}")
            } else if (isSettled.compareAndSet(false, true)) {
                settings.target = id
                resolve(callback, targetOf(id))
            }
        }
    }

    /** Turns push off again; Firebase stops answering for the address. */
    @WefterMethod
    fun unregister(payload: JSONObject, callback: (Result<Any>) -> Unit) {
        val wasRegistered = settings.isRegistered
        settings.isRegistered = false
        settings.target = null
        EventInbox.take("push-notification:target")
        if (!wasRegistered || FirebaseApp.getApps(app).isEmpty()) return resolve(callback)
        val messaging = FirebaseMessaging.getInstance()
        messaging.isAutoInitEnabled = false
        messaging.unregister().addOnCompleteListener { task ->
            val error = task.exception
            if (error == null) resolve(callback)
            else reject(callback, "PUSH_UNAVAILABLE", "Firebase didn't remove the address: ${error.message}. Remove it on your server.")
        }
    }

    override fun onNewIntent(intent: Intent): Boolean =
            tapped(intent, launchedApp = !NotificationsPlugin.hasBeenOpen)

    /**
     * Reports a tap on a message Firebase showed: it opens the app like its icon does, with the message's data in the
     * intent. Taps on messages Notifications showed arrive there.
     */
    private fun tapped(intent: Intent, launchedApp: Boolean): Boolean {
        val extras = intent.extras ?: return false
        val messageId = extras.getString("google.message_id") ?: return false
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0 || !settings.use(messageId)) return true
        val values = HashMap<String, String>()
        for (name in extras.keySet()) extras.getString(name)?.let { values[name] = it }
        val payload = PushNotificationPayload(values)
        val event = JSONObject().put("id", payload.id ?: messageId).put("data", payload.data).put("source", "push")
        payload.link?.let { event.put("link", it) }
        NotificationsPlugin.deliver(event, launchedApp)
        return true
    }

    companion object {
        private const val TIMEOUT_MS = 30_000L

        fun targetOf(id: String): JSONObject = JSONObject().put("provider", "fcm").put("target", id)

        /** Sends an event to the page, when there is one. */
        fun send(name: String, data: JSONObject) {
            (WefterBridge.getPlugin("push-notification") as? PushNotificationPlugin)?.emit(name, data)
        }
    }
}
