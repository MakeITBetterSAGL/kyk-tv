package app.kyktv.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

private const val RELEASES_API = "https://api.github.com/repos/MakeITBetterSAGL/kyk-tv/releases"

@Composable
internal fun AppInformation(tv: Boolean) {
    val context = LocalContext.current
    val info = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    val preferences = remember(context) { context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE) }
    var beta by remember { mutableStateOf(preferences.getBoolean("beta_updates", false)) }
    var busy by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<ReleaseAsset?>(null) }
    var installPending by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun install() {
        message = if (runCatching { AppUpdate.install(context) }.isSuccess) null
            else "Impossibile aprire l’installatore Android."
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (installPending) {
            installPending = false
            if (context.packageManager.canRequestPackageInstalls()) install()
            else message = "Autorizza KYK TV a installare app sconosciute per proseguire."
        }
    }
    fun checkOrDownload(installUpdate: Boolean) {
        val includeBeta = beta
        val selected = update
        scope.launch {
            busy = true
            message = null
            progress = null
            try {
                val asset = if (installUpdate && selected != null) selected else latestReleaseVersion(includeBeta)
                update = asset.takeIf { isNewerVersion(asset.tag, info.versionName.orEmpty()) }
                if (update == null) {
                    message = "Hai già la versione più recente."
                } else if (installUpdate) {
                    downloading = true
                    AppUpdate.download(context, asset) { progress = it }
                    if (context.packageManager.canRequestPackageInstalls()) install()
                    else {
                        installPending = true
                        permission.launch(AppUpdate.permissionIntent(context))
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: UpdateFailure) {
                message = error.description
            } catch (_: Exception) {
                installPending = false
                message = if (installUpdate) "Impossibile scaricare o aprire l’aggiornamento."
                    else "Impossibile verificare gli aggiornamenti."
            } finally {
                busy = false
                downloading = false
            }
        }
    }
    Text("KYK TV", style = MaterialTheme.typography.titleMedium)
    Text("${ui("Versione")} ${info.versionName} · ${PackageInfoCompat.getLongVersionCode(info)}")
    Text("Player per Android e Android TV")
    ToggleSetting(tv, "Includi versioni beta", beta) {
        if (!busy && !installPending) {
            beta = !beta
            preferences.edit().putBoolean("beta_updates", beta).apply()
            message = null
            update = null
        }
    }
    Action("Verifica aggiornamenti", tv, { checkOrDownload(false) }, Modifier.fillMaxWidth(), enabled = !busy && !installPending)
    update?.let { Text("${ui("Aggiornamento disponibile")} · ${it.tag}") }
    Action("Scarica da GitHub", tv, { checkOrDownload(true) }, Modifier.fillMaxWidth(), enabled = !busy && !installPending)
    if (downloading) {
        Text("Download dell’aggiornamento in corso…")
        val fraction = progress
        if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
    message?.let { Text(it) }
}

private suspend fun latestReleaseVersion(beta: Boolean): ReleaseAsset = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(if (beta) "$RELEASES_API?per_page=30" else "$RELEASES_API/latest").build()
    OkHttpClient().newCall(request).execute().use { response ->
        check(response.isSuccessful)
        val payload = requireNotNull(response.body).string()
        val releases = if (beta) JSONArray(payload) else JSONArray().put(JSONObject(payload))
        (0 until releases.length()).mapNotNull { releaseAsset(releases.getJSONObject(it)) }
            .maxWithOrNull { first, second -> compareVersions(first.tag, second.tag) }
            ?: error("No installable release")
    }
}

private fun releaseAsset(release: JSONObject): ReleaseAsset? {
    val tag = release.optString("tag_name")
    if (release.optBoolean("draft") || parseVersion(tag) == null) return null
    val assets = release.optJSONArray("assets") ?: return null
    return (0 until assets.length()).firstNotNullOfOrNull { index ->
        val asset = assets.getJSONObject(index)
        val name = asset.optString("name")
        val url = asset.optString("browser_download_url").toHttpUrlOrNull() ?: return@firstNotNullOfOrNull null
        if (!name.endsWith(".apk", ignoreCase = true) || name.contains("debug", ignoreCase = true) ||
            !url.isHttps || url.host != "github.com" ||
            url.pathSegments != listOf("MakeITBetterSAGL", "kyk-tv", "releases", "download", tag, name)) {
            return@firstNotNullOfOrNull null
        }
        ReleaseAsset(tag, url, asset.optLong("size"), asset.optString("digest").removePrefix("sha256:"))
    }
}

private data class ReleaseVersion(val numbers: List<Int>, val suffix: List<String>)

private fun parseVersion(value: String): ReleaseVersion? {
    val parts = value.removePrefix("v").substringBefore('+').split('-', limit = 2)
    val numbers = parts.first().split('.').map { it.toIntOrNull() ?: return null }
    return ReleaseVersion(numbers, parts.getOrNull(1)?.split('.') ?: emptyList())
}

private fun compareVersions(first: String, second: String): Int {
    val a = parseVersion(first) ?: return -1
    val b = parseVersion(second) ?: return 1
    for (i in 0 until maxOf(a.numbers.size, b.numbers.size)) {
        val comparison = (a.numbers.getOrNull(i) ?: 0).compareTo(b.numbers.getOrNull(i) ?: 0)
        if (comparison != 0) return comparison
    }
    if (a.suffix.isEmpty() || b.suffix.isEmpty()) return a.suffix.isEmpty().compareTo(b.suffix.isEmpty())
    for ((left, right) in a.suffix.zip(b.suffix)) {
        val leftNumber = left.toLongOrNull()
        val rightNumber = right.toLongOrNull()
        val comparison = when {
            leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
            leftNumber != null -> -1
            rightNumber != null -> 1
            else -> left.compareTo(right)
        }
        if (comparison != 0) return comparison
    }
    return a.suffix.size.compareTo(b.suffix.size)
}

internal fun isNewerVersion(candidate: String, installed: String): Boolean = compareVersions(candidate, installed) > 0
