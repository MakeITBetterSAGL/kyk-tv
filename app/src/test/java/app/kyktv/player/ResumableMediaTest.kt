package app.kyktv.player

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ResumableMediaTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun interruptedFileResumesAtPersistedOffset() {
        MockWebServer().use { server ->
            val target = File(files.root, "episode.mp4")
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-2/6").setHeader("ETag", "\"episode\"").setBody("abc"))
            server.enqueue(MockResponse().setResponseCode(503))
            assertThrows(DownloadProblem::class.java) {
                runBlocking { downloadMediaToStage(OkHttpClient(), server.url("/episode"), target) {} }
            }
            assertFalse(target.exists())
            assertEquals("abc", File(files.root, "episode.mp4.part").readText())
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 3-5/6").setBody("def"))
            val result = runBlocking { downloadMediaToStage(OkHttpClient(), server.url("/episode"), target) {} }
            assertEquals("abcdef", result.file.readText())
            server.takeRequest()
            server.takeRequest()
            val resumed = server.takeRequest()
            assertEquals("bytes=3-", resumed.getHeader("Range"))
            assertEquals("\"episode\"", resumed.getHeader("If-Range"))
        }
    }

    @Test fun fullResponseReplacesPartialWhenServerDoesNotResume() {
        MockWebServer().use { server ->
            val target = File(files.root, "movie.mp4")
            File(files.root, "movie.mp4.part").writeText("old")
            File(files.root, "movie.mp4.range").writeText("6\n\"old\"\nvideo/mp4")
            server.enqueue(MockResponse().setBody("new"))
            val result = runBlocking { downloadMediaToStage(OkHttpClient(), server.url("/movie"), target) {} }
            assertEquals("new", result.file.readText())
        }
    }
}
