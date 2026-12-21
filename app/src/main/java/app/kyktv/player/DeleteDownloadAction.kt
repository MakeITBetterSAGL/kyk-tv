package app.kyktv.player

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DeleteDownloadAction(
    tv: Boolean, title: String, uri: String, enabled: Boolean = true, removeRecord: suspend () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember(uri) { mutableStateOf(false) }
    var busy by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    CompactAction(tv, { failed = false; confirm = true }, Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp),
        enabled && !busy, selected = false, category = false, icon = true) {
        Icon(painterResource(R.drawable.ic_delete_download), ui("Elimina download"), Modifier.size(20.dp))
    }
    if (confirm) AlertDialog(
        onDismissRequest = { if (!busy) confirm = false },
        title = { Text("Eliminare il download?") },
        text = { Text(if (failed) "Impossibile eliminare il file. Verifica che la cartella sia accessibile." else title) },
        confirmButton = {
            Action("Elimina", tv, {
                scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) {
                            val target = Uri.parse(uri)
                            val resolver = context.contentResolver
                            val removed = when (target.scheme) {
                                "file" -> File(requireNotNull(target.path)).let { !it.exists() || it.delete() }
                                "content" -> if (DocumentsContract.isDocumentUri(context, target))
                                    DocumentsContract.deleteDocument(resolver, target)
                                else resolver.delete(target, null, null) > 0
                                else -> false
                            }
                            check(removed)
                        }
                        removeRecord()
                        confirm = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        busy = false
                    }
                }
            }, enabled = !busy)
        },
        dismissButton = { Action("Annulla", tv, { confirm = false }, enabled = !busy) }
    )
}
