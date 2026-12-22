package app.kyktv.player

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.io.File

internal object MediaDownloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updates = MutableStateFlow(DownloadStatus())
    val status = updates.asStateFlow()
    private var job: Job? = null
    private val client = OkHttpClient.Builder().followSslRedirects(false).build()

    fun needsStoragePermission(context: Context): Boolean =
        Build.VERSION.SDK_INT <= 28 && downloadFolder(context) == null &&
            !context.getSharedPreferences("device", Context.MODE_PRIVATE).getBoolean("private_downloads", false) &&
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    fun start(context: Context, account: Account, items: List<Playback>) {
        if (job?.isCompleted == false || items.isEmpty()) return
        val folder = downloadFolder(context)
        val privateStorage = context.getSharedPreferences("device", Context.MODE_PRIVATE).getBoolean("private_downloads", false)
        val accountKey = LibraryPreferences(context, account).accountKey
        updates.value = DownloadStatus(running = true, total = items.size)
        job = scope.launch {
            var completed = 0
            var failed = 0
            var savedLocally = 0
            var failure: String? = null
            try {
                for (item in items) {
                    ensureActive()
                    updates.value = DownloadStatus(true, completed, failed, items.size, savedLocally, item.title, error = failure)
                    try {
                        val uri = try {
                            save(context, folder, privateStorage, account, item)
                        } catch (_: SharedStorageWriteException) {
                            save(context, null, true, account, item)
                        }
                        if (uri.scheme == "file" && uri.path?.startsWith(context.filesDir.absolutePath + "/") == true) savedLocally++
                        item.seriesId?.let { id ->
                            FavoritesDatabase.get(context).offlineEpisodes().save(OfflineEpisode(
                                accountKey, item.id, id, item.seriesTitle ?: item.title, item.seriesCategory, item.title, uri.toString()
                            ))
                        }
                        if (item.directory == "movie") {
                            FavoritesDatabase.get(context).offlineMovies().save(OfflineMovie(accountKey, item.id, uri.toString()))
                        }
                        completed++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        failed++
                        failure = "${item.title} · ${downloadError(error)}"
                    }
                    updates.value = DownloadStatus(true, completed, failed, items.size, savedLocally, item.title, error = failure)
                }
            } finally {
                updates.value = DownloadStatus(false, completed, failed, items.size, savedLocally, error = failure)
            }
        }.also { active ->
            active.invokeOnCompletion { updates.value = updates.value.copy(running = false) }
        }
    }

    fun cancel() { job?.cancel() }

    private fun localFile(context: Context, account: Account, item: Playback): File {
        val accountKey = LibraryPreferences(context, account).accountKey
        val extension = account.streamUrl(item.directory, item.id, item.extension).pathSegments.last().substringAfterLast('.').lowercase()
        return File(context.filesDir, "downloads/$accountKey/${item.directory}/${item.id}.$extension")
    }

    fun localUri(context: Context, account: Account, item: Playback): Uri? {
        if (item.live) return null
        val file = localFile(context, account, item)
        return if (file.isFile) Uri.fromFile(file) else null
    }

    private suspend fun save(context: Context, folder: Uri?, privateStorage: Boolean, account: Account, item: Playback): Uri {
        val url = account.streamUrl(item.directory, item.id, item.extension)
        val extension = url.pathSegments.last().substringAfterLast('.').lowercase()
        if (extension in listOf("m3u", "m3u8", "mpd", "ism")) throw DownloadProblem("Il provider offre una playlist, non un file scaricabile.")
        val title = item.title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim(' ', '.').take(80).ifBlank { "KYK TV" }
        val name = "$title-${item.id}.$extension"
        val resolver = context.contentResolver
        val internalFile = localFile(context, account, item)
        if (internalFile.isFile) return Uri.fromFile(internalFile)
        val stage = downloadMediaToStage(client, url, internalFile) { progress ->
            updates.value = updates.value.copy(transfer = progress)
        }
        var document: Uri? = null
        var temporary: File? = null
        var sharedFile: Uri? = null
        var complete = false
        var targetFile = internalFile
        try {
            run {
                val type = stage.mimeType
                val sharedOutput = try {
                    if (privateStorage) null
                    else if (folder == null && Build.VERSION.SDK_INT >= 29) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, name)
                            put(MediaStore.Downloads.MIME_TYPE, type)
                            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/KYK TV")
                            put(MediaStore.Downloads.IS_PENDING, 1)
                        }
                        val created = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
                        sharedFile = created
                        requireNotNull(resolver.openOutputStream(created, "w"))
                    } else if (folder != null) {
                        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
                        val mime = type
                        val created = requireNotNull(DocumentsContract.createDocument(resolver, parent, mime, name))
                        document = created
                        requireNotNull(resolver.openOutputStream(created, "w"))
                    } else if (Build.VERSION.SDK_INT <= 28 &&
                        context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
                        @Suppress("DEPRECATION")
                        val publicFolder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "KYK TV")
                        check(publicFolder.isDirectory || publicFolder.mkdirs())
                        val publicFile = File(publicFolder, name)
                        if (publicFile.isFile) {
                            stage.file.delete()
                            return Uri.fromFile(publicFile)
                        }
                        val partial = File.createTempFile("video-", ".part", publicFolder)
                        temporary = partial
                        targetFile = publicFile
                        partial.outputStream()
                    } else null
                } catch (_: Exception) {
                    sharedFile?.let { runCatching { resolver.delete(it, null, null) } }
                    document?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
                    sharedFile = null
                    document = null
                    null
                }
                if (sharedOutput == null) {
                    check(stage.file.renameTo(internalFile))
                    complete = true
                    return Uri.fromFile(internalFile)
                }
                try {
                    sharedOutput.use { destination ->
                        stage.file.inputStream().use { source ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = source.read(buffer)
                                if (count < 0) break
                                destination.write(buffer, 0, count)
                            }
                        }
                    }
                } catch (error: java.io.IOException) {
                    throw SharedStorageWriteException(error)
                }
                temporary?.let { if (!it.renameTo(targetFile)) throw DownloadProblem("Impossibile salvare il file nella cartella scelta.") }
                if (Build.VERSION.SDK_INT >= 29) sharedFile?.let {
                    val finalized = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    try {
                        check(resolver.update(it, finalized, null, null) > 0)
                    } catch (error: Exception) {
                        throw SharedStorageWriteException(error)
                    }
                }
                complete = true
                stage.file.delete()
                return document ?: sharedFile ?: Uri.fromFile(targetFile)
            }
        } finally {
            if (!complete) {
                temporary?.delete()
                sharedFile?.let { runCatching { resolver.delete(it, null, null) } }
                document?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            }
        }
    }
}

