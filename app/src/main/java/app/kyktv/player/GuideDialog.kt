package app.kyktv.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun GuideDialog(
    tv: Boolean, account: Account, repository: XtreamRepository, channels: List<Channel>,
    variants: Map<Long?, List<ChannelVariant>>, initiallySelected: Long?, limit: Int, textFilters: Set<String>, close: () -> Unit
) {
    var selected by remember { mutableStateOf(initiallySelected) }
    var retry by remember { mutableIntStateOf(0) }
    var result by remember(selected) { mutableStateOf<Result<List<Program>>?>(null) }
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val locale = Locale.forLanguageTag(LocalUiLanguage.current.tag)
    val current = channels.firstOrNull { it.id == selected }
    val clock = Instant.now().epochSecond

    LaunchedEffect(selected, limit, retry) {
        val id = selected ?: return@LaunchedEffect
        result = null
        val candidates = (listOf(id) + variants[id].orEmpty().mapNotNull { it.channel.id }).distinct()
        var fallback: List<Program>? = null
        var error: Exception? = null
        for (candidate in candidates) {
            try {
                fallback = repository.guide(account, candidate, limit)
                if (fallback.isNotEmpty()) break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure
            }
        }
        result = if (fallback == null && error != null) Result.failure(error)
            else Result.success(fallback.orEmpty())
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(current?.name?.let { cleanChannelName(it, textFilters) } ?: "Guida TV (EPG)") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 390.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val response = result
                when {
                    selected == null -> {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Cerca un canale") })
                        val filtered = remember(channels, query) {
                            channels.filter { it.name.orEmpty().contains(query.trim(), ignoreCase = true) }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (filtered.isEmpty()) item { Text("Nessun risultato.") }
                            items(filtered, key = { requireNotNull(it.id) }) { channel ->
                                Action(cleanChannelName(channel.name.orEmpty(), textFilters), tv, { selected = channel.id }, Modifier.fillMaxWidth())
                            }
                        }
                    }
                    response == null -> CircularProgressIndicator(Modifier.size(24.dp))
                    response.isFailure -> {
                        Text("Impossibile caricare la guida TV.")
                        Action("Riprova", tv, { retry++ })
                    }
                    response.getOrNull().isNullOrEmpty() -> Text("Nessun programma disponibile.")
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(response.getOrNull().orEmpty()) { program ->
                            var focused by remember { mutableStateOf(false) }
                            val onAir = program.startSeconds?.let { it <= clock } == true &&
                                program.endSeconds?.let { it > clock } == true
                            Column(Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                                .focusable(enabled = tv)
                                .background(if (focused) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .padding(6.dp)) {
                                Text(program.timeRange(locale), style = MaterialTheme.typography.labelMedium)
                                if (onAir) Text("In onda", color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelMedium)
                                androidx.compose.material3.Text(program.title, style = MaterialTheme.typography.titleSmall)
                                if (program.description.isNotBlank()) androidx.compose.material3.Text(
                                    program.description, style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Action("Chiudi", tv, close, Modifier.focusRequester(focus))
            LaunchedEffect(tv) { if (tv) focus.requestFocus() }
        },
        dismissButton = {
            if (selected != null && initiallySelected == null) Action("Indietro", tv, { selected = null })
        }
    )
}

private fun Program.timeRange(locale: Locale): String {
    val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale).withZone(ZoneId.systemDefault())
    val begin = startSeconds?.let { format.format(Instant.ofEpochSecond(it)) } ?: start
    val finish = endSeconds?.let { format.format(Instant.ofEpochSecond(it)) } ?: end
    return listOf(begin, finish).filter { it.isNotBlank() }.joinToString(" – ")
}
