package app.kyktv.player

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

class Account private constructor(val server: HttpUrl, val username: String, val password: String) {
    companion object {
        fun create(server: String, username: String, password: String): Account {
            val address = server.trim()
            val url = address.toHttpUrlOrNull()
            require(
                url != null && address.startsWith("${url.scheme}://", ignoreCase = true)
                    && url.username.isEmpty() && url.password.isEmpty()
                    && url.query == null && url.fragment == null
            ) { "Inserisci l’indirizzo HTTP o HTTPS del provider." }
            require(username.isNotBlank() && password.isNotBlank()) { "Inserisci nome utente e password." }
            val baseUrl = if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
            return Account(baseUrl, username.trim(), password)
        }
    }

    fun liveUrl(channel: Channel, transportStream: Boolean): HttpUrl {
        val extension = if (transportStream) "ts" else "m3u8"
        return streamUrl("live", requireNotNull(channel.id), extension)
    }

    fun streamUrl(directory: String, id: Long, extension: String?): HttpUrl {
        val format = extension?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,10}")) } ?: "mp4"
        return server.newBuilder()
            .addPathSegment(directory)
            .addPathSegment(username)
            .addPathSegment(password)
            .addPathSegment("$id.$format")
            .build()
    }
}

data class Category(
    @SerializedName("category_id") val id: String?,
    @SerializedName("category_name") val name: String?
)

data class Channel(
    @SerializedName(value = "stream_id", alternate = ["series_id"]) val id: Long?,
    val name: String?,
    @SerializedName("category_id") val categoryId: String?,
    @SerializedName("container_extension") val extension: String? = null,
    @SerializedName("num") val number: String? = null,
    @SerializedName(value = "stream_icon", alternate = ["cover", "cover_big", "movie_image"]) val logo: String? = null,
    @SerializedName("epg_channel_id") val epgChannelId: String? = null,
    @SerializedName(value = "resolution", alternate = ["video_resolution", "quality"]) val resolution: JsonElement? = null
)

data class Catalog(val categories: List<Category>, val channels: List<Channel>) {
    val categoryIds: Set<String> by lazy { categories.mapNotNull { it.id }.toSet() }
}

enum class CatalogSection(val label: String, val categoriesAction: String, val itemsAction: String) {
    LIVE("Diretta", "get_live_categories", "get_live_streams"),
    MOVIES("Film", "get_vod_categories", "get_vod_streams"),
    SERIES("Serie", "get_series_categories", "get_series")
}

data class Episode(
    val id: Long?,
    val title: String?,
    @SerializedName("episode_num") val number: Int?,
    val season: Int?,
    @SerializedName("container_extension") val extension: String?
)

data class Season(val number: Int, val episodes: List<Episode>)
internal data class SeriesResponse(val episodes: JsonElement?, val info: MovieInfo?)
internal data class SeriesDetails(val seasons: List<Season>, val info: MovieInfo?)
internal data class AuthResponse(@SerializedName("user_info") val user: UserInfo?)
internal data class UserInfo(val auth: String?, val status: String?)

internal interface XtreamApi {
    @GET("player_api.php")
    suspend fun authenticate(@Query("username") username: String, @Query("password") password: String): AuthResponse

    @GET("player_api.php")
    suspend fun categories(
        @Query("action") action: String, @Query("username") username: String, @Query("password") password: String
    ): List<Category?>

    @GET("player_api.php")
    suspend fun channels(
        @Query("action") action: String, @Query("username") username: String, @Query("password") password: String
    ): List<Channel?>

    @GET("player_api.php?action=get_series_info")
    suspend fun series(
        @Query("series_id") id: Long, @Query("username") username: String, @Query("password") password: String
    ): SeriesResponse

    @GET("player_api.php?action=get_vod_info")
    suspend fun movie(
        @Query("vod_id") id: Long, @Query("username") username: String, @Query("password") password: String
    ): MovieResponse

    @GET("player_api.php?action=get_short_epg")
    suspend fun epg(
        @Query("stream_id") id: Long, @Query("limit") limit: Int,
        @Query("username") username: String, @Query("password") password: String
    ): EpgResponse
}

class AccountRejected : Exception()

class XtreamRepository(
    private val client: OkHttpClient = OkHttpClient.Builder().followRedirects(false).build()
) {
    private val gson = Gson()

    internal suspend fun movie(account: Account, id: Long): MovieResponse =
        api(account).movie(id, account.username, account.password)

    internal suspend fun guide(account: Account, id: Long, limit: Int): List<Program> =
        api(account).epg(id, limit, account.username, account.password).listings.orEmpty()
            .filterNotNull().mapNotNull(EpgEntry::program).distinct()
            .sortedWith(compareBy({ it.startSeconds ?: Long.MAX_VALUE }, { it.start }))
            .take(limit)

    private fun api(account: Account): XtreamApi =
        Retrofit.Builder()
            .baseUrl(account.server)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(XtreamApi::class.java)

    suspend fun load(account: Account): Catalog {
        val user = api(account).authenticate(account.username, account.password).user
        if (user?.auth != "1" || (user.status != null && !user.status.equals("active", ignoreCase = true))) {
            throw AccountRejected()
        }
        return catalog(account, CatalogSection.LIVE)
    }

    suspend fun catalog(account: Account, section: CatalogSection): Catalog {
        val api = api(account)
        val categories = api.categories(section.categoriesAction, account.username, account.password).filterNotNull()
            .filter { !it.id.isNullOrBlank() && !it.name.isNullOrBlank() }.distinctBy { it.id }
        val channels = api.channels(section.itemsAction, account.username, account.password).filterNotNull()
            .filter { (it.id ?: 0L) > 0 && !it.name.isNullOrBlank() }.distinctBy { it.id }
        return Catalog(categories, channels)
    }

    suspend fun seasons(account: Account, id: Long): List<Season> = seriesDetails(account, id).seasons

    internal suspend fun seriesDetails(account: Account, id: Long): SeriesDetails {
        val response = api(account).series(id, account.username, account.password)
        val episodes = response.episodes ?: return SeriesDetails(emptyList(), response.info)
        val groups = when {
            episodes.isJsonObject -> episodes.asJsonObject.entrySet().map { it.key.toIntOrNull() to it.value }
            episodes.isJsonArray && episodes.asJsonArray.any { it.isJsonObject } -> listOf(null to episodes)
            episodes.isJsonArray -> episodes.asJsonArray.mapIndexed { index, value -> index to value }
            else -> emptyList()
        }
        val seasons = groups.flatMap { (number, group) ->
            if (!group.isJsonArray) emptyList() else group.asJsonArray.mapNotNull { item ->
                if (!item.isJsonObject) return@mapNotNull null
                val episode = gson.fromJson(item, Episode::class.java)
                if ((episode.id ?: 0L) <= 0) null else (episode.season ?: number ?: 1) to episode
            }
        }.groupBy({ it.first }, { it.second }).toSortedMap().map { (number, items) ->
            Season(number, items.distinctBy { it.id }.sortedBy { it.number ?: Int.MAX_VALUE })
        }
        return SeriesDetails(seasons, response.info)
    }
}