internal class DownloadProblem(val description: String) : Exception()

private fun downloadError(error: Exception): String = when (error) {
    is DownloadProblem -> error.description
    is SecurityException, is java.io.FileNotFoundException -> "Accesso negato alla cartella o al file."
    is java.net.UnknownHostException -> "Indirizzo del provider non raggiungibile."
    is java.net.SocketTimeoutException -> "Il provider non ha risposto in tempo."
    is java.io.IOException -> "Connessione interrotta o memoria del dispositivo non disponibile."
    else -> "Impossibile completare il download."
}

private class SharedStorageWriteException(cause: Exception) : Exception(cause)

internal data class DownloadStatus(val running: Boolean = false, val completed: Int = 0, val failed: Int = 0, val total: Int = 0, val savedLocally: Int = 0,
    val title: String? = null, val transfer: TransferProgress = TransferProgress(), val error: String? = null
)

private fun downloadFolder(context: Context): Uri? =
    context.getSharedPreferences("device", Context.MODE_PRIVATE).getString("download_folder", null)?.let(Uri::parse)

@Composable
internal fun DownloadIndicator(status: DownloadStatus) {
    if (status.running) {
        androidx.compose.foundation.layout.Row(
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(androidx.compose.ui.unit.Dp(8f)),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            val fraction = status.transfer.fraction
            if (fraction == null) androidx.compose.material3.CircularProgressIndicator()
            else androidx.compose.material3.CircularProgressIndicator(progress = { fraction })
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(transferLabel(status.transfer))
                Text("${ui("File")} ${status.completed + status.failed + 1}/${status.total}")
                status.title?.let { Text(it, maxLines = 1) }
            }
        }
    }
    status.error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
}

