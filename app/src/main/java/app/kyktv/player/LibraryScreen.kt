package app.kyktv.player

import android.view.Window
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.hours

private enum class SettingsPage(val label: String) {
    MENU("Impostazioni"), CATALOGS("Attivazione cataloghi"), CATEGORIES("Gestione categorie"),
    DISPLAY("Visualizzazione"), REFRESH("Aggiornamento cataloghi")
}

@Composable
internal fun LibraryScreen(
    tv: Boolean, window: Window, session: Session.Ready, theme: AppTheme,
    changeTheme: (AppTheme) -> Unit, signOut: () -> Unit
) {
    val account = session.account
    val context = LocalContext.current
    val repository = remember { XtreamRepository() }
    val prefs = remember(account) { LibraryPreferences(context, account) }
    val savedLayout = rememberSaveableStateHolder()
    val hidden = remember(prefs) { mutableStateMapOf(*CatalogSection.entries.map { it to prefs.hidden(it) }.toTypedArray()) }
    val enabled = remember(prefs) { mutableStateMapOf(*CatalogSection.entries.map { it to prefs.enabled(it) }.toTypedArray()) }
    var showNumbers by remember(prefs) { mutableStateOf(prefs.showChannelNumbers) }
    var categoryLayout by remember(prefs) { mutableStateOf(prefs.categoryLayout) }
    var refreshInterval by remember(prefs) { mutableStateOf(prefs.refreshInterval) }
    var refreshing by remember(account) { mutableStateOf(false) }
    var refreshMessage by remember(account) { mutableStateOf<String?>(null) }
    var lastRefresh by remember(account) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val locks = remember(account) { CatalogSection.entries.associateWith { Mutex() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val catalogs = remember(account, session.catalog) { mutableStateMapOf(CatalogSection.LIVE to Result.success(session.catalog)) }
    val seriesDetails = remember(account) { mutableStateMapOf<Long, Result<List<Season>>>() }
    var section by rememberSaveable { mutableStateOf(CatalogSection.LIVE) }
    var settings by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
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
    val requestedSection = if (settings == SettingsPage.CATEGORIES) settingsSection else activeSection
    val catalogResult = catalogs[requestedSection]
    val series = catalogs[CatalogSection.SERIES]?.getOrNull()?.channels?.firstOrNull { it.id == seriesId }
    val seasonResult = seriesId?.let { seriesDetails[it] }

    suspend fun loadCatalog(item: CatalogSection, refresh: Boolean): Boolean = locks.getValue(item).withLock {
        if (enabled[item] != true || (!refresh && catalogs[item] != null)) return@withLock true
        val result = loadResult { repository.catalog(account, item) }
        if (enabled[item] == true && (result.isSuccess || catalogs[item]?.isSuccess != true)) {
            catalogs[item] = result
        }
        result.isSuccess
    }
    suspend fun refreshCatalogs() {
        if (refreshing) return
        refreshing = true
        refreshMessage = null
        try {
            val results = coroutineScope {
                CatalogSection.entries.filter { enabled[it] == true }
                    .map { item -> async { loadCatalog(item, refresh = true) } }.awaitAll()
            }
            refreshMessage = if (results.all { it }) "Cataloghi aggiornati."
                else "Alcuni cataloghi non sono stati aggiornati. Puoi riprovare."
            if (enabled[CatalogSection.SERIES] == true) seriesDetails.clear()
            lastRefresh = SystemClock.elapsedRealtime()
        } finally {
            refreshing = false
        }
    }

    LaunchedEffect(requestedSection, catalogResult, enabled[requestedSection]) {
        if (catalogResult == null) loadCatalog(requestedSection, refresh = false)
    }
    LaunchedEffect(lifecycle, refreshInterval, lastRefresh) {
        if (refreshInterval == RefreshInterval.MANUAL) return@LaunchedEffect
        val interval = refreshInterval.intervalHours.hours.inWholeMilliseconds
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay((lastRefresh + interval - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            refreshCatalogs()
        }
    }
    LaunchedEffect(catalogs[activeSection], activeSection, category) {
        val current = catalogs[activeSection]?.getOrNull() ?: return@LaunchedEffect
        if (category != null && current.categories.none { it.id == category }) category = null
    }
    LaunchedEffect(seriesId, seasonResult) {
        val id = seriesId
        if (id != null && seasonResult == null) {
            seriesDetails[id] = loadResult { repository.seasons(account, id) }
        }
    }

    BackHandler(playback != null || settings != null || seriesId != null || category != null) {
        when {
            playback != null -> playback = null
            settings == SettingsPage.MENU -> settings = null
            settings != null -> settings = SettingsPage.MENU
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

    settings?.let { page ->
        LibrarySettings(
            tv, page, { settings = it }, settingsSection, { settingsSection = it }, catalogResult,
            hidden[settingsSection].orEmpty(), showNumbers, enabled,
            theme, changeTheme, categoryLayout, {
                categoryLayout = it
                prefs.categoryLayout = it
            }, refreshInterval, {
                refreshInterval = it
                prefs.refreshInterval = it
            }, refreshing, refreshMessage,
            refreshNow = { scope.launch { refreshCatalogs() } },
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
            close = { settings = if (page == SettingsPage.MENU) null else SettingsPage.MENU },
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
            categoryLayout = categoryLayout,
            returnItem = returnItem,
            onReturnFocus = { returnItem = null },
            retry = { catalogs.remove(activeSection) },
            settings = {
                settingsSection = activeSection
                settings = SettingsPage.MENU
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
    categoryLayout: CategoryLayout,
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
        val categoryWidth = ((maxWidth - gutter * 2) * 0.36f).coerceAtMost(if (tv) 208.dp else 180.dp)
        Column(Modifier.fillMaxSize().padding(horizontal = gutter), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(tv, section, visibleSections, initial, onSection, settings)
            if (!credentialsSaved) Text("Impossibile salvare le credenziali su questo dispositivo.")
            if (catalog == null) {
                CatalogStatus(tv, result, "Impossibile caricare il catalogo.", retry)
                return@Column
            }
            if (categoryLayout == CategoryLayout.TOP) {
                LazyRow(
                    Modifier.fillMaxWidth().focusGroup(),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    item {
                        CategoryAction(tv, "Tutte", category == null, Modifier, { onCategory(null) })
                    }
                    items(categories, key = { requireNotNull(it.id) }) { item ->
                        CategoryAction(tv, item.name.orEmpty(), item.id == category,
                            Modifier.widthIn(max = 220.dp), { onCategory(item.id) })
                    }
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (content.isEmpty()) {
                    Text("Nessun contenuto in questa categoria.", Modifier.weight(1f).padding(12.dp))
                } else {
                    key(category) {
                        LazyVerticalGrid(
                            GridCells.Adaptive(if (tv) 170.dp else 135.dp),
                            Modifier.weight(1f),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(content, key = { requireNotNull(it.id) }) { item ->
                                val shouldRestore = tv && item.id == returnItem
                                Action(item.displayName(showNumbers && section == CatalogSection.LIVE), tv, { open(item) },
                                    Modifier.fillMaxWidth().heightIn(min = if (tv) 42.dp else 48.dp)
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
                if (categoryLayout == CategoryLayout.RIGHT) {
                    LazyColumn(
                        Modifier.width(categoryWidth).fillMaxHeight().focusGroup(),
                        contentPadding = PaddingValues(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item {
                            CategoryAction(tv, "Tutte", category == null, Modifier.fillMaxWidth(), { onCategory(null) })
                        }
                        items(categories, key = { requireNotNull(it.id) }) { item ->
                            CategoryAction(tv, item.name.orEmpty(), item.id == category,
                                Modifier.fillMaxWidth(), { onCategory(item.id) })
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
    settings: () -> Unit
) {
    if (!tv) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("KYK TV", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            SettingsAction(false, settings)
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
            SettingsAction(true, settings)
        }
    }
}

@Composable
private fun CategoryAction(tv: Boolean, label: String, selected: Boolean, modifier: Modifier, select: () -> Unit) {
    Action(if (selected) "✓ $label" else label, tv, select, modifier, selected = selected, category = true)
}

@Composable
private fun LibrarySettings(
    tv: Boolean,
    page: SettingsPage,
    navigate: (SettingsPage) -> Unit,
    section: CatalogSection,
    select: (CatalogSection) -> Unit,
    catalog: Result<Catalog>?,
    hidden: Set<String>,
    showNumbers: Boolean,
    enabled: Map<CatalogSection, Boolean>,
    theme: AppTheme,
    changeTheme: (AppTheme) -> Unit,
    layout: CategoryLayout,
    changeLayout: (CategoryLayout) -> Unit,
    interval: RefreshInterval,
    changeInterval: (RefreshInterval) -> Unit,
    refreshing: Boolean,
    refreshMessage: String?,
    refreshNow: () -> Unit,
    onToggleNumbers: () -> Unit,
    onToggleSection: (CatalogSection) -> Unit,
    onToggleCategory: (String) -> Unit,
    retry: () -> Unit,
    close: () -> Unit,
    signOut: () -> Unit
) {
    val focus = remember(page) { FocusRequester() }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Action("Indietro", tv, close, Modifier.focusRequester(focus))
            Text(page.label, style = MaterialTheme.typography.titleMedium)
        }
        key(page) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (page) {
                    SettingsPage.MENU -> {
                        items(SettingsPage.entries.filter { it != SettingsPage.MENU }) { target ->
                            Action(target.label, tv, { navigate(target) }, Modifier.fillMaxWidth())
                        }
                        item { Action("Esci dall’account", tv, signOut) }
                    }
                    SettingsPage.CATALOGS -> items(listOf(CatalogSection.MOVIES, CatalogSection.SERIES)) { item ->
                        ToggleSetting(tv, item.label, enabled[item] == true) { onToggleSection(item) }
                    }
                    SettingsPage.CATEGORIES -> {
                        item {
                            Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CatalogSection.entries.forEach { item ->
                                    CategoryAction(tv, item.label, section == item, Modifier, { select(item) })
                                }
                            }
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
                    SettingsPage.DISPLAY -> {
                        item { ToggleSetting(tv, "Mostra numero canale", showNumbers, onToggleNumbers) }
                        item { Text("Tema", style = MaterialTheme.typography.titleSmall) }
                        items(AppTheme.entries) { option ->
                            CategoryAction(tv, option.label, option == theme, Modifier.fillMaxWidth(), { changeTheme(option) })
                        }
                        item { Text("Posizione categorie", style = MaterialTheme.typography.titleSmall) }
                        items(CategoryLayout.entries) { option ->
                            CategoryAction(tv, option.label, option == layout, Modifier.fillMaxWidth(), { changeLayout(option) })
                        }
                    }
                    SettingsPage.REFRESH -> {
                        item {
                            Text("L’aggiornamento automatico avviene mentre KYK TV è aperta.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        items(RefreshInterval.entries) { option ->
                            CategoryAction(tv, option.label, option == interval, Modifier.fillMaxWidth(), { changeInterval(option) })
                        }
                        item {
                            Action(if (refreshing) "Aggiornamento in corso…" else "Aggiorna ora", tv,
                                { if (!refreshing) refreshNow() }, Modifier.fillMaxWidth())
                        }
                        refreshMessage?.let { message -> item { Text(message, style = MaterialTheme.typography.bodySmall) } }
                    }
                }
            }
        }
    }
    LaunchedEffect(tv, page) { if (tv) focus.requestFocus() }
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
