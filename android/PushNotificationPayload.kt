package dev.wefter.bridge

import org.json.JSONException
import org.json.JSONObject

/**
 * Reads the data of a Firebase message, which is text only. Our own part, `wefter`, is a JSON object with any of
 * `id`, `title`, `body`, `link`, `data`, `channel`, `actions`, `group`, `image` and `sound`. A server that doesn't
 * use it can send `link` and values of its own as plain data.
 */
class PushNotificationPayload(values: Map<String, String>) {
    private val own =
            try {
                JSONObject(values["wefter"] ?: "{}")
            } catch (_: JSONException) {
                JSONObject()
            }

    val id: String? = text("id")
    val title: String? = text("title")
    val body: String? = text("body")
    val channel: String? = text("channel")

    /** A page of the app; anything else is left out. */
    val link: String? = (text("link") ?: values["link"])?.takeIf { NotificationsPlugin.isOwnPage(it) }

    val data: JSONObject = JSONObject().also { data ->
        for ((name, value) in values) if (name != "wefter" && name != "link" && !isFirebase(name)) data.put(name, value)
        own.optJSONObject("data")?.let { mine -> mine.keys().forEach { data.put(it, mine.get(it)) } }
    }

    private fun text(name: String): String? = if (own.isNull(name)) null else own.optString(name).ifEmpty { null }

    /** What the Notifications plugin shows, in its own form. */
    fun notification(id: String, title: String, body: String?, channel: String?): JSONObject {
        val record =
                JSONObject().put("id", id).put("title", title).put("body", body.orEmpty()).put("data", data)
                        .put("sound", own.optBoolean("sound", true))
        for (name in listOf("actions", "group", "image")) text(name)?.let { record.put(name, it) }
        channel?.let { record.put("channel", it) }
        link?.let { record.put("link", it) }
        return record
    }

    companion object {
        /** Values Firebase adds to the screen's intent, next to the message's own. */
        fun isFirebase(name: String): Boolean =
                name.startsWith("google.") || name.startsWith("gcm.") || name.startsWith("com.google.") ||
                        name in setOf("from", "collapse_key", "message_type", "message_id")
    }
}
