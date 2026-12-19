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
    fun comparesReleaseVersionsNumerically() {
        assertEquals(true, isNewerVersion("v1.0.0", "0.10.0"))
        assertEquals(true, isNewerVersion("v1.10.0", "1.9.9"))
        assertEquals(false, isNewerVersion("v1.0.0", "1.0.0"))
        assertEquals(true, isNewerVersion("v1.2.0-beta.2", "1.1.1"))
        assertEquals(true, isNewerVersion("v1.2.0-beta.10", "1.2.0-beta.2"))
        assertEquals(false, isNewerVersion("v1.2.0-beta.2", "1.2.0"))
    }

    @Test
    fun loadsMovieDetailsFromTheVodEndpoint() = withProvider { server, repository ->
        server.enqueue(MockResponse().setBody("""
            {"info":{"plot":"Trama","rating":8,"reviews":[{"content":"Recensione"}],
            "youtube_trailer":"abcdefghijk"},"movie_data":{"stream_id":44,"container_extension":"mkv"}}
        """.trimIndent()))
        val account = Account.create(server.url("/").toString(), "user", "password")
        val movie = runBlocking { repository.movie(account, 44) }
        assertEquals("Trama", movie.info?.plot)
        assertEquals(listOf("Recensione"), movie.info?.reviewTexts())
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", trailerUrl(movie.info?.trailer))
        assertEquals(null, trailerUrl("http://example.org/trailer"))
        assertEquals("mkv", movie.stream?.extension)
        val request = requireNotNull(server.takeRequest().requestUrl)
        assertEquals("get_vod_info", request.queryParameter("action"))
        assertEquals("44", request.queryParameter("vod_id"))
    }

    @Test
    fun fetchesGuideAndDecodesProviderTextAndTimestamps() = withProvider { server, repository ->
        server.enqueue(MockResponse().setBody("""
            {"epg_listings":[{"title":"Tm90aXppYXJpbw==","description":"News bulletin",
            "start_timestamp":"1735041600","stop_timestamp":1735045200000},
            {"title":"Sport in diretta","start_timestamp":1735045200}]}
        """.trimIndent()))
        val account = Account.create(server.url("/").toString(), "user", "password")
        val programs = runBlocking { repository.guide(account, 42, 8) }
        assertEquals(listOf("Notiziario", "Sport in diretta"), programs.map { it.title })
        assertEquals(1735045200L, programs.first().endSeconds)
        assertEquals("News bulletin", programs.first().description)
        val request = requireNotNull(server.takeRequest().requestUrl)
        assertEquals("get_short_epg", request.queryParameter("action"))
        assertEquals("42", request.queryParameter("stream_id"))
        assertEquals("8", request.queryParameter("limit"))
    }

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
            server.enqueue(MockResponse().setBody("""[{"stream_id":42,"name":"Canale","category_id":7,"num":123}]"""))
            val account = Account.create(server.url("/").toString(), "user", "password")
            val channel = runBlocking { XtreamRepository().load(account) }.channels.single()
            val liveUrl = account.liveUrl(channel, false)
            assertEquals("http", liveUrl.scheme)
            assertEquals(server.port, liveUrl.port)
            assertEquals("/live/user/password/42.m3u8", liveUrl.encodedPath)
            assertEquals("123", channel.number)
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

    @Test
    fun importsFilmsSeriesAndSeasonEpisodes() = withProvider { server, repository ->
        server.enqueue(MockResponse().setBody("""[{"category_id":"1","category_name":"Cinema"}]"""))
        server.enqueue(MockResponse().setBody("""
            [{"stream_id":"15","category_id":1,"name":"Film","container_extension":"mkv"}]
        """.trimIndent()))
        server.enqueue(MockResponse().setBody("""[{"category_id":"1","category_name":"Serie TV"}]"""))
        server.enqueue(MockResponse().setBody("""[{"series_id":25,"category_id":1,"name":"Serie"}]"""))
        server.enqueue(MockResponse().setBody("""
            {"episodes":{"2":[{"id":"41","episode_num":"2","container_extension":"mp4"},
                              {"id":40,"episode_num":1,"container_extension":"mkv"}],
                         "1":[{"id":"31","season":1,"episode_num":1},null]}}
        """.trimIndent()))
        val account = Account.create(server.url("/iptv").toString(), "user", "password")
        runBlocking {
            val films = repository.catalog(account, CatalogSection.MOVIES)
            val film = films.channels.single()
            assertEquals("Cinema", films.categories.single().name)
            assertEquals("/iptv/movie/user/password/15.mkv",
                account.streamUrl("movie", requireNotNull(film.id), film.extension).encodedPath)

            val series = repository.catalog(account, CatalogSection.SERIES)
            assertEquals("Serie TV", series.categories.single().name)
            val seasons = repository.seasons(account, requireNotNull(series.channels.single().id))
            assertEquals(listOf(1, 2), seasons.map { it.number })
            assertEquals(listOf(40L, 41L), seasons[1].episodes.map { it.id })
            val episode = seasons[1].episodes.first()
            assertEquals("/iptv/series/user/password/40.mkv",
                account.streamUrl("series", requireNotNull(episode.id), episode.extension).encodedPath)
        }
        val requests = List(5) { requireNotNull(server.takeRequest().requestUrl) }
        assertEquals(
            listOf("get_vod_categories", "get_vod_streams", "get_series_categories", "get_series", "get_series_info"),
            requests.map { it.queryParameter("action") }
        )
        assertEquals("25", requests.last().queryParameter("series_id"))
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
