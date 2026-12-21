package ai.havencore.companion.ui.share

import ai.havencore.companion.net.VisionApi
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ShareTest {
    @Test
    fun onlyOneReviewedDraftCanBeClaimedOnce() {
        val drafts = ReviewedDrafts()
        val obsolete = drafts.prepare("old")
        val active = drafts.prepare("edited")
        assertNull(drafts.take(obsolete))
        assertNull(drafts.take("untrusted text"))
        assertNull(drafts.take(null))
        assertEquals("edited", drafts.take(active))
        assertNull(drafts.take(active))
    }

    @Test
    fun visionUsesStandaloneMultipartEndpointAndReturnsOnlyText() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("POST", request.method)
            assertEquals("/api/vision/ask", request.url.encodedPath)
            val body = requireNotNull(request.body)
            assertTrue(body.isOneShot())
            val data = Buffer().also { body.writeTo(it) }.readUtf8()
            assertEquals(2, data.split("Content-Disposition:").size - 1)
            assertTrue(data.contains("form-data; name=\"prompt\""))
            assertTrue(data.contains("\r\n\r\nRead this\r\n"))
            assertTrue(data.contains("form-data; name=\"file\"; filename=\"photo.jpg\""))
            assertTrue(data.contains("Content-Type: image/jpeg"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body("""{"response":"  label  ","usage":{}}""".toResponseBody()).build()
        }.build()
        assertEquals("label", VisionApi(client).ask("https://example.invalid/", byteArrayOf(1), " Read this "))
    }

    @Test
    fun visionDoesNotForwardSharedBytesOnRedirect() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/other")))
            server.enqueue(MockResponse().setBody("""{"response":"redirected"}"""))
            assertThrows(IOException::class.java) {
                runBlocking { VisionApi(OkHttpClient()).ask(server.url("/").toString(), byteArrayOf(1), "Read") }
            }
            assertEquals(1, server.requestCount)
        }
    }
}
