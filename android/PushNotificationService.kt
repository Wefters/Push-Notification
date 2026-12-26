package dev.wefter.bridge

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * Receives messages from Firebase, with or without a screen. Firebase shows a message with a `notification` part
 * itself while the app isn't open; everything else comes here.
 */
class PushNotificationService : FirebaseMessagingService() {

    /** Runs on a thread of Firebase's own, which may take about ten seconds. */
    override fun onMessageReceived(message: RemoteMessage) {
        // One that was on its way when the app turned push off, such as for a user who signed out.
        if (!PushNotificationSettings(this).isRegistered) return
        val payload = PushNotificationPayload(message.data)
        val shown = message.notification
        val title = payload.title ?: shown?.title
        val body = payload.body ?: shown?.body
        val isSilent = title.isNullOrEmpty() && body.isNullOrEmpty()

        if (NotificationsPlugin.isOpen) {
            val event =
                    JSONObject().put("title", title.orEmpty()).put("body", body.orEmpty()).put("data", payload.data)
                            .put("silent", isSilent)
            payload.link?.let { event.put("link", it) }
            PushNotificationPlugin.send("push-notification:message", event)
        }
        if (isSilent) {
            if (!BackgroundBridge.supports("background", "trigger")) return
            val data = JSONObject().put("data", payload.data).put("silent", true)
            payload.link?.let { data.put("link", it) }
            call("background", "trigger", JSONObject().put("event", "push").put("data", data))
        } else if (!NotificationsPlugin.isOpen || !PushNotificationSettings(this).isSilentWhenOpen) {
            val id = payload.id ?: shown?.tag ?: message.messageId ?: UUID.randomUUID().toString()
            val record = payload.notification(id, title.orEmpty(), body, payload.channel ?: shown?.channelId)
            call("notifications", "show", JSONObject().put("notification", record).put("source", "push"))
        }
    }

    /** Calls another plugin and waits, as Android may stop the app once [onMessageReceived] returns. */
    private fun call(plugin: String, method: String, payload: JSONObject) {
        val done = CountDownLatch(1)
        BackgroundBridge.call(this, plugin, method, payload) { result ->
            result.exceptionOrNull()?.let { Log.w("WefterPush", "A push message could not be handled", it) }
            done.countDown()
        }
        done.await(8, TimeUnit.SECONDS)
    }

    /** The phone's address, at the first registration and whenever Firebase changes it. */
    override fun onRegistered(installationId: String) {
        val settings = PushNotificationSettings(this)
        val known = settings.target
        if (!settings.isRegistered || known == installationId) return
        settings.target = installationId
        if (known != null) EventInbox.hold("push-notification:target", PushNotificationPlugin.targetOf(installationId), persist = true)
    }
}