@Composable
internal fun DownloadSettings(tv: Boolean) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("device", Context.MODE_PRIVATE) }
    var folder by remember(context) { mutableStateOf(downloadFolder(context)) }
    var privateStorage by remember(context) { mutableStateOf(preferences.getBoolean("private_downloads", false)) }
    var failure by remember { mutableStateOf(false) }
    val status by MediaDownloads.status.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val selected = result.data?.data
        val flags = (result.data?.flags ?: 0) and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (result.resultCode == android.app.Activity.RESULT_OK && selected != null) {
            failure = runCatching {
                check(flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
                context.contentResolver.takePersistableUriPermission(selected, flags)
                preferences.edit().putString("download_folder", selected.toString()).remove("private_downloads").apply()
                folder = selected
                privateStorage = false
            }.isFailure
        }
    }
    Text("Cartella dei download")
    Text(if (privateStorage) "Cartella interna di KYK TV" else folder?.let { runCatching { DocumentsContract.getTreeDocumentId(it) }.getOrNull() }
        ?: if (Build.VERSION.SDK_INT >= 29) "Download/KYK TV" else "Cartella interna di KYK TV")
    Action("Scegli cartella", tv, {
        val intent = ActivityResultContracts.OpenDocumentTree().createIntent(context, folder).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
        failure = runCatching { picker.launch(intent) }.isFailure
    }, enabled = !status.running)
    Action("Usa memoria interna dell’app", tv, {
        preferences.edit().remove("download_folder").putBoolean("private_downloads", true).apply()
        privateStorage = true
        folder = null
        failure = false
    }, enabled = !status.running && !privateStorage)
    Action("Usa cartella predefinita", tv, {
        preferences.edit().remove("download_folder").remove("private_downloads").apply()
        privateStorage = false
        folder = null
        failure = false
    }, enabled = !status.running && (folder != null || privateStorage))
    if (failure) Text("Impossibile accedere alla cartella selezionata.")
    if (status.total > 0) {
        DownloadIndicator(status)
        Text("${status.completed} / ${status.total}")
        if (status.savedLocally > 0) Text("File nella memoria interna dell’app: ${status.savedLocally}")
        if (status.failed > 0) Text("Alcuni download non sono riusciti.")
        if (status.running) Action("Interrompi download", tv, MediaDownloads::cancel)
    }
}

@Composable
internal fun StartupSettings(tv: Boolean, appearance: AppearancePreferences) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    ToggleSetting(tv, "Apri KYK TV all’avvio", appearance.launchOnBoot) {
        val enable = !appearance.launchOnBoot
        appearance.setBootLaunch(enable)
        if (enable && android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    Text("Da Android 10 il sistema può bloccare l’apertura automatica. Se le notifiche sono abilitate, KYK TV può inviare un avviso da cui aprire l’app.")
    if (appearance.launchOnBoot) {
        val preferences = remember(context) { bootDiagnostics(context) }
        val lastBoot = preferences.getLong("received_at", 0L)
        if (lastBoot == 0L) {
            Text("Nessun evento di riavvio registrato da quando è disponibile questa diagnostica.")
        } else {
            val date = android.text.format.DateFormat.getDateFormat(context).format(java.util.Date(lastBoot))
            val time = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(lastBoot))
            Text("${ui("Ultimo evento di riavvio ricevuto")} · $date $time")
            if (Build.VERSION.SDK_INT >= 29) {
                Text(if (preferences.getBoolean("notification_requested", false)) "Notifica di avvio inviata al sistema."
                    else "Notifica di avvio non inviata.")
            }
        }
    }
}
