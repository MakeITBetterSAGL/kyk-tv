package app.kyktv.player

import android.view.Window
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.AsyncImage
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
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
    DISPLAY("Visualizzazione"), REFRESH("Aggiornamento cataloghi"),
    PROVIDER("Gestione provider Xtream"), PLAYBACK("Riproduzione"), EPG("Guida TV (EPG)")
}

private const val FAVORITES = "\u0000favorites"
private const val UNCATEGORIZED = "\u0000uncategorized"

private fun Catalog.channelCategory(channel: Channel): String =
    channel.categoryId?.takeIf { it in categoryIds } ?: UNCATEGORIZED

private fun Catalog.liveCategories(): List<Category> {
    return if (channels.any { it.categoryId !in categoryIds }) categories + Category(UNCATEGORIZED, "Senza categoria")
    else categories
}

@Composable
internal fun LibraryScreen(
    tv: Boolean, window: Window, session: Session.Ready, appearance: AppearancePreferences,
    editProvider: () -> Unit, signOut: () -> Unit
) {
    val account = session.account
    val context = LocalContext.current
    val repository = remember { XtreamRepository() }
    val prefs = remember(account) { LibraryPreferences(context, account) }
    val favoriteDao = remember(context) { FavoritesDatabase.get(context).favorites() }
    val favoriteFlow = remember(favoriteDao, prefs) { favoriteDao.observe(prefs.accountKey) }
    val savedFavorites by favoriteFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val favorites = remember(savedFavorites) { savedFavorites.toSet() }
    val logoLoader = remember(context) {
        ImageLoader.Builder(context.applicationContext)
            .okHttpClient(OkHttpClient.Builder().followSslRedirects(false).build())
            .diskCache(null)
            .build()
    }
    DisposableEffect(logoLoader) { onDispose { logoLoader.shutdown() } }
    val savedLayout = rememberSaveableStateHolder()
    val hidden = remember(prefs) { mutableStateMapOf(*CatalogSection.entries.map { it to prefs.hidden(it) }.toTypedArray()) }
    val enabled = remember(prefs) { mutableStateMapOf(*CatalogSection.entries.map { it to prefs.enabled(it) }.toTypedArray()) }
    var showNumbers by remember(prefs) { mutableStateOf(prefs.showChannelNumbers) }
    var showLogos by remember(prefs) { mutableStateOf(prefs.showChannelLogos) }
    var epgEnabled by remember(prefs) { mutableStateOf(prefs.epgEnabled) }
    var epgLimit by remember(prefs) { mutableIntStateOf(prefs.epgLimit) }
    var guideOpen by remember { mutableStateOf(false) }
    var guideChannel by remember { mutableStateOf<Long?>(null) }
    var categoryLayout by remember(prefs) { mutableStateOf(prefs.categoryLayout) }
    var groupChannels by remember(prefs) { mutableStateOf(prefs.groupChannels) }
    var quality by remember(prefs) { mutableStateOf(prefs.quality) }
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
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var seriesId by rememberSaveable { mutableStateOf<Long?>(null) }
    var playback by rememberSaveable(stateSaver = listSaver<Playback?, Any>(
        save = { it?.let { item -> listOf(item.title, item.directory, item.id, item.extension.orEmpty(),
            item.preference.name, item.variants.joinToString(",") { "${it.id}:${it.quality.name}" }, item.preferListedStream) }.orEmpty() },
        restore = { saved ->
            val variants = (saved.getOrNull(5) as? String).orEmpty().split(',').mapNotNull { value ->
                val id = value.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
                val variant = ChannelQuality.entries.firstOrNull { it.name == value.substringAfter(':') } ?: return@mapNotNull null
                StreamVariant(id, variant)
            }
            Playback(saved[0] as String, saved[1] as String, saved[2] as Long,
                (saved[3] as String).ifEmpty { null }, variants,
                ChannelQuality.entries.firstOrNull { it.name == saved.getOrNull(4) } ?: ChannelQuality.AUTO,
                saved.getOrNull(6) as? Boolean ?: false)
        }
    )) { mutableStateOf<Playback?>(null) }
    var returnItem by rememberSaveable { mutableStateOf<Long?>(null) }
    var returnEpisode by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val activeSection = if (enabled[section] == true) section else CatalogSection.LIVE
    val requestedSection = if (settings == SettingsPage.CATEGORIES) settingsSection else activeSection
    val catalogResult = catalogs[requestedSection]
    val series = catalogs[CatalogSection.SERIES]?.getOrNull()?.channels?.firstOrNull { it.id == seriesId }
    val seasonResult = seriesId?.let { seriesDetails[it] }
    val liveCatalog = catalogs[CatalogSection.LIVE]?.getOrNull()
    val allGroups = remember(liveCatalog) {
        groupLiveChannels(liveCatalog?.channels.orEmpty(), liveCatalog?.categories.orEmpty())
    }
    val variantsById = remember(allGroups) {
        allGroups.values.flatMap { group -> group.variants.map { it.channel.id to group.variants } }.toMap()
    }
    val selectedCategory = if (activeSection == CatalogSection.LIVE) {
        if (category == FAVORITES) FAVORITES
        else liveCatalog?.liveCategories()?.let { categories ->
            categories.firstOrNull { it.id == category && it.id !in hidden[activeSection].orEmpty() }?.id
                ?: categories.firstOrNull { it.id !in hidden[activeSection].orEmpty() }?.id
        }
    } else category
    val visibleLive = remember(liveCatalog, hidden[CatalogSection.LIVE]) {
        liveCatalog?.let { catalog ->
            catalog.channels.filter { catalog.channelCategory(it) !in hidden[CatalogSection.LIVE].orEmpty() }
        }.orEmpty()
    }
    val groups = remember(liveCatalog, groupChannels, activeSection, selectedCategory, query.isBlank(), allGroups, visibleLive) {
        if (!groupChannels || activeSection != CatalogSection.LIVE) emptyMap()
        else {
            val visibleIds = visibleLive.mapNotNull { it.id }.toSet()
            allGroups.values.mapNotNull { group ->
            val anchor = group.variants.firstOrNull {
                it.channel.id in visibleIds && (query.isNotBlank() || selectedCategory == FAVORITES ||
                    liveCatalog?.channelCategory(it.channel) == selectedCategory)
            }
                ?.channel ?: return@mapNotNull null
            val id = requireNotNull(anchor.id)
            id to group.copy(display = group.display.copy(id = id, categoryId = anchor.categoryId,
                number = anchor.number, logo = anchor.logo ?: group.display.logo))
            }.toMap()
        }
    }

    fun setHiddenCategories(ids: Set<String>) {
        hidden[settingsSection] = ids
        prefs.setHidden(settingsSection, ids)
        if (section == settingsSection && category in ids) {
            category = null
            returnItem = null
        }
    }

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
        if (category != null && category != FAVORITES && category != UNCATEGORIZED &&
            current.categories.none { it.id == category }) category = null
    }
    LaunchedEffect(seriesId, seasonResult) {
        val id = seriesId
        if (id != null && seasonResult == null) {
            seriesDetails[id] = loadResult { repository.seasons(account, id) }
        }
    }

    BackHandler(playback != null || settings != null || seriesId != null || searching || category != null) {
        when {
            playback != null -> playback = null
            settings == SettingsPage.MENU -> settings = null
            settings != null -> settings = SettingsPage.MENU
            seriesId != null -> seriesId = null
            searching -> {
                searching = false
                query = ""
            }
            else -> {
                returnItem = null
                category = null
            }
        }
    }
    playback?.let {
        FullscreenPlayer(account, it, tv, window, openGuide = if (it.live && epgEnabled) ({
            guideChannel = it.id
            guideOpen = true
        }) else null) { playback = null }
        if (guideOpen) GuideDialog(tv, account, repository, visibleLive, variantsById, guideChannel, epgLimit) {
            guideOpen = false
        }
        return
    }

    settings?.let { page ->
        LibrarySettings(
            tv, page, { settings = it }, settingsSection, { settingsSection = it }, catalogResult,
            hidden[settingsSection].orEmpty(), showNumbers, enabled,
            appearance, categoryLayout, {
                categoryLayout = it
                prefs.categoryLayout = it
            }, refreshInterval, {
                refreshInterval = it
                prefs.refreshInterval = it
            }, refreshing, refreshMessage,
            showLogos = showLogos,
            toggleLogos = {
                showLogos = !showLogos
                prefs.showChannelLogos = showLogos
            },
            epgEnabled = epgEnabled,
            toggleEpg = {
                epgEnabled = !epgEnabled
                prefs.epgEnabled = epgEnabled
            },
            epgLimit = epgLimit,
            changeEpgLimit = {
                epgLimit = it
                prefs.epgLimit = it
            },
            openGuide = {
                guideChannel = null
                guideOpen = true
            },
            account = account,
            editProvider = editProvider,
            grouped = groupChannels,
            quality = quality,
            toggleGrouping = {
                groupChannels = !groupChannels
                prefs.groupChannels = groupChannels
            },
            changeQuality = {
                quality = it
                prefs.quality = it
            },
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
                setHiddenCategories(updated)
            },
            showAll = { setHiddenCategories(emptySet()) },
            hideAll = {
                val source = catalogResult?.getOrNull()
                val available = if (settingsSection == CatalogSection.LIVE) source?.liveCategories() else source?.categories
                setHiddenCategories(hidden[settingsSection].orEmpty() +
                    available.orEmpty().mapNotNull { it.id })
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
        if (guideOpen) GuideDialog(tv, account, repository, visibleLive, variantsById, guideChannel, epgLimit) {
            guideOpen = false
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
            category = selectedCategory,
            onCategory = {
                category = it
                returnItem = null
            },
            credentialsSaved = session.credentialsSaved,
            showNumbers = showNumbers,
            showLogos = showLogos,
            categoryLayout = categoryLayout,
            searching = searching,
            query = query,
            onQuery = {
                query = it
                returnItem = null
            },
            toggleSearch = {
                searching = !searching
                if (!searching) query = ""
            },
            groups = groups,
            favorites = favorites,
            logoLoader = logoLoader,
            providerUrl = account.server,
            toggleFavorite = { channel ->
                val ids = groups[channel.id]?.variants?.mapNotNull { it.channel.id } ?: listOfNotNull(channel.id)
                scope.launch { favoriteDao.toggle(prefs.accountKey, ids) }
            },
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
                    val variants = variantsById[id].orEmpty().map {
                            StreamVariant(requireNotNull(it.channel.id), it.quality)
                        }
                        playback = Playback(title, "live", id, variants = variants, preference = quality,
                            preferListedStream = !groupChannels)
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
    showLogos: Boolean,
    categoryLayout: CategoryLayout,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    toggleSearch: () -> Unit,
    groups: Map<Long, ChannelGroup>,
    favorites: Set<Long>,
    logoLoader: ImageLoader,
    providerUrl: HttpUrl,
    toggleFavorite: (Channel) -> Unit,
    returnItem: Long?,
    onReturnFocus: () -> Unit,
    retry: () -> Unit,
    settings: () -> Unit,
    open: (Channel) -> Unit
) {
    val initial = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val gutter = if (tv) 36.dp else 16.dp
    val catalog = result?.getOrNull()
    val live = section == CatalogSection.LIVE
    val categories = remember(catalog, hidden, live) {
        (if (live) catalog?.liveCategories() else catalog?.categories).orEmpty().filterNot { it.id in hidden }
    }
    val content = remember(catalog, hidden, category, query, groups, favorites, live) {
        val groupedIds = groups.values.flatMap { group -> group.variants.mapNotNull { it.channel.id } }.toSet()
        val term = query.trim()
        catalog?.channels.orEmpty().mapNotNull { item ->
            val itemCategory = if (live) catalog?.channelCategory(item) else item.categoryId
            if (itemCategory in hidden || (category != FAVORITES && term.isEmpty() &&
                    ((live && category == null) || (category != null && itemCategory != category)))) {
                return@mapNotNull null
            }
            val group = groups[item.id]
            if (group == null && item.id in groupedIds) return@mapNotNull null
            if (category == FAVORITES && item.id !in favorites &&
                group?.variants?.any { it.channel.id in favorites } != true) return@mapNotNull null
            val matches = term.isEmpty() || item.matches(term) || group?.display?.matches(term) == true ||
                group?.variants?.any { it.channel.matches(term) } == true
            if (matches) group?.display ?: item else null
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val categoryWidth = ((maxWidth - gutter * 2) * 0.36f).coerceAtMost(if (tv) 208.dp else 180.dp)
        Column(Modifier.fillMaxSize().padding(horizontal = gutter), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(tv, section, visibleSections, initial, onSection, toggleSearch, settings)
            if (searching) {
                OutlinedTextField(
                    query, onQuery, Modifier.fillMaxWidth().focusRequester(searchFocus), singleLine = true,
                    label = { Text("Cerca in ${section.label.lowercase()}") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    trailingIcon = { Action("Chiudi", tv, toggleSearch) }
                )
            }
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
                        CategoryShortcut(tv, live, category, Modifier, onCategory)
                    }
                    items(categories, key = { requireNotNull(it.id) }) { item ->
                        CategoryAction(tv, item.name.orEmpty(), item.id == category,
                            Modifier.widthIn(max = 220.dp), { onCategory(item.id) })
                    }
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (categoryLayout == CategoryLayout.LEFT) {
                    VerticalCategories(tv, live, categories, category, categoryWidth, onCategory)
                }
                if (content.isEmpty()) {
                    Text(if (query.isNotBlank()) "Nessun risultato." else "Nessun contenuto in questa categoria.",
                        Modifier.weight(1f).padding(12.dp))
                } else {
                    key(category) {
                        LazyVerticalGrid(
                            if (live) GridCells.Fixed(3) else GridCells.Adaptive(if (tv) 170.dp else 135.dp),
                            Modifier.weight(1f),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(content, key = { requireNotNull(it.id) }) { item ->
                                val shouldRestore = tv && item.id == returnItem
                                val focus = if (shouldRestore) Modifier.focusRequester(restore) else Modifier
                                if (live) {
                                    val favorite = item.id in favorites || groups[item.id]?.variants?.any { it.channel.id in favorites } == true
                                    LiveTile(item, tv, showNumbers, showLogos, favorite, logoLoader, providerUrl, focus,
                                        { open(item) }, { toggleFavorite(item) })
                                } else {
                                    Action(item.name.orEmpty(), tv, { open(item) },
                                        Modifier.fillMaxWidth().heightIn(min = 48.dp).then(focus))
                                }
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
                    VerticalCategories(tv, live, categories, category, categoryWidth, onCategory)
                }
            }
        }
    }
    LaunchedEffect(tv, searching) {
        if (searching && returnItem == null) searchFocus.requestFocus()
        else if (tv) initial.requestFocus()
    }
}

@Composable
private fun CategoryShortcut(
    tv: Boolean, live: Boolean, category: String?, modifier: Modifier, select: (String?) -> Unit
) {
    val id = if (live) FAVORITES else null
    CategoryAction(tv, if (live) "Preferiti" else "Tutte", category == id, modifier, { select(id) })
}

@Composable
private fun VerticalCategories(
    tv: Boolean, live: Boolean, categories: List<Category>, category: String?,
    width: androidx.compose.ui.unit.Dp, select: (String?) -> Unit
) {
    LazyColumn(
        Modifier.width(width).fillMaxHeight().focusGroup(),
        contentPadding = PaddingValues(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item { CategoryShortcut(tv, live, category, Modifier.fillMaxWidth(), select) }
        items(categories, key = { requireNotNull(it.id) }) { item ->
            CategoryAction(tv, item.name.orEmpty(), item.id == category, Modifier.fillMaxWidth(), { select(item.id) })
        }
    }
}

@Composable
private fun LiveTile(
    item: Channel, tv: Boolean, showNumber: Boolean, showLogo: Boolean, favorite: Boolean, loader: ImageLoader,
    providerUrl: HttpUrl, focus: Modifier, play: () -> Unit, toggle: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val logo = remember(item.logo, providerUrl, showLogo) {
        item.logo?.takeIf { showLogo && it.isNotBlank() }?.let(providerUrl::resolve)
            ?.takeIf { (!providerUrl.isHttps || it.isHttps) && it.username.isEmpty() && it.password.isEmpty() }
    }
    CompactAction(tv, play, Modifier.fillMaxWidth().heightIn(min = if (tv) 48.dp else 46.dp).then(focus),
        true, false, false, onLongClick = { menu = true }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (logo != null) {
                    AsyncImage(logo.toString(), contentDescription = null, imageLoader = loader,
                        modifier = Modifier.size(if (tv) 34.dp else 22.dp))
                }
                val label = item.displayName(showNumber)
                if (tv) androidx.tv.material3.Text(label, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.labelMedium,
                    overflow = TextOverflow.Ellipsis)
                else androidx.compose.material3.Text(
                    label, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.labelSmall, overflow = TextOverflow.Ellipsis
                )
            }
    }
    if (menu) {
        val actionFocus = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { menu = false },
            title = { Text(item.name.orEmpty()) },
            confirmButton = {
                Action(if (favorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti", tv, {
                    menu = false
                    toggle()
                }, Modifier.focusRequester(actionFocus))
                LaunchedEffect(tv) { if (tv) actionFocus.requestFocus() }
            }
        )
    }
}

@Composable
private fun SectionHeader(
    tv: Boolean,
    section: CatalogSection,
    sections: List<CatalogSection>,
    focus: FocusRequester,
    select: (CatalogSection) -> Unit,
    search: () -> Unit,
    settings: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("KYK TV", style = MaterialTheme.typography.titleSmall, maxLines = 1)
        // The toolbar fits large type and narrow screens by allowing its tabs to scroll.
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            sections.forEach { item ->
                val selected = section == item
                Action(item.label, tv, { select(item) },
                    if (selected) Modifier.focusRequester(focus) else Modifier, selected = selected)
            }
        }
        SearchAction(tv, search)
        SettingsAction(tv, settings)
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
    appearance: AppearancePreferences,
    layout: CategoryLayout,
    changeLayout: (CategoryLayout) -> Unit,
    interval: RefreshInterval,
    changeInterval: (RefreshInterval) -> Unit,
    refreshing: Boolean,
    refreshMessage: String?,
    showLogos: Boolean,
    toggleLogos: () -> Unit,
    epgEnabled: Boolean,
    toggleEpg: () -> Unit,
    epgLimit: Int,
    changeEpgLimit: (Int) -> Unit,
    openGuide: () -> Unit,
    account: Account,
    editProvider: () -> Unit,
    grouped: Boolean,
    quality: ChannelQuality,
    toggleGrouping: () -> Unit,
    changeQuality: (ChannelQuality) -> Unit,
    refreshNow: () -> Unit,
    onToggleNumbers: () -> Unit,
    onToggleSection: (CatalogSection) -> Unit,
    onToggleCategory: (String) -> Unit,
    showAll: () -> Unit,
    hideAll: () -> Unit,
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
                                val source = catalog.getOrNull()
                                val categories = (if (section == CatalogSection.LIVE) source?.liveCategories() else source?.categories).orEmpty()
                                if (categories.isEmpty()) item { Text("Nessuna categoria disponibile.") }
                                else item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Action("Mostra tutte", tv, showAll, Modifier.weight(1f))
                                        Action("Nascondi tutte", tv, hideAll, Modifier.weight(1f))
                                    }
                                }
                                items(categories, key = { requireNotNull(it.id) }) { item ->
                                    val id = requireNotNull(item.id)
                                    ToggleSetting(tv, item.name.orEmpty(), id !in hidden) { onToggleCategory(id) }
                                }
                            }
                        }
                    }
                    SettingsPage.DISPLAY -> {
                        item { ToggleSetting(tv, "Mostra loghi dei canali", showLogos, toggleLogos) }
                        item { Text("Carattere dell’interfaccia", style = MaterialTheme.typography.titleSmall) }
                        items(InterfaceFont.entries) { option ->
                            CategoryAction(tv, option.label, option == appearance.font, Modifier.fillMaxWidth(),
                                { appearance.font = option })
                        }
                        item { Text("Lingua", style = MaterialTheme.typography.titleSmall) }
                        items(UiLanguage.entries) { option ->
                            CategoryAction(tv, option.label, option == appearance.language, Modifier.fillMaxWidth(),
                                { appearance.language = option })
                        }
                        item { ToggleSetting(tv, "Mostra numero canale", showNumbers, onToggleNumbers) }
                        item { Text("Tema", style = MaterialTheme.typography.titleSmall) }
                        items(AppTheme.entries) { option ->
                            CategoryAction(tv, option.label, option == appearance.theme, Modifier.fillMaxWidth(),
                                { appearance.theme = option })
                        }
                        item { Text("Colore del tema", style = MaterialTheme.typography.titleSmall) }
                        items(ThemeColor.entries) { option ->
                            CategoryAction(tv, option.label, option == appearance.color, Modifier.fillMaxWidth(),
                                { appearance.color = option })
                        }
                        item { Text("Dimensioni interfaccia", style = MaterialTheme.typography.titleSmall) }
                        items(InterfaceSize.entries) { option ->
                            CategoryAction(tv, option.label, option == appearance.size, Modifier.fillMaxWidth(),
                                { appearance.size = option })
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
                    SettingsPage.PROVIDER -> {
                        item { Text("Indirizzo del provider", style = MaterialTheme.typography.titleSmall) }
                        item { Text(account.server.toString(), style = MaterialTheme.typography.bodySmall) }
                        item { Text("Account · ${account.username}", style = MaterialTheme.typography.bodySmall) }
                        item { Action("Modifica provider", tv, editProvider, Modifier.fillMaxWidth()) }
                        item { Action("Rimuovi provider", tv, signOut, Modifier.fillMaxWidth()) }
                    }
                    SettingsPage.PLAYBACK -> {
                        item { ToggleSetting(tv, "Raggruppa qualità dello stesso canale", grouped, toggleGrouping) }
                        item { Text("Qualità predefinita della diretta", style = MaterialTheme.typography.titleSmall) }
                        items(ChannelQuality.entries) { option ->
                            CategoryAction(tv, option.label, option == quality, Modifier.fillMaxWidth(),
                                { changeQuality(option) })
                        }
                    }
                    SettingsPage.EPG -> {
                        item { ToggleSetting(tv, "Attiva guida TV", epgEnabled, toggleEpg) }
                        if (epgEnabled) {
                            item { Text("Programmi per canale", style = MaterialTheme.typography.titleSmall) }
                            items(listOf(4, 8, 16)) { limit ->
                                CategoryAction(tv, limit.toString(), limit == epgLimit, Modifier.fillMaxWidth(),
                                    { changeEpgLimit(limit) })
                            }
                            item { Action("Apri guida TV", tv, openGuide, Modifier.fillMaxWidth()) }
                        }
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

private fun Channel.matches(query: String): Boolean =
    name.orEmpty().contains(query, ignoreCase = true) || number == query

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
