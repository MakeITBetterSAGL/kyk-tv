package app.kyktv.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.AsyncImage
import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class MovieResponse(@SerializedName("info") val info: MovieInfo?, @SerializedName("movie_data") val stream: Channel?)

internal data class MovieInfo(
    val description: String?, val plot: String?, val rating: String?, val reviews: JsonElement?,
    @SerializedName(value = "youtube_trailer", alternate = ["trailer"]) val trailer: String?,
    @SerializedName(value = "movie_image", alternate = ["cover_big", "cover"]) val poster: String?
) {
    fun reviewTexts(): List<String> {
        val value = reviews ?: return emptyList()
        val entries = if (value.isJsonArray) value.asJsonArray.toList() else listOf(value)
        return entries.mapNotNull { entry ->
            val candidate = if (entry.isJsonObject) entry.asJsonObject.get("content") ?: entry.asJsonObject.get("review") else entry
            candidate?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.takeIf { it.isNotBlank() }
        }
    }
}

internal fun posterUrl(server: HttpUrl, path: String?): HttpUrl? =
    path?.takeIf { it.isNotBlank() }?.let(server::resolve)
        ?.takeIf { (!server.isHttps || it.isHttps) && it.username.isEmpty() && it.password.isEmpty() }

internal fun trailerUrl(value: String?): String? {
    val text = value?.trim().orEmpty()
    if (text.matches(Regex("[A-Za-z0-9_-]{11}"))) return "https://www.youtube.com/watch?v=$text"
    return text.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }?.toString()
}

internal fun openExternal(context: Context, url: String): Boolean =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess

@Composable
internal fun MovieDetails(
    tv: Boolean, account: Account, item: Channel, repository: XtreamRepository, loader: ImageLoader,
    download: (String?) -> Unit, play: (String?, String?) -> Unit
) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    var refresh by remember { mutableIntStateOf(0) }
    var result by remember(item.id) { mutableStateOf<Result<MovieResponse>?>(null) }
    var browserUnavailable by remember { mutableStateOf(false) }
    LaunchedEffect(item.id, refresh) {
        result = null
        try {
            result = Result.success(repository.movie(account, requireNotNull(item.id)))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            result = Result.failure(error)
        }
    }
    val details = result?.getOrNull()
    val info = details?.info
    val trailer = trailerUrl(info?.trailer)
    val extension = details?.stream?.extension ?: item.extension
    val movieId = requireNotNull(item.id)
    val accountKey = remember(account) { LibraryPreferences(context, account).accountKey }
    val dao = remember(context) { FavoritesDatabase.get(context).offlineMovies() }
    val flow = remember(dao, accountKey, movieId) { dao.observe(accountKey, movieId) }
    val record by flow.collectAsStateWithLifecycle(initialValue = null)
    val downloads by MediaDownloads.status.collectAsStateWithLifecycle()
    var deletedUri by remember(item.id) { mutableStateOf<String?>(null) }
    val offlineUri = (record?.uri ?: MediaDownloads.localUri(context, account, Playback(item.name.orEmpty(), "movie", movieId, extension))?.toString())
        ?.takeUnless { it == deletedUri }
    LaunchedEffect(downloads.running) { if (downloads.running) deletedUri = null }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(item.name.orEmpty(), style = MaterialTheme.typography.headlineSmall)
        val poster = posterUrl(account.server, info?.poster ?: item.logo)
        if (poster != null) AsyncImage(poster.toString(), null, imageLoader = loader,
            modifier = Modifier.height(160.dp).width(110.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Riproduci", tv, { play(extension, offlineUri) }, Modifier.focusRequester(focus), selected = true)
            if (offlineUri == null) Action("Scarica film", tv, { download(extension) })
            else DeleteDownloadAction(tv, item.name.orEmpty(), offlineUri, enabled = !downloads.running) {
                dao.delete(accountKey, movieId, offlineUri)
                deletedUri = offlineUri
            }
            if (trailer != null) Action("Guarda trailer", tv, { browserUnavailable = !openExternal(context, trailer) })
        }
        DownloadIndicator(downloads)
        if (browserUnavailable) Text("Nessuna app disponibile per aprire il link.")
        when {
            result == null -> CircularProgressIndicator(Modifier.size(24.dp))
            result?.isFailure == true -> {
                Text("Impossibile caricare la scheda del film.")
                Action("Riprova", tv, { refresh++ })
            }
            else -> {
                MediaDescription(info)
                if (trailer == null) Text("Trailer non disponibile.")
            }
        }
    }
    LaunchedEffect(tv) { if (tv) focus.requestFocus() }
}

@Composable
internal fun MediaDescription(info: MovieInfo?) {
    info?.description?.takeIf { it.isNotBlank() }?.let {
        Text("Descrizione", style = MaterialTheme.typography.titleMedium)
        Text(it)
    }
    info?.plot?.takeIf { it.isNotBlank() && it != info.description }?.let {
        Text("Trama", style = MaterialTheme.typography.titleMedium)
        Text(it)
    }
    if (info?.description.isNullOrBlank() && info?.plot.isNullOrBlank()) Text("Trama e descrizione non disponibili.")
    Text("Recensioni", style = MaterialTheme.typography.titleMedium)
    info?.rating?.takeIf { it.isNotBlank() }?.let { Text("${ui("Valutazione")} · $it") }
    val reviews = info?.reviewTexts().orEmpty()
    if (reviews.isEmpty()) Text("Nessuna recensione fornita dal provider.")
    reviews.forEach { Text(it) }
}

@Composable
internal fun SeriesInformation(
    tv: Boolean, account: Account, item: Channel, result: Result<SeriesDetails>?, loader: ImageLoader,
    retry: () -> Unit, episodes: () -> Unit, resume: (() -> Unit)?
) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val details = result?.getOrNull()
    val info = details?.info
    var browserUnavailable by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(item.name.orEmpty(), style = MaterialTheme.typography.headlineSmall)
        posterUrl(account.server, info?.poster ?: item.logo)?.let {
            AsyncImage(it.toString(), null, imageLoader = loader, modifier = Modifier.height(160.dp).width(110.dp))
        }
        val trailer = trailerUrl(info?.trailer)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (resume != null) Action("Riprendi episodio", tv, resume)
            Action("Episodi", tv, episodes, Modifier.focusRequester(focus), enabled = details?.seasons?.isNotEmpty() == true, selected = true)
            if (trailer != null) Action("Guarda trailer", tv, { browserUnavailable = !openExternal(context, trailer) })
        }
        val downloads by MediaDownloads.status.collectAsStateWithLifecycle()
        DownloadIndicator(downloads)
        if (browserUnavailable) Text("Nessuna app disponibile per aprire il link.")
        when {
            result == null -> CircularProgressIndicator(Modifier.size(24.dp))
            result.isFailure -> {
                Text("Impossibile caricare gli episodi.")
                Action("Riprova", tv, retry, Modifier.focusRequester(focus))
            }
            else -> {
                MediaDescription(info)
                if (trailer == null) Text("Trailer non disponibile.")
                if (details?.seasons.isNullOrEmpty()) Text("Nessun episodio disponibile.")
            }
        }
    }
    LaunchedEffect(tv) { if (tv) focus.requestFocus() }
}
