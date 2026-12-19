package app.kyktv.player

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

private const val RELEASES = "https://github.com/MakeITBetterSAGL/kyk-tv/releases"
private const val RELEASES_API = "https://api.github.com/repos/MakeITBetterSAGL/kyk-tv/releases"

@Composable
internal fun AppInformation(tv: Boolean) {
    val context = LocalContext.current
    val info = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    val preferences = remember(context) { context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE) }
    var beta by remember { mutableStateOf(preferences.getBoolean("beta_updates", false)) }
    var failed by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Text("KYK TV", style = MaterialTheme.typography.titleMedium)
    Text("${ui("Versione")} ${info.versionName} · ${PackageInfoCompat.getLongVersionCode(info)}")
    Text("Player per Android e Android TV")
    ToggleSetting(tv, "Includi versioni beta", beta) {
        beta = !beta
        preferences.edit().putBoolean("beta_updates", beta).apply()
        message = null
        update = null
    }
    Action("Verifica aggiornamenti", tv, {
        val includeBeta = beta
        scope.launch {
            checking = true
            update = null
            message = null
            try {
                val latest = latestReleaseVersion(includeBeta)
                if (beta == includeBeta) {
                    if (isNewerVersion(latest, info.versionName.orEmpty())) update = latest
                    else message = "Hai già la versione più recente."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (beta == includeBeta) message = "Impossibile verificare gli aggiornamenti."
            } finally {
                checking = false
            }
        }
    }, Modifier.fillMaxWidth(), enabled = !checking)
    message?.let { Text(it) }
    update?.let { Text("${ui("Aggiornamento disponibile")} · $it") }
    Action("Scarica da GitHub", tv, {
        val url = update?.let { "$RELEASES/tag/${android.net.Uri.encode(it)}" }
            ?: if (beta) RELEASES else "$RELEASES/latest"
        failed = !openExternal(context, url)
    }, Modifier.fillMaxWidth())
    if (failed) Text("Nessuna app disponibile per aprire il link.")
}

private suspend fun latestReleaseVersion(beta: Boolean): String = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(if (beta) "$RELEASES_API?per_page=30" else "$RELEASES_API/latest").build()
    OkHttpClient().newCall(request).execute().use { response ->
        check(response.isSuccessful)
        val payload = requireNotNull(response.body).string()
        if (!beta) return@withContext JSONObject(payload).getString("tag_name")
        val releases = JSONArray(payload)
        (0 until releases.length()).map { releases.getJSONObject(it) }
            .filter { release ->
                val assets = release.optJSONArray("assets") ?: JSONArray()
                !release.optBoolean("draft") && (0 until assets.length()).any {
                    assets.getJSONObject(it).optString("name").endsWith(".apk", ignoreCase = true)
                }
            }
            .map { it.getString("tag_name") }.filter { parseVersion(it) != null }
            .maxWithOrNull { first, second -> compareVersions(first, second) }
            ?: error("No installable release")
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
