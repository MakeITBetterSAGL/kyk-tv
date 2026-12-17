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
import androidx.core.content.pm.PackageInfoCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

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
    close: () -> Unit, download: (String?) -> Unit, play: (String?) -> Unit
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
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Action("Indietro", tv, close, Modifier.focusRequester(focus))
        Text(item.name.orEmpty(), style = MaterialTheme.typography.headlineSmall)
        val poster = posterUrl(account.server, info?.poster ?: item.logo)
        if (poster != null) AsyncImage(poster.toString(), null, imageLoader = loader,
            modifier = Modifier.height(160.dp).width(110.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Riproduci", tv, { play(details?.stream?.extension ?: item.extension) }, selected = true)
            Action("Scarica film", tv, { download(details?.stream?.extension ?: item.extension) })
            if (trailer != null) Action("Guarda trailer", tv, { browserUnavailable = !openExternal(context, trailer) })
        }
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
    retry: () -> Unit, close: () -> Unit, episodes: () -> Unit, resume: (() -> Unit)?
) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val details = result?.getOrNull()
    val info = details?.info
    var browserUnavailable by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Action("Indietro", tv, close, Modifier.focusRequester(focus))
        Text(item.name.orEmpty(), style = MaterialTheme.typography.headlineSmall)
        posterUrl(account.server, info?.poster ?: item.logo)?.let {
            AsyncImage(it.toString(), null, imageLoader = loader, modifier = Modifier.height(160.dp).width(110.dp))
        }
        val trailer = trailerUrl(info?.trailer)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (resume != null) Action("Riprendi episodio", tv, resume)
            Action("Episodi", tv, episodes, enabled = details?.seasons?.isNotEmpty() == true, selected = true)
            if (trailer != null) Action("Guarda trailer", tv, { browserUnavailable = !openExternal(context, trailer) })
        }
        if (browserUnavailable) Text("Nessuna app disponibile per aprire il link.")
        when {
            result == null -> CircularProgressIndicator(Modifier.size(24.dp))
            result.isFailure -> {
                Text("Impossibile caricare gli episodi.")
                Action("Riprova", tv, retry)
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

@Composable
internal fun AppInformation(tv: Boolean) {
    val context = LocalContext.current
    val info = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    var failed by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Text("KYK TV", style = MaterialTheme.typography.titleMedium)
    Text("${ui("Versione")} ${info.versionName} · ${PackageInfoCompat.getLongVersionCode(info)}")
    Text("Player per Android e Android TV")
    Action("Verifica aggiornamenti", tv, {
        scope.launch {
            checking = true
            try {
                val latest = latestReleaseVersion()
                updateStatus = if (isNewerVersion(latest, info.versionName.orEmpty()))
                    "v${latest.removePrefix("v")}" else "Hai già la versione più recente."
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                updateStatus = "Impossibile verificare gli aggiornamenti."
            } finally {
                checking = false
            }
        }
    }, Modifier.fillMaxWidth(), enabled = !checking)
    updateStatus?.let { status ->
        Text(if (status.startsWith("v")) "${ui("Aggiornamento disponibile")} · $status" else status)
    }
    Action("Scarica da GitHub", tv, {
        failed = !openExternal(context, "https://github.com/MakeITBetterSAGL/kyk-tv/releases/latest")
    }, Modifier.fillMaxWidth())
    if (failed) Text("Nessuna app disponibile per aprire il link.")
}

private suspend fun latestReleaseVersion(): String = withContext(Dispatchers.IO) {
    val request = Request.Builder().url("https://api.github.com/repos/MakeITBetterSAGL/kyk-tv/releases/latest").build()
    OkHttpClient().newCall(request).execute().use { response ->
        check(response.isSuccessful)
        JSONObject(requireNotNull(response.body).string()).getString("tag_name")
    }
}

internal fun isNewerVersion(candidate: String, installed: String): Boolean {
    fun version(value: String) = value.removePrefix("v").substringBefore('-').split('.').map { it.toInt() }
    val remote = version(candidate)
    val local = version(installed)
    return (0 until maxOf(remote.size, local.size)).firstNotNullOfOrNull { index ->
        val change = (remote.getOrNull(index) ?: 0).compareTo(local.getOrNull(index) ?: 0)
        change.takeUnless { it == 0 }
    } == 1
}
