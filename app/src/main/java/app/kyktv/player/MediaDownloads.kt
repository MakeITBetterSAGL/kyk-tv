package app.kyktv.player

import android.content.ContentValues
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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

internal object MediaDownloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updates = MutableStateFlow(DownloadStatus())
    val status = updates.asStateFlow()
    private var job: Job? = null
    private val client = OkHttpClient.Builder().followSslRedirects(false).build()

    fun start(context: Context, account: Account, items: List<Playback>) {
        if (job?.isCompleted == false || items.isEmpty()) return
        val folder = downloadFolder(context)
        updates.value = DownloadStatus(running = true, total = items.size)
        job = scope.launch {
            var completed = 0
            var failed = 0
            try {
                for (item in items) {
                    ensureActive()
                    try {
                        save(context, folder, account, item)
                        completed++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed++
                    }
                    updates.value = DownloadStatus(true, completed, failed, items.size)
                }
            } finally {
                updates.value = DownloadStatus(false, completed, failed, items.size)
            }
        }.also { active ->
            active.invokeOnCompletion { updates.value = updates.value.copy(running = false) }
        }
    }

    fun cancel() { job?.cancel() }

    private suspend fun save(context: Context, folder: Uri?, account: Account, item: Playback) {
        val url = account.streamUrl(item.directory, item.id, item.extension)
        val extension = url.pathSegments.last().substringAfterLast('.').lowercase()
        require(extension !in listOf("m3u", "m3u8", "mpd", "ism"))
        val title = item.title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim(' ', '.').take(80).ifBlank { "KYK TV" }
        val name = "$title-${item.id}.$extension"
        val resolver = context.contentResolver
        val directory = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads")
        var document: Uri? = null
        var temporary: File? = null
        var sharedFile: Uri? = null
        var complete = false
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                check(response.isSuccessful && response.code != 206)
                val body = requireNotNull(response.body)
                val type = body.contentType()
                check(type == null || type.type == "video" || type.subtype in listOf("octet-stream", "mp4", "x-matroska"))
                val output = if (folder == null && Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, type?.toString() ?: "application/octet-stream")
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/KYK TV")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val created = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
                    sharedFile = created
                    requireNotNull(resolver.openOutputStream(created, "w"))
                } else if (folder == null) {
                    check(directory.isDirectory || directory.mkdirs())
                    if (File(directory, name).isFile) return
                    File.createTempFile("video-", ".part", directory).also { temporary = it }.outputStream()
                } else {
                    val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
                    val mime = type?.toString() ?: "application/octet-stream"
                    val created = requireNotNull(DocumentsContract.createDocument(resolver, parent, mime, name))
                    document = created
                    requireNotNull(resolver.openOutputStream(created, "w"))
                }
                var bytes = 0L
                output.use { destination ->
                    val source = body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        destination.write(buffer, 0, count)
                        bytes += count
                    }
                }
                check(bytes > 0 && (body.contentLength() < 0 || bytes == body.contentLength()))
                temporary?.let { check(it.renameTo(File(directory, name))) }
                if (Build.VERSION.SDK_INT >= 29) sharedFile?.let {
                    val finalized = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    check(resolver.update(it, finalized, null, null) > 0)
                }
                complete = true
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

internal data class DownloadStatus(val running: Boolean = false, val completed: Int = 0, val failed: Int = 0, val total: Int = 0)

private fun downloadFolder(context: Context): Uri? =
    context.getSharedPreferences("device", Context.MODE_PRIVATE).getString("download_folder", null)?.let(Uri::parse)

@Composable
internal fun DownloadSettings(tv: Boolean) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("device", Context.MODE_PRIVATE) }
    var folder by remember(context) { mutableStateOf(downloadFolder(context)) }
    var failure by remember { mutableStateOf(false) }
    val status by MediaDownloads.status.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { selected ->
        if (selected != null) {
            failure = runCatching {
                context.contentResolver.takePersistableUriPermission(selected,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                preferences.edit().putString("download_folder", selected.toString()).apply()
                folder = selected
            }.isFailure
        }
    }
    Text("Cartella dei download")
    Text(folder?.let { runCatching { DocumentsContract.getTreeDocumentId(it) }.getOrNull() }
        ?: if (Build.VERSION.SDK_INT >= 29) "Download/KYK TV" else "Cartella interna di KYK TV")
    Action("Scegli cartella", tv, { failure = runCatching { picker.launch(folder) }.isFailure }, enabled = !status.running)
    Action("Usa cartella predefinita", tv, {
        preferences.edit().remove("download_folder").apply()
        folder = null
        failure = false
    }, enabled = !status.running && folder != null)
    if (failure) Text("Impossibile accedere alla cartella selezionata.")
    if (status.total > 0) {
        if (status.running) Text("Download in corso…")
        Text("${status.completed} / ${status.total}")
        if (status.failed > 0) Text("Alcuni download non sono riusciti.")
        if (status.running) Action("Annulla download", tv, MediaDownloads::cancel)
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
    Text("Se Android impedisce l’apertura automatica, KYK TV può mostrare una notifica.")
}
