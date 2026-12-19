package app.kyktv.player

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MediaRangeTransferTest {
    @Test fun joinsConsecutiveRangesBeforeReturning() {
        MockWebServer().use { server ->
            server.enqueue(part("bytes 0-2/6", "abc").setHeader("ETag", "\"video-1\""))
            server.enqueue(part("bytes 3-5/6", "def"))
            assertEquals("abcdef", transfer(server))
            assertEquals("bytes=0-", server.takeRequest().getHeader("Range"))
            val followUp = server.takeRequest()
            assertEquals("bytes=3-", followUp.getHeader("Range"))
            assertEquals("\"video-1\"", followUp.getHeader("If-Range"))
        }
    }

    @Test fun acceptsFullBodyAndFullRange() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("video"))
            server.enqueue(part("bytes 0-4/5", "video"))
            assertEquals("video", transfer(server))
            assertEquals("video", transfer(server))
        }
    }

    @Test fun rejectsGapsAndUnexpectedFullResponseAfterPartialData() {
        MockWebServer().use { server ->
            server.enqueue(part("bytes 0-1/4", "ab"))
            server.enqueue(part("bytes 3-3/4", "d"))
            assertThrows(DownloadProblem::class.java) { transfer(server) }
            server.enqueue(part("bytes 0-1/4", "ab"))
            server.enqueue(MockResponse().setBody("abcd"))
            assertThrows(DownloadProblem::class.java) { transfer(server) }
        }
    }

    private fun transfer(server: MockWebServer): String = runBlocking {
        val client = OkHttpClient()
        val request = Request.Builder().url(server.url("/episode")).header("Range", "bytes=0-").build()
        val output = ByteArrayOutputStream()
        client.newCall(request).execute().use { response ->
            copyMediaResponse(client, request, response, { bytes, count -> output.write(bytes, 0, count) }, { _, _ -> })
        }
        output.toString(Charsets.UTF_8.name())
    }

    private fun part(range: String, body: String) =
        MockResponse().setResponseCode(206).setHeader("Content-Range", range).setBody(body)
}
