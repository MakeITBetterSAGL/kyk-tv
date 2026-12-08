package app.kyktv.player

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
        val id = requireNotNull(channel.id)
        return server.newBuilder()
            .addPathSegment("live")
            .addPathSegment(username)
            .addPathSegment(password)
            .addPathSegment("$id.$extension")
            .build()
    }
}

data class Category(
    @SerializedName("category_id") val id: String?,
    @SerializedName("category_name") val name: String?
)

data class Channel(
    @SerializedName("stream_id") val id: Long?,
    val name: String?,
    @SerializedName("category_id") val categoryId: String?
)

data class Catalog(val categories: List<Category>, val channels: List<Channel>)

internal data class AuthResponse(@SerializedName("user_info") val user: UserInfo?)
internal data class UserInfo(val auth: String?, val status: String?)

internal interface XtreamApi {
    @GET("player_api.php")
    suspend fun authenticate(@Query("username") username: String, @Query("password") password: String): AuthResponse

    @GET("player_api.php?action=get_live_categories")
    suspend fun categories(@Query("username") username: String, @Query("password") password: String): List<Category?>

    @GET("player_api.php?action=get_live_streams")
    suspend fun channels(@Query("username") username: String, @Query("password") password: String): List<Channel?>
}

class AccountRejected : Exception()

class XtreamRepository(
    private val client: OkHttpClient = OkHttpClient.Builder().followRedirects(false).build()
) {
    suspend fun load(account: Account): Catalog {
        val api = Retrofit.Builder()
            .baseUrl(account.server)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(XtreamApi::class.java)

        val user = api.authenticate(account.username, account.password).user
        if (user?.auth != "1" || (user.status != null && !user.status.equals("active", ignoreCase = true))) {
            throw AccountRejected()
        }
        val categories = api.categories(account.username, account.password).filterNotNull()
            .filter { !it.id.isNullOrBlank() && !it.name.isNullOrBlank() }.distinctBy { it.id }
        val channels = api.channels(account.username, account.password).filterNotNull()
            .filter { (it.id ?: 0L) > 0 && !it.name.isNullOrBlank() }.distinctBy { it.id }
        return Catalog(categories, channels)
    }
}
