package dev.wefter.bridge

// Checks how Firebase data is read. Copy it to app/src/test/java/dev/wefter/bridge/ of the generated Android
// project and run `./gradlew :app:testDevelopmentDebugUnitTest`.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushNotificationPayloadTest {
    @Test
    fun `our own part gives the text, link and typed data`() {
        val payload = PushNotificationPayload(mapOf("wefter" to """{"id":"o5","title":"Hi","body":"There","link":"/orders/5","data":{"n":5,"b":true},"actions":"message","channel":"orders","sound":false}"""))
        assertEquals("Hi", payload.title)
        assertEquals("/orders/5", payload.link)
        assertEquals(5, payload.data.getInt("n"))
        val record = payload.notification("o5", "Hi", "There", payload.channel)
        assertEquals("message", record.getString("actions"))
        assertEquals("orders", record.getString("channel"))
        assertFalse(record.getBoolean("sound"))
        assertFalse(record.has("group"))
    }

    @Test
    fun `plain data works too, without what Firebase adds`() {
        val payload = PushNotificationPayload(mapOf("link" to "/a", "order" to "5", "google.message_id" to "x", "from" to "y", "gcm.n.e" to "1", "collapse_key" to "z"))
        assertEquals("/a", payload.link)
        assertEquals("""{"order":"5"}""", payload.data.toString())
        assertNull(payload.title)
    }

    @Test
    fun `links that leave the app are left out`() {
        for (link in listOf("https://evil.com", "//evil.com", "/\\evil.com", "javascript:x", "orders", "/a b", "/a\nb")) {
            assertNull(link, PushNotificationPayload(mapOf("link" to link)).link)
        }
        for (link in listOf("/", "/a//b", "/a?u=https://x.y#z")) assertTrue(link, NotificationsPlugin.isOwnPage(link))
    }

    @Test
    fun `a broken part of ours doesn't lose the rest`() {
        val payload = PushNotificationPayload(mapOf("wefter" to "{nope", "order" to "5"))
        assertEquals("5", payload.data.getString("order"))
    }
}
