package io.github.ravindren_sm.cindercast.provider

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonObjectStreamTest {
    private fun read(text: String): Pair<Boolean, List<String>> {
        val out = mutableListOf<String>()
        return JsonObjectStream.read(text.byteInputStream()) { out += it } to out
    }

    @Test fun `reads both shapes and skips what surrounds the list`() {
        assertEquals(true to listOf("""{"id":"1"}""", """{"id":"2"}"""), read("""{"js":[{"id":"1"}, {"id":"2"}]}"""))
        assertEquals(true to listOf("""{"id":"1"}"""), read("""{"js":{"total":"9","tags":["x"],"data":[ {"id":"1"} ],"more":[{"id":"no"}]}}"""))
    }

    @Test fun `brackets and quotes inside texts do not confuse it`() {
        val entry = """{"name":"A ]} \\\" [{ \u00e9 é","cmds":[{"url":"x"},{}],"n":{"a":[1]}}"""
        assertEquals(true to listOf(entry), read("""{"js":{"data":[$entry]}}"""))
    }

    @Test fun `an empty list, an error page and a cut answer`() {
        assertEquals(emptyList(), read("""{"js":{"data":[]}}""").second)
        assertEquals(false to emptyList(), read("Authorization failed."))
        assertEquals(false to listOf("""{"id":"1"}"""), read("""{"js":[{"id":"1"},{"id":"2"""))
    }

    private fun channels(response: MockResponse): Pair<StalkerResult, List<LiveChannel>?> {
        val server = MockWebServer().apply { enqueue(response); start() }
        try {
            return StalkerClient(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01", HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST).allChannels()
        } finally { server.shutdown() }
    }

    @Test fun `a list longer than the old eight megabyte limit is read whole`() {
        val pad = "x".repeat(1_900)
        val body = List(5_000) { """{"id":"$it","number":"$it","name":"Channel $it","cmd":"ffmpeg http://localhost/$it","pad":"$pad"}""" }.joinToString(",", """{"js":{"data":[""", "]}}")
        assertTrue(body.length > 8_000_000)
        val (r, list) = channels(MockResponse().setBody(body))
        assertTrue(r.ok); assertEquals(5_000, list?.size); assertEquals("Channel 4999", list?.last()?.name)
    }

    @Test fun `an expired session is still recognised`() {
        val (r, list) = channels(MockResponse().setBody("Authorization failed."))
        assertNull(list); assertFalse(r.ok); assertTrue(r.authFailed)
    }

    @Test fun `a connection that breaks off keeps the channels already read`() {
        val body = List(2_000) { """{"id":"$it","number":"$it","name":"Channel $it"}""" }.joinToString(",", """{"js":[""", "]}")
        val (_, list) = channels(MockResponse().setBody(body).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        assertTrue((list?.size ?: 0) in 1 until 2_000)
    }

    @Test fun `enforces entry size, total byte, and object count caps`() {
        val bigEntry = """{"js":[{"id":"1","pad":"${"x".repeat(200)}"}]}"""
        val out1 = mutableListOf<String>()
        assertFalse(JsonObjectStream.read(bigEntry.byteInputStream(), maxEntryBytes = 64) { out1 += it })
        assertTrue(out1.isEmpty())

        val many = List(10) { """{"id":"$it"}""" }.joinToString(",", """{"js":[""", "]}")
        val out2 = mutableListOf<String>()
        assertFalse(JsonObjectStream.read(many.byteInputStream(), maxObjects = 3) { out2 += it })
        assertEquals(3, out2.size)

        val out3 = mutableListOf<String>()
        assertFalse(JsonObjectStream.read(many.byteInputStream(), maxTotalBytes = 16) { out3 += it })
    }
}
