package app.kyktv.player

import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

@Composable
internal fun LibraryScreen(tv: Boolean, window: Window, session: Session.Ready, signOut: () -> Unit) {
    val account = session.account
    val context = LocalContext.current
    val repository = remember { XtreamRepository() }
    val prefs = remember(account) { LibraryPreferences(context, account) }
    val savedLayout = rememberSaveableStateHolder()
    val hidden = remember(prefs) { mutableStateMapOf(*CatalogSection.entries.map { it to prefs.hidden(it) }.toTypedArray()) }
    val enabled = remember(prefs) { mutableStateMapOf(*CatalogSection.entries.map { it to prefs.enabled(it) }.toTypedArray()) }
    var showNumbers by remember(prefs) { mutableStateOf(prefs.showChannelNumbers) }
    val catalogs = remember(account, session.catalog) { mutableStateMapOf(CatalogSection.LIVE to Result.success(session.catalog)) }
    val seriesDetails = remember(account) { mutableStateMapOf<Long, Result<List<Season>>>() }
    var section by rememberSaveable { mutableStateOf(CatalogSection.LIVE) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var settingsSection by rememberSaveable { mutableStateOf(CatalogSection.LIVE) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var seriesId by rememberSaveable { mutableStateOf<Long?>(null) }
    var playback by rememberSaveable(stateSaver = listSaver<Playback?, Any>(
        save = { it?.let { item -> listOf(item.title, item.directory, item.id, item.extension.orEmpty()) }.orEmpty() },
        restore = { Playback(it[0] as String, it[1] as String, it[2] as Long, (it[3] as String).ifEmpty { null }) }
    )) { mutableStateOf<Playback?>(null) }
    var returnItem by rememberSaveable { mutableStateOf<Long?>(null) }
    var returnEpisode by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val activeSection = if (enabled[section] == true) section else CatalogSection.LIVE
    val requestedSection = if (settings) settingsSection else activeSection
    val catalogResult = catalogs[requestedSection]
    val series = catalogs[CatalogSection.SERIES]?.getOrNull()?.channels?.firstOrNull { it.id == seriesId }
    val seasonResult = seriesId?.let { seriesDetails[it] }

    LaunchedEffect(requestedSection, catalogResult, enabled[requestedSection]) {
        if (catalogResult == null && enabled[requestedSection] == true) {
            catalogs[requestedSection] = loadResult { repository.catalog(account, requestedSection) }
        }
    }
    LaunchedEffect(seriesId, seasonResult) {
        val id = seriesId
        if (id != null && seasonResult == null) {
            seriesDetails[id] = loadResult { repository.seasons(account, id) }
        }
    }

    BackHandler(playback != null || settings || seriesId != null || category != null) {
        when {
            playback != null -> playback = null
            settings -> settings = false
            seriesId != null -> seriesId = null
            else -> {
                returnItem = null
                category = null
            }
        }
    }
    playback?.let {
        FullscreenPlayer(account, it, tv, window) { playback = null }
        return
    }

    if (settings) {
        LibrarySettings(
            tv, settingsSection, { settingsSection = it }, catalogResult,
            hidden[settingsSection].orEmpty(), showNumbers, enabled,
            onToggleNumbers = {
                showNumbers = !showNumbers
                prefs.showChannelNumbers = showNumbers
            },
            onToggleSection = { item ->
                val nowEnabled = enabled[item] != true
                enabled[item] = nowEnabled
                prefs.setEnabled(item, nowEnabled)
                if (!nowEnabled && section == item) {
                    section = CatalogSection.LIVE
                    category = null
                    seriesId = null
                    returnItem = null
                }
            },
            onToggleCategory = { id ->
                val previous = hidden[settingsSection].orEmpty()
                val updated = if (id in previous) previous - id else previous + id
                hidden[settingsSection] = updated
                prefs.setHidden(settingsSection, updated)
                if (section == settingsSection && category == id && id in updated) {
                    category = null
                    returnItem = null
                }
            },
            retry = { catalogs.remove(settingsSection) },
            close = { settings = false },
            signOut = { confirmSignOut = true }
        )
        if (confirmSignOut) {
            AlertDialog(
                onDismissRequest = { confirmSignOut = false },
                title = { Text("Uscire dall’account?") },
                text = { Text("Le credenziali salvate verranno rimosse da questo dispositivo.") },
                confirmButton = { Action("Esci", tv, signOut) },
                dismissButton = { Action("Annulla", tv, { confirmSignOut = false }) }
            )
        }
        return
    }

    if (series != null) {
        savedLayout.SaveableStateProvider("series/${series.id}") {
            SeriesScreen(
                tv, series.name.orEmpty(), seasonResult, returnEpisode,
                onReturnFocus = { returnEpisode = null },
                retry = { seriesDetails.remove(requireNotNull(series.id)) },
                close = { seriesId = null },
                play = { episode ->
                    val id = requireNotNull(episode.id)
                    returnEpisode = id
                    playback = Playback(episode.label(), "series", id, episode.extension)
                }
            )
        }
        return
    }

    savedLayout.SaveableStateProvider("catalog/${activeSection.name}") {
        CatalogScreen(
            tv = tv,
            section = activeSection,
            visibleSections = CatalogSection.entries.filter { enabled[it] == true },
            onSection = {
                section = it
                category = null
                returnItem = null
            },
            result = catalogResult,
            hidden = hidden[activeSection].orEmpty(),
            category = category,
            onCategory = {
                category = it
                returnItem = null
            },
            credentialsSaved = session.credentialsSaved,
            showNumbers = showNumbers,
            returnItem = returnItem,
            onReturnFocus = { returnItem = null },
            retry = { catalogs.remove(activeSection) },
            settings = {
                settingsSection = activeSection
                settings = true
            },
            open = { item ->
                val id = requireNotNull(item.id)
                returnItem = id
                when (activeSection) {
                    CatalogSection.LIVE -> {
                        val title = item.displayName(showNumbers)
                        playback = Playback(title, "live", id)
                    }
                    CatalogSection.MOVIES ->
                        playback = Playback(item.name.orEmpty(), "movie", id, item.extension)
                    CatalogSection.SERIES -> {
                        returnEpisode = null
                        seriesId = id
                    }
                }
            }
        )
    }
}

@Composable
private fun CatalogScreen(
    tv: Boolean,
    section: CatalogSection,
    visibleSections: List<CatalogSection>,
    onSection: (CatalogSection) -> Unit,
    result: Result<Catalog>?,
    hidden: Set<String>,
    category: String?,
    onCategory: (String?) -> Unit,
    credentialsSaved: Boolean,
    showNumbers: Boolean,
    returnItem: Long?,
    onReturnFocus: () -> Unit,
    retry: () -> Unit,
    settings: () -> Unit,
    open: (Channel) -> Unit
) {
    val initial = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val gutter = if (tv) 36.dp else 16.dp
    val catalog = result?.getOrNull()
    val categories = remember(catalog, hidden) { catalog?.categories.orEmpty().filterNot { it.id in hidden } }
    val content = remember(catalog, hidden, category) {
        catalog?.channels.orEmpty().filter { it.categoryId !in hidden && (category == null || it.categoryId == category) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val sidebar = tv || maxWidth >= 760.dp
        Column(Modifier.fillMaxSize().padding(horizontal = gutter), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(tv, section, visibleSections, initial, onSection, "Impostazioni", settings)
            if (!credentialsSaved) Text("Impossibile salvare le credenziali su questo dispositivo.")
            if (catalog == null) {
                CatalogStatus(tv, result, "Impossibile caricare il catalogo.", retry)
                return@Column
            }
            if (!sidebar) {
                var expanded by remember { mutableStateOf(false) }
                val current = categories.firstOrNull { it.id == category }?.name ?: "Tutte le categorie"
                Box {
                    Action(current, false, { expanded = true })
                    DropdownMenu(expanded, { expanded = false }, Modifier.heightIn(max = 360.dp)) {
                        DropdownMenuItem({ Text("Tutte le categorie") }, onClick = {
                            expanded = false
                            onCategory(null)
                        })
                        categories.forEach { item ->
                            DropdownMenuItem({ Text(item.name.orEmpty()) }, onClick = {
                                expanded = false
                                onCategory(item.id)
                            })
                        }
                    }
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (sidebar) {
                    LazyColumn(
                        Modifier.width(if (tv) 216.dp else 180.dp).focusGroup(),
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            Action(if (category == null) "✓ Tutte le categorie" else "Tutte le categorie",
                                tv, { onCategory(null) }, Modifier.fillMaxWidth(), selected = category == null)
                        }
                        items(categories, key = { requireNotNull(it.id) }) { item ->
                            val label = if (category == item.id) "✓ ${item.name}" else item.name.orEmpty()
                            Action(label, tv, { onCategory(item.id) }, Modifier.fillMaxWidth(), selected = category == item.id)
                        }
                    }
                }
                if (content.isEmpty()) {
                    Text("Nessun contenuto in questa categoria.", Modifier.padding(12.dp))
                } else {
                    key(category) {
                        LazyVerticalGrid(
                            GridCells.Adaptive(if (tv) 190.dp else 150.dp),
                            Modifier.weight(1f),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(content, key = { requireNotNull(it.id) }) { item ->
                                val shouldRestore = tv && item.id == returnItem
                                Action(item.displayName(showNumbers && section == CatalogSection.LIVE), tv, { open(item) },
                                    Modifier.fillMaxWidth().heightIn(min = 64.dp)
                                        .then(if (shouldRestore) Modifier.focusRequester(restore) else Modifier))
                                if (shouldRestore) LaunchedEffect(item.id) {
                                    withFrameNanos {}
                                    restore.requestFocus()
                                    onReturnFocus()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(tv) { if (tv) initial.requestFocus() }
}

@Composable
private fun SectionHeader(
    tv: Boolean,
    section: CatalogSection,
    sections: List<CatalogSection>,
    focus: FocusRequester,
    select: (CatalogSection) -> Unit,
    actionLabel: String,
    action: () -> Unit,
    title: String = "KYK TV"
) {
    if (!tv) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Action(actionLabel, false, action)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = if (tv) 12.dp else 0.dp).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        sections.forEach { item ->
            val selected = section == item
            Action(item.label, tv, { select(item) },
                if (selected) Modifier.focusRequester(focus) else Modifier, selected = selected)
        }
        if (tv) {
            Spacer(Modifier.weight(1f))
            Action(actionLabel, true, action)
        }
    }
}

@Composable
private fun LibrarySettings(
    tv: Boolean,
    section: CatalogSection,
    select: (CatalogSection) -> Unit,
    catalog: Result<Catalog>?,
    hidden: Set<String>,
    showNumbers: Boolean,
    enabled: Map<CatalogSection, Boolean>,
    onToggleNumbers: () -> Unit,
    onToggleSection: (CatalogSection) -> Unit,
    onToggleCategory: (String) -> Unit,
    retry: () -> Unit,
    close: () -> Unit,
    signOut: () -> Unit
) {
    val focus = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (tv) Text("Impostazioni", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineSmall)
        SectionHeader(tv, section, CatalogSection.entries, focus, select, "Indietro", close, title = "Impostazioni")
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                ToggleSetting(tv, "Mostra numero canale", showNumbers, onToggleNumbers)
            }
            items(listOf(CatalogSection.MOVIES, CatalogSection.SERIES)) { item ->
                ToggleSetting(tv, "Catalogo ${item.label.lowercase()}", enabled[item] == true) { onToggleSection(item) }
            }
            item { Action("Esci dall’account", tv, signOut) }
            item {
                Text("Categorie · ${section.label}", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            }
            when {
                enabled[section] != true -> item { Text("Catalogo disattivato.") }
                catalog?.getOrNull() == null -> item { CatalogStatus(tv, catalog, "Categorie non disponibili.", retry) }
                else -> {
                    val categories = catalog.getOrNull()?.categories.orEmpty()
                    if (categories.isEmpty()) item { Text("Nessuna categoria disponibile.") }
                    items(categories, key = { requireNotNull(it.id) }) { item ->
                        val id = requireNotNull(item.id)
                        ToggleSetting(tv, item.name.orEmpty(), id !in hidden) { onToggleCategory(id) }
                    }
                }
            }
        }
    }
    LaunchedEffect(tv) { if (tv) focus.requestFocus() }
}

@Composable
private fun ToggleSetting(tv: Boolean, label: String, checked: Boolean, toggle: () -> Unit) {
    val state = if (checked) "Attivo" else "Disattivo"
    Action("$state · $label", tv, toggle, Modifier.fillMaxWidth().heightIn(min = 48.dp), selected = checked)
}

@Composable
private fun SeriesScreen(
    tv: Boolean,
    name: String,
    result: Result<List<Season>>?,
    returnEpisode: Long?,
    onReturnFocus: () -> Unit,
    retry: () -> Unit,
    close: () -> Unit,
    play: (Episode) -> Unit
) {
    val initial = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Action("Indietro", tv, close, Modifier.focusRequester(initial))
            Text(name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val seasons = result?.getOrNull()
        if (seasons == null) {
            CatalogStatus(tv, result, "Impossibile caricare gli episodi.", retry)
        } else if (seasons.isEmpty()) {
            Text("Nessun episodio disponibile.")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                seasons.forEach { season ->
                    item { Text("Stagione ${season.number}", style = MaterialTheme.typography.titleLarge) }
                    items(season.episodes, key = { "${season.number}/${it.id}" }) { item ->
                        val shouldRestore = tv && item.id == returnEpisode
                        Action(item.label(), tv, { play(item) },
                            Modifier.fillMaxWidth().heightIn(min = 54.dp)
                                .then(if (shouldRestore) Modifier.focusRequester(restore) else Modifier))
                        if (shouldRestore) LaunchedEffect(item.id) {
                            withFrameNanos {}
                            restore.requestFocus()
                            onReturnFocus()
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(tv) { if (tv) initial.requestFocus() }
}

@Composable
private fun CatalogStatus(tv: Boolean, state: Result<*>?, error: String, retry: () -> Unit) {
    if (state == null) {
        CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp))
    } else if (state.isFailure) {
        Text(error)
        Action("Riprova", tv, retry)
    }
}

private fun Channel.displayName(showNumber: Boolean): String =
    if (showNumber && !number.isNullOrBlank() && number != "0") "$number · ${name.orEmpty()}" else name.orEmpty()

private fun Episode.label(): String {
    val name = title?.takeIf { it.isNotBlank() }
    return when {
        number == null -> name ?: "Episodio"
        name == null -> "Episodio $number"
        else -> "$number · $name"
    }
}

private suspend fun <T> loadResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}
