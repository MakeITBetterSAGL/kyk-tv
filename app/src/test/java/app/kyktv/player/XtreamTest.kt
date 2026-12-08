package app.kyktv.player

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class XtreamTest {
    @Test
    fun rejectsUnsupportedAndAmbiguousProviderUrls() {
        for (url in listOf(
            "ftp://provider.example", "http:provider.example",
            "https://user@provider.example", "https://provider.example/?key=x"
        )) {
            assertThrows(IllegalArgumentException::class.java) { Account.create(url, "user", "password") }
        }
    }

    @Test
    fun acceptsExplicitHttpProviderAndPreservesPortForPlayback() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"user_info":{"auth":1,"status":"Active"}}"""))
            server.enqueue(MockResponse().setBody("""[{"category_id":7,"category_name":"Notizie"}]"""))
            server.enqueue(MockResponse().setBody("""[{"stream_id":42,"name":"Canale","category_id":7}]"""))
            val account = Account.create(server.url("/").toString(), "user", "password")
            val channel = runBlocking { XtreamRepository().load(account) }.channels.single()
            val liveUrl = account.liveUrl(channel, false)
            assertEquals("http", liveUrl.scheme)
            assertEquals(server.port, liveUrl.port)
            assertEquals("/live/user/password/42.m3u8", liveUrl.encodedPath)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun encodesLiveCredentialsAsPathSegments() {
        val account = Account.create("https://provider.example/iptv", "name/test", "a?b#c")
        val channel = Channel(42, "Canale", "7")
        assertEquals("/iptv/live/name%2Ftest/a%3Fb%23c/42.m3u8", account.liveUrl(channel, false).encodedPath)
        assertEquals("/iptv/live/name%2Ftest/a%3Fb%23c/42.ts", account.liveUrl(channel, true).encodedPath)
    }

    @Test
    fun authenticatesAndImportsCatalogFromHttps() = withProvider { server, repository ->
        server.enqueue(MockResponse().setBody("""{"user_info":{"auth":1,"status":"Active"}}"""))
        server.enqueue(MockResponse().setBody("""[{"category_id":7,"category_name":"Notizie"},null]"""))
        server.enqueue(MockResponse().setBody("""
            [{"stream_id":"42","name":"Canale","category_id":"7"},
             {"stream_id":42,"name":"Duplicato","category_id":7},
             {"name":"Senza identificativo"},null]
        """.trimIndent()))
        val account = Account.create(server.url("/provider").toString(), "a+b", "a&b")
        val result = runBlocking { repository.load(account) }
        assertEquals(listOf(Category("7", "Notizie")), result.categories)
        assertEquals(listOf(Channel(42, "Canale", "7")), result.channels)
        val auth = requireNotNull(server.takeRequest().requestUrl)
        assertEquals("/provider/player_api.php", auth.encodedPath)
        assertEquals("a+b", auth.queryParameter("username"))
        assertEquals("a&b", auth.queryParameter("password"))
        assertNull(auth.queryParameter("action"))
        assertEquals("get_live_categories", server.takeRequest().requestUrl?.queryParameter("action"))
        assertEquals("get_live_streams", server.takeRequest().requestUrl?.queryParameter("action"))
    }

    @Test
    fun skipsCatalogWhenAccountIsInactive() = withProvider { server, repository ->
        server.enqueue(MockResponse().setBody("""{"user_info":{"auth":"1","status":"Expired"}}"""))
        val account = Account.create(server.url("/").toString(), "user", "password")
        assertThrows(AccountRejected::class.java) { runBlocking { repository.load(account) } }
        assertEquals(1, server.requestCount)
    }

    private fun withProvider(test: (MockWebServer, XtreamRepository) -> Unit) {
        val certificate = HeldCertificate.Builder()
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .addSubjectAlternativeName("::1")
            .build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            server.start()
            val client = OkHttpClient.Builder()
                .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
                .followRedirects(false)
                .build()
            test(server, XtreamRepository(client))
        }
    }
}
