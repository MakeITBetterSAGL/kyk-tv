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
import org.json.JSONObject

private const val RELEASES_API = "https://api.github.com/repos/MakeITBetterSAGL/kyk-tv/releases"

@Composable
internal fun AppInformation(tv: Boolean) {
    val context = LocalContext.current
    val info = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    var busy by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<TransferProgress?>(null) }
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
        scope.launch {
            busy = true
            message = null
            update = null
            progress = null
            try {
                val asset = latestStableRelease()
                update = asset.takeIf { it.buildCode > PackageInfoCompat.getLongVersionCode(info) }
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
    Action("Verifica aggiornamenti", tv, { checkOrDownload(false) }, Modifier.fillMaxWidth(), enabled = !busy && !installPending)
    update?.let { Text("${ui("Aggiornamento disponibile")} · ${it.tag} · build ${it.buildCode}") }
    Action("Scarica da GitHub", tv, { checkOrDownload(true) }, Modifier.fillMaxWidth(), enabled = !busy && !installPending)
    if (downloading) {
        Text("Download dell’aggiornamento in corso…")
        progress?.let { Text(transferLabel(it)) }
        val fraction = progress?.fraction
        if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
    message?.let { Text(it) }
}

private suspend fun latestStableRelease(): ReleaseAsset = withContext(Dispatchers.IO) {
    val request = Request.Builder().url("$RELEASES_API/latest").cacheControl(okhttp3.CacheControl.FORCE_NETWORK).build()
    OkHttpClient().newCall(request).execute().use { response ->
        check(response.isSuccessful)
        val payload = requireNotNull(response.body).string()
        releaseAsset(JSONObject(payload)) ?: error("No installable stable release")
    }
}

private fun releaseAsset(release: JSONObject): ReleaseAsset? {
    val tag = release.optString("tag_name")
    if (release.optBoolean("draft") || release.optBoolean("prerelease") || tag.isBlank()) return null
    val buildCode = releaseBuildCode(release.optString("body"))
        ?: throw UpdateFailure("La release non indica un codice di build Android valido.")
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
        ReleaseAsset(tag, url, asset.optLong("size"), asset.optString("digest").removePrefix("sha256:"), buildCode)
    }
}

internal fun releaseBuildCode(notes: String): Long? =
    notes.lineSequence().map(String::trim).filter { it.startsWith("Android versionCode:") }
        .singleOrNull()?.substringAfter(':')?.trim()?.toLongOrNull()?.takeIf { it > 0 }
