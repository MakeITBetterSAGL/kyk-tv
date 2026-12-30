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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.hours

private enum class SettingsPage(val label: String) {
    MENU("Impostazioni"), CATALOGS("Attivazione e aggiornamento cataloghi"), CHANNELS("Categorie e canali"), CATEGORIES("Gestione categorie"),
    STARTUP("Avvio"), DOWNLOADS("Download"), PARENTAL("Blocco categorie"), DISPLAY("Visualizzazione"), LANGUAGE("Lingua"),
    PROVIDER("Gestione provider"), PLAYBACK("Riproduzione"),
    EPG("Guida TV (EPG)"), FILTERS("Filtri canali"), CHANNEL_TEXT("Nascondi testi dai canali"), ABOUT("Informazioni")
}

private val channelSettings = listOf(SettingsPage.CATEGORIES, SettingsPage.PARENTAL, SettingsPage.FILTERS, SettingsPage.CHANNEL_TEXT)

private enum class DisplayChoice(val label: String) {
    POSITION("Posizione categorie"), LIVE_COLUMNS("Colonne diretta"), MOVIE_COLUMNS("Colonne film"),
    SERIES_COLUMNS("Colonne serie"), THEME("Tema"), COLOR("Colore del tema"), INTERFACE_SIZE("Dimensione interfaccia"),
    TEXT_SIZE("Dimensione caratteri"), LOGOS("Attivazione loghi canali"), FONT("Carattere dell’interfaccia")
}
private const val FAVORITES = "\u0000favorites"
private const val UNCATEGORIZED = "\u0000uncategorized"
private const val ALL_CATEGORIES = "\u0000all"

private fun List<Category>.orderedBy(order: List<String>): List<Category> {
    val rank = order.withIndex().associate { it.value to it.index }
    return sortedBy { rank[it.id] ?: Int.MAX_VALUE }
}

private fun Catalog.channelCategory(channel: Channel): String =
    channel.categoryId?.takeIf { it in categoryIds } ?: UNCATEGORIZED

private fun Catalog.liveCategories(): List<Category> {
    return if (UNCATEGORIZED !in categoryIds && channels.any { it.categoryId !in categoryIds }) categories + Category(UNCATEGORIZED, "Senza categoria")
    else categories
}

@Composable
internal fun LibraryScreen(
    tv: Boolean, window: Window, session: Session.Ready, appearance: AppearancePreferences,
    editProvider: () -> Unit, signOut: () -> Unit, filtersRevision: Int
) {
    val context = LocalContext.current
    val prefs = remember(context, session.account) { LibraryPreferences(context, session.account) }
    var thinButtons by remember(prefs) { mutableStateOf(prefs.thinButtons) }
    CompositionLocalProvider(LocalThinCatalogButtons provides thinButtons) {
        LibraryContent(tv, window, session, appearance, editProvider, signOut, filtersRevision, prefs, thinButtons) {
            thinButtons = !thinButtons
            prefs.thinButtons = thinButtons
        }
    }
}

@Composable
private fun LibraryContent(
    tv: Boolean, window: Window, session: Session.Ready, appearance: AppearancePreferences,
    editProvider: () -> Unit, signOut: () -> Unit, filtersRevision: Int, prefs: LibraryPreferences,
    thinButtons: Boolean, toggleThin: () -> Unit
) {
    val account = session.account
    val context = LocalContext.current
    val repository = remember { XtreamRepository() }
    var pendingDownloads by remember(account) { mutableStateOf<List<Playback>?>(null) }
    val downloadStatus by MediaDownloads.status.collectAsStateWithLifecycle()
    val storagePermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) {
        pendingDownloads?.let { MediaDownloads.start(context.applicationContext, account, it) }
        pendingDownloads = null
    }
    fun queue(items: List<Playback>) { if (items.isNotEmpty()) pendingDownloads = items }
    pendingDownloads?.let { items ->
        AlertDialog(
            onDismissRequest = { pendingDownloads = null },
            title = { Text("Download") },
            text = {
                Column {
                    Text(items.first().title)
                    if (items.size > 1) Text("${items.size} file")
                    if (downloadStatus.running) Text("Download in corso…")
                }
            },
            confirmButton = {
                Action("Scarica", tv, {
                    if (MediaDownloads.needsStoragePermission(context)) {
                        storagePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        MediaDownloads.start(context.applicationContext, account, items)
                        pendingDownloads = null
                    }
                }, enabled = !downloadStatus.running)
            },
            dismissButton = { Action("Annulla", tv, { pendingDownloads = null }) }
        )
    }
    val liveCache = remember(context) { LiveCatalogCache(context.applicationContext) }
    val database = remember(context) { FavoritesDatabase.get(context) }
    val favoriteDao = database.favorites()
    val progressDao = database.seriesProgress()
    val offlineDao = database.offlineEpisodes()
    val offlineFlow = remember(prefs) { offlineDao.observe(prefs.accountKey) }
    val savedEpisodes by offlineFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var offlineSeries by rememberSaveable { mutableStateOf(false) }
    var offlineTitle by rememberSaveable { mutableStateOf<Long?>(null) }
    val progressFlow = remember(prefs) { progressDao.observe(prefs.accountKey) }
    val seriesHistory by progressFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var recentSeries by rememberSaveable { mutableStateOf(false) }
    var liveOrder by remember(prefs) { mutableStateOf(prefs.liveCategoryOrder) }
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
    val protection = remember(prefs) { CategoryPin(context, prefs.accountKey) }
    val locked = remember(prefs) { mutableStateMapOf(*CatalogSection.entries.map { it to protection.locked(it) }.toTypedArray()) }
    val unlocked = remember(prefs) { mutableStateMapOf<CatalogSection, Set<String>>() }
    var pinRequest by remember(prefs) { mutableStateOf<PinRequest?>(null) }
    var bufferProfile by remember(prefs) { mutableStateOf(prefs.liveBufferProfile) }
    var showSubtitles by remember(prefs) { mutableStateOf(prefs.showSubtitles) }
    var showNumbers by remember(prefs) { mutableStateOf(prefs.showChannelNumbers) }
    var showLogos by remember(prefs) { mutableStateOf(prefs.showChannelLogos) }
    var channelTextFilters by remember(prefs, filtersRevision) { mutableStateOf(prefs.channelTextFilters) }
    var disabledFilters by remember(prefs, filtersRevision) { mutableStateOf(prefs.disabledChannelFilters) }
    val columns = remember(prefs) { mutableStateMapOf(*CatalogSection.entries.map { it to prefs.columns(it) }.toTypedArray()) }
    var channelFilters by remember(prefs, filtersRevision) { mutableStateOf(prefs.channelFilters) }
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
    val catalogs = remember(account) { mutableStateMapOf(CatalogSection.LIVE to Result.success(session.catalog)) }
    var liveRefreshed by remember(account) { mutableStateOf(false) }
    LaunchedEffect(session.catalog) {
        hidden[CatalogSection.LIVE] = prefs.hidden(CatalogSection.LIVE)
        catalogs[CatalogSection.LIVE] = Result.success(session.catalog)
    }
    val seriesDetails = remember(account) { mutableStateMapOf<Long, Result<SeriesDetails>>() }
    var section by rememberSaveable { mutableStateOf(CatalogSection.LIVE) }
    var restoreSettingsButton by rememberSaveable { mutableStateOf(false) }
    var settings by remember(prefs) { mutableStateOf<SettingsPage?>(null) }
    var displayChoice by rememberSaveable { mutableStateOf<DisplayChoice?>(null) }
    var settingsSection by rememberSaveable { mutableStateOf(CatalogSection.LIVE) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var seriesId by remember(prefs) { mutableStateOf<Long?>(null) }
    var showEpisodes by rememberSaveable { mutableStateOf(false) }
    var movieId by remember(prefs) { mutableStateOf<Long?>(null) }
    var playback by remember(prefs) { mutableStateOf<Playback?>(null) }
    var returnItem by rememberSaveable { mutableStateOf<Long?>(null) }
    var activeChannels by remember(account) { mutableStateOf(emptyList<Channel>()) }
    var returnEpisode by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val activeSection = if (enabled[section] == true) section else CatalogSection.LIVE
    val requestedSection = if (settings in listOf(SettingsPage.CATEGORIES, SettingsPage.PARENTAL)) settingsSection else activeSection
    val catalogResult = catalogs[requestedSection]
    val series = catalogs[CatalogSection.SERIES]?.getOrNull()?.channels?.firstOrNull { it.id == seriesId }
    val seasonResult = seriesId?.let { seriesDetails[it] }
    val deniedLive = locked[CatalogSection.LIVE].orEmpty() - unlocked[CatalogSection.LIVE].orEmpty()
    val denied = locked[activeSection].orEmpty() - unlocked[activeSection].orEmpty()
    val availableCatalog = remember(catalogResult, denied, activeSection, liveOrder, recentSeries, seriesHistory) {
        catalogResult?.map { catalog ->
            val visible = catalog.channels.filter {
                (if (activeSection == CatalogSection.LIVE) catalog.channelCategory(it) else it.categoryId) !in denied
            }
            val recent = activeSection == CatalogSection.SERIES && recentSeries
            val byId = if (recent) visible.associateBy { it.id } else emptyMap()
            catalog.copy(
                categories = if (activeSection == CatalogSection.LIVE) catalog.liveCategories().orderedBy(liveOrder) else catalog.categories,
                channels = if (recent) seriesHistory.mapNotNull { byId[it.series] } else visible
            )
        }
    }
    pinRequest?.let { request ->
        key(request) {
            PinDialog(tv, protection, request.create, { pinRequest = null }) {
                pinRequest = null
                request.confirm()
            }
        }
    }
    val liveCatalog = catalogs[CatalogSection.LIVE]?.getOrNull()
    val activeFilters = channelFilters - disabledFilters
    val liveItems = remember(liveCatalog, activeFilters, deniedLive) {
        val allowedChannels = liveCatalog?.let { catalog -> catalog.channels.filter { catalog.channelCategory(it) !in deniedLive } }.orEmpty()
        if (activeFilters.isEmpty()) allowedChannels
        else {
            val filters = activeFilters.map(::ChannelNameFilter)
            allowedChannels.filterNot { channel -> filters.any { it.matches(channel.name.orEmpty()) } }
        }
    }
    val allGroups by key(liveItems, liveCatalog?.categories) {
        produceState<Map<Long, ChannelGroup>>(emptyMap()) {
            value = withContext(Dispatchers.Default) {
                groupLiveChannels(liveItems, liveCatalog?.categories.orEmpty())
            }
        }
    }
    val variantsById = remember(allGroups) {
        allGroups.values.flatMap { group -> group.variants.map { it.channel.id to group.variants } }.toMap()
    }
    val selectedCategory = if (activeSection == CatalogSection.LIVE && categoryLayout != CategoryLayout.ACCORDION) {
        if (category == FAVORITES && liveItems.any { it.id in favorites }) FAVORITES
        else liveCatalog?.liveCategories()?.orderedBy(liveOrder)?.let { categories ->
            categories.firstOrNull { it.id == category && it.id !in hidden[activeSection].orEmpty() }?.id
                ?: categories.firstOrNull { it.id !in hidden[activeSection].orEmpty() }?.id
        }
    } else category
    val visibleLive = remember(liveCatalog, liveItems, hidden[CatalogSection.LIVE]) {
        liveCatalog?.let { catalog ->
            liveItems.filter { catalog.channelCategory(it) !in hidden[CatalogSection.LIVE].orEmpty() }
        }.orEmpty()
    }
    val hasVisibleFavorites = visibleLive.any { it.id in favorites }
    LaunchedEffect(hasVisibleFavorites, category) {
        if (!hasVisibleFavorites && category == FAVORITES) category = null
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
        if (item == CatalogSection.LIVE && session.startupRefreshing) return@withLock true
        if (enabled[item] != true || (!refresh && catalogs[item] != null)) return@withLock true
        val result = loadResult { repository.catalog(account, item) }
        if (enabled[item] == true && (result.isSuccess || catalogs[item]?.isSuccess != true)) {
            if (item == CatalogSection.LIVE) {
                result.getOrNull()?.let { hidden[item] = prefs.registerLiveCategories(it.categoryIds) }
            }
            catalogs[item] = result
        }
        if (item == CatalogSection.LIVE && result.isSuccess && session.credentialsSaved) {
            liveRefreshed = true
            cacheAttempt { liveCache.save(account, result.getOrThrow()) }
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
        if (category != null && category != FAVORITES && category != UNCATEGORIZED && category != ALL_CATEGORIES &&
            current.categories.none { it.id == category }) category = null
    }
    LaunchedEffect(seriesId, seasonResult) {
        val id = seriesId
        if (id != null && seasonResult == null) {
            seriesDetails[id] = loadResult { repository.seriesDetails(account, id) }
        }
    }

    BackHandler(playback != null || settings != null || seriesId != null || movieId != null || searching || recentSeries || offlineSeries || category != null) {
        when {
            playback != null -> playback = null
            settings == SettingsPage.DISPLAY && displayChoice != null -> displayChoice = null
            settings == SettingsPage.MENU -> { restoreSettingsButton = true; settings = null }
            settings in channelSettings -> settings = SettingsPage.CHANNELS
            settings == SettingsPage.DOWNLOADS -> settings = SettingsPage.PLAYBACK
            settings != null -> settings = SettingsPage.MENU
            seriesId != null && showEpisodes -> showEpisodes = false
            seriesId != null -> seriesId = null
            movieId != null -> movieId = null
            offlineTitle != null -> offlineTitle = null
            offlineSeries -> offlineSeries = false
            searching -> {
                searching = false
                query = ""
            }
            recentSeries -> { recentSeries = false; returnItem = null }
            else -> {
                returnItem = null
                category = null
            }
        }
    }
    playback?.let {
        key(it.id) { FullscreenPlayer(account, it, tv, window, loadProgram = if (it.live && epgEnabled) ({
            repository.guide(account, it.id, 4).firstOrNull { program ->
                val now = java.time.Instant.now().epochSecond
                (program.startSeconds ?: Long.MAX_VALUE) <= now && (program.endSeconds ?: Long.MIN_VALUE) > now
            }?.title
        }) else null, openGuide = if (it.live && epgEnabled) ({
            guideChannel = it.id
            guideOpen = true
        }) else null, zap = if (it.live) ({ step ->
            val index = activeChannels.indexOfFirst { channel -> channel.id == it.id }
            val next = if (index >= 0) activeChannels.getOrNull(index + step) else null
            next?.id?.let { id ->
                returnItem = id
                playback = Playback(next.displayName(showNumbers, channelTextFilters), "live", id,
                    variants = variantsById[id].orEmpty().map { variant ->
                        StreamVariant(requireNotNull(variant.channel.id), variant.quality)
                    }, preference = quality, preferListedStream = !groupChannels)
            }
        }) else null, showSubtitles = showSubtitles, bufferProfile = bufferProfile, savePosition = it.seriesId?.let { id ->
            { position: Long ->
                scope.launch { progressDao.save(SeriesProgress(prefs.accountKey, id, it.id, position, System.currentTimeMillis())) }
            }
        }) }
        if (guideOpen) GuideDialog(tv, account, repository, visibleLive, variantsById, guideChannel, epgLimit, channelTextFilters) {
            guideOpen = false
        }
        return
    }

    settings?.let { page ->
        LibrarySettings(
            tv, page, { target ->
                if (target == SettingsPage.PARENTAL) {
                    pinRequest = PinRequest(!protection.configured) { settings = target }
                } else {
                    settings = target
                    displayChoice = null
                }
            }, displayChoice, { displayChoice = it },
            settingsSection, { settingsSection = it }, catalogResult,
            hidden[settingsSection].orEmpty(), showNumbers, enabled,
            appearance, categoryLayout, {
                categoryLayout = it
                prefs.categoryLayout = it
                category = null
                returnItem = null
            }, refreshInterval, {
                refreshInterval = it
                prefs.refreshInterval = it
            }, refreshing, refreshMessage,
            showLogos = showLogos,
            lockedCategories = locked[settingsSection].orEmpty(),
            toggleLock = { id ->
                val previous = locked[settingsSection].orEmpty()
                val updated = if (id in previous) previous - id else previous + id
                protection.setLocked(settingsSection, updated)
                locked[settingsSection] = updated
                unlocked.remove(settingsSection)
                if (activeSection == settingsSection && category == id) category = null
            },
            changePin = { pinRequest = PinRequest(true) {} },
            liveOrder = liveOrder,
            changeLiveOrder = { order -> liveOrder = order; prefs.liveCategoryOrder = order },
            showSubtitles = showSubtitles,
            bufferProfile = bufferProfile,
            changeBufferProfile = { bufferProfile = it; prefs.liveBufferProfile = it },
            toggleSubtitles = { showSubtitles = !showSubtitles; prefs.showSubtitles = showSubtitles },
            filters = if (page == SettingsPage.CHANNEL_TEXT) channelTextFilters else channelFilters,
            thinButtons = thinButtons,
            toggleThin = toggleThin,
            columns = columns,
            changeColumns = { catalog, count -> columns[catalog] = count; prefs.setColumns(catalog, count) },
            disabledFilters = disabledFilters,
            toggleFilter = { rule ->
                disabledFilters = if (rule in disabledFilters) disabledFilters - rule else disabledFilters + rule
                prefs.disabledChannelFilters = disabledFilters
            },
            changeFilters = { it, previous ->
                if (page == SettingsPage.CHANNEL_TEXT) {
                    channelTextFilters = it
                    prefs.channelTextFilters = it
                } else {
                    val renamed = if (previous != null && previous in disabledFilters)
                        it - (channelFilters - previous) else emptySet()
                    channelFilters = it
                    disabledFilters = disabledFilters.intersect(it) + renamed
                    prefs.saveChannelFilterRules(it, disabledFilters)
                }
            },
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
        if (guideOpen) GuideDialog(tv, account, repository, visibleLive, variantsById, guideChannel, epgLimit, channelTextFilters) {
            guideOpen = false
        }
        return
    }

    if (offlineSeries) {
        val access = savedEpisodes.filter { episode ->
            episode.category !in hidden[CatalogSection.SERIES].orEmpty() &&
                (episode.category !in locked[CatalogSection.SERIES].orEmpty() ||
                    episode.category in unlocked[CatalogSection.SERIES].orEmpty())
        }
        var available by remember(access, offlineTitle, downloadStatus.running) { mutableStateOf<List<OfflineEpisode>?>(null) }
        LaunchedEffect(access, offlineTitle, downloadStatus.running) {
            available = withContext(Dispatchers.IO) {
                access.filter { item ->
                    runCatching {
                        context.contentResolver.openFileDescriptor(android.net.Uri.parse(item.uri), "r")?.use { true } ?: false
                    }.getOrDefault(false)
                }
            }
        }
        OfflineSeriesScreen(tv, available, offlineTitle, { offlineTitle = it },
            play = { item ->
                val progress = seriesHistory.firstOrNull { it.series == item.series && it.episode == item.episode }
                playback = Playback(item.title, "series", item.episode, seriesId = item.series,
                    startPosition = progress?.position?.coerceAtLeast(0L) ?: 0L, offlineUri = item.uri)
            }, remove = { item -> offlineDao.delete(prefs.accountKey, item.episode, item.uri) })
        return
    }

    val movie = movieId?.let { id -> catalogs[CatalogSection.MOVIES]?.getOrNull()?.channels?.firstOrNull { it.id == id } }
    if (movie != null) {
        MovieDetails(tv, account, movie, repository, logoLoader,
            download = { extension ->
                queue(listOf(Playback(movie.name.orEmpty(), "movie", requireNotNull(movie.id), extension)))
            }) { extension, offlineUri ->
            playback = Playback(movie.name.orEmpty(), "movie", requireNotNull(movie.id), extension, offlineUri = offlineUri)
        }
        return
    }
    if (series != null) {
        LaunchedEffect(series.id, seasonResult) {
            val id = series.id ?: return@LaunchedEffect
            withContext(Dispatchers.IO) {
                val episodes = seasonResult?.getOrNull()?.seasons.orEmpty().flatMap { it.episodes }
                for (episode in episodes) {
                    val episodeId = episode.id ?: continue
                    val item = Playback(episode.label(), "series", episodeId, episode.extension)
                    val uri = MediaDownloads.localUri(context, account, item) ?: continue
                    offlineDao.indexExisting(OfflineEpisode(
                        prefs.accountKey, episodeId, id, series.name.orEmpty(), series.categoryId, item.title, uri.toString()
                    ))
                }
            }
        }
        val history = seriesHistory.firstOrNull { it.series == series.id }
        val episodes = seasonResult?.getOrNull()?.seasons.orEmpty().flatMap { it.episodes }
        val lastEpisodeIndex = episodes.indexOfFirst { it.id == history?.episode && it.id != null }
        val episodeToResume = if (lastEpisodeIndex < 0) null else {
            val next = if (history?.finished == true) episodes.getOrNull(lastEpisodeIndex + 1) else null
            next ?: episodes[lastEpisodeIndex]
        }
        fun playEpisode(episode: Episode) {
            val id = requireNotNull(episode.id)
            returnEpisode = id
            playback = Playback(episode.label(), "series", id, episode.extension,
                seriesId = series.id, startPosition = history?.takeIf { it.episode == id }?.position?.coerceAtLeast(0L) ?: 0L)
        }
        if (!showEpisodes) {
            SeriesInformation(tv, account, series, seasonResult, logoLoader,
                retry = { seriesDetails.remove(requireNotNull(series.id)) },
                episodes = { showEpisodes = true },
                resume = episodeToResume?.let { episode -> { playEpisode(episode) } })
            return
        }
        savedLayout.SaveableStateProvider("series/${series.id}") {
            SeriesScreen(
                tv, series.name.orEmpty(), seasonResult?.map { it.seasons }, returnEpisode,
                onReturnFocus = { returnEpisode = null },
                retry = { seriesDetails.remove(requireNotNull(series.id)) },
                download = { episodes ->
                    queue(episodes.mapNotNull { episode ->
                        episode.id?.let {
                            Playback(episode.label(), "series", it, episode.extension, seriesId = series.id,
                                seriesTitle = series.name, seriesCategory = series.categoryId)
                        }
                    })
                },
                play = ::playEpisode
            )
        }
        return
    }

    savedLayout.SaveableStateProvider("catalog/${activeSection.name}") {
        CatalogScreen(
            columnCount = columns.getValue(activeSection),
            tv = tv,
            section = activeSection,
            visibleSections = CatalogSection.entries.filter { enabled[it] == true },
            onSection = {
                section = it
                recentSeries = false
                category = null
                returnItem = null
            },
            result = availableCatalog,
            recentSeries = recentSeries,
            toggleRecent = { recentSeries = !recentSeries; category = null; returnItem = null },
            openOffline = { offlineTitle = null; offlineSeries = true },
            hidden = hidden[activeSection].orEmpty(),
            category = selectedCategory,
            onCategory = { id ->
                if (id in denied && id != null) {
                    pinRequest = PinRequest(false) {
                        unlocked[activeSection] = unlocked[activeSection].orEmpty() + id
                        category = id
                        returnItem = null
                    }
                } else {
                    category = id
                    returnItem = null
                }
            },
            credentialsSaved = session.credentialsSaved,
            startupRefreshFailed = session.startupRefreshFailed && !liveRefreshed,
            showNumbers = showNumbers,
            channelTextFilters = channelTextFilters,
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
            hideCategory = { id ->
                val updated = hidden[activeSection].orEmpty() + id
                hidden[activeSection] = updated
                prefs.setHidden(activeSection, updated)
                if (category == id) category = null
            },
            liveItems = liveItems,
            favorites = favorites,
            showFavorites = hasVisibleFavorites,
            restoreSettingsButton = restoreSettingsButton,
            onSettingsFocusRestored = { restoreSettingsButton = false },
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
            open = { item, channels ->
                val id = requireNotNull(item.id)
                returnItem = id
                when (activeSection) {
                    CatalogSection.LIVE -> {
                        activeChannels = channels
                        val title = item.displayName(showNumbers, channelTextFilters)
                    val variants = variantsById[id].orEmpty().map {
                            StreamVariant(requireNotNull(it.channel.id), it.quality)
                        }
                        playback = Playback(title, "live", id, variants = variants, preference = quality,
                            preferListedStream = !groupChannels)
                    }
                    CatalogSection.MOVIES -> movieId = id
                    CatalogSection.SERIES -> {
                        returnEpisode = null
                        seriesId = id
                        showEpisodes = false
                    }
                }
            }
        )
    }
}

@Composable
private fun CatalogScreen(
    tv: Boolean,
    columnCount: Int,
    section: CatalogSection,
    visibleSections: List<CatalogSection>,
    onSection: (CatalogSection) -> Unit,
    result: Result<Catalog>?,
    recentSeries: Boolean,
    toggleRecent: () -> Unit,
    openOffline: () -> Unit,
    hidden: Set<String>,
    category: String?,
    onCategory: (String?) -> Unit,
    credentialsSaved: Boolean,
    startupRefreshFailed: Boolean,
    showNumbers: Boolean,
    channelTextFilters: Set<String>,
    showLogos: Boolean,
    categoryLayout: CategoryLayout,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    toggleSearch: () -> Unit,
    groups: Map<Long, ChannelGroup>,
    hideCategory: (String) -> Unit,
    liveItems: List<Channel>,
    favorites: Set<Long>,
    showFavorites: Boolean,
    restoreSettingsButton: Boolean,
    onSettingsFocusRestored: () -> Unit,
    logoLoader: ImageLoader,
    providerUrl: HttpUrl,
    toggleFavorite: (Channel) -> Unit,
    returnItem: Long?,
    onReturnFocus: () -> Unit,
    retry: () -> Unit,
    settings: () -> Unit,
    open: (Channel, List<Channel>) -> Unit
) {
    val initial = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val accordionFocus = remember { FocusRequester() }
    val firstChannelFocus = remember { FocusRequester() }
    var pendingHeader by remember { mutableStateOf<String?>(null) }
    var pendingFirstChannel by remember { mutableStateOf(false) }
    val accordionState = rememberLazyGridState()
    val gridState = rememberLazyGridState()
    var gridCategory by rememberSaveable { mutableStateOf(category) }
    val settingsFocus = remember { FocusRequester() }
    var lastOpen by rememberSaveable { mutableStateOf<String?>(null) }
    val gutter = if (tv) 36.dp else 16.dp
    val catalog = result?.getOrNull()
    val live = section == CatalogSection.LIVE
    val accordion = !recentSeries && categoryLayout == CategoryLayout.ACCORDION && query.isBlank()
    val categories = remember(catalog, hidden, live) {
        (if (live) catalog?.liveCategories() else catalog?.categories).orEmpty().filterNot { it.id in hidden }
    }
    val shortcut = when {
        !live -> Category(ALL_CATEGORIES, "Tutte")
        showFavorites -> Category(FAVORITES, "Preferiti")
        else -> null
    }
    val headers = listOfNotNull(shortcut) + categories
    LaunchedEffect(accordion, category, lastOpen, headers) {
        val previous = lastOpen
        if (accordion && category == null && previous != null) {
            val index = headers.indexOfFirst { it.id == previous }
            if (index >= 0) accordionState.scrollToItem(index)
        }
    }
    val content = remember(catalog, liveItems, hidden, category, query, groups, favorites, live) {
        val groupedIds = groups.values.flatMap { group -> group.variants.mapNotNull { it.channel.id } }.toSet()
        val term = query.trim()
        (if (live) liveItems else catalog?.channels.orEmpty()).mapNotNull { item ->
            val itemCategory = if (live) catalog?.channelCategory(item) else item.categoryId
            if (itemCategory in hidden || (category != FAVORITES && category != ALL_CATEGORIES && term.isEmpty() &&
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
    val tile: @Composable (Channel, Modifier) -> Unit = { item, extra ->
        val shouldRestore = tv && item.id == returnItem
        val focus = if (shouldRestore) Modifier.focusRequester(restore) else Modifier
        if (live) {
            val favorite = item.id in favorites || groups[item.id]?.variants?.any { it.channel.id in favorites } == true
            LiveTile(item, tv, showNumbers, channelTextFilters, showLogos, favorite, logoLoader, providerUrl, focus.then(extra),
                { open(item, content) }, { toggleFavorite(item) })
        } else {
            CompositionLocalProvider(LocalThinCatalogButtons provides false) {
            CompactAction(tv, { open(item, content) }, Modifier.fillMaxWidth().then(focus).then(extra), true, false, false) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.widthIn(max = if (tv) 112.dp else 84.dp).aspectRatio(2f / 3f)) {
                        posterUrl(providerUrl, item.logo)?.let { poster ->
                            AsyncImage(poster.toString(), null, imageLoader = logoLoader,
                                modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (tv) androidx.tv.material3.Text(item.name.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    else Text(item.name.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            }
        }
        if (shouldRestore) LaunchedEffect(item.id) {
            withFrameNanos {}
            restore.requestFocus()
            onReturnFocus()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val accordionBottomPadding = (maxHeight - 125.dp).coerceAtLeast(8.dp)
        val categoryWidth = ((maxWidth - gutter * 2) * 0.43f).coerceAtMost(if (tv) 260.dp else 216.dp)
        Column(Modifier.fillMaxSize().padding(horizontal = gutter), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(tv, section, visibleSections, initial, onSection, toggleSearch, settings, settingsFocus)
            if (section == CatalogSection.SERIES) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action("Serie recenti", tv, toggleRecent, selected = recentSeries)
                    Action("Serie offline", tv, openOffline)
                }
            }
            if (recentSeries && catalog != null && content.isEmpty()) Text("Nessuna serie recente.")
            if (searching) {
                RemoteTextField(tv,
                    query, onQuery, Modifier.fillMaxWidth().focusRequester(searchFocus), singleLine = true,
                    label = { Text("Cerca in ${section.label.lowercase()}") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    trailingIcon = { Action("Chiudi", tv, toggleSearch) }
                )
            }
            if (!credentialsSaved) Text("Impossibile salvare le credenziali su questo dispositivo.")
            if (startupRefreshFailed) Text("Aggiornamento non riuscito. Mostro il catalogo salvato.",
                style = MaterialTheme.typography.labelMedium)
            if (catalog == null) {
                CatalogStatus(tv, result, "Impossibile caricare il catalogo.", retry)
                return@Column
            }
            if (!recentSeries && categoryLayout == CategoryLayout.TOP) {
                LazyRow(
                    Modifier.fillMaxWidth().focusGroup(),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (shortcut != null) item {
                        CategoryShortcut(tv, live, category, Modifier, onCategory)
                    }
                    items(categories, key = { requireNotNull(it.id) }) { item ->
                        HideableCategory(tv, item, item.id == category, Modifier.widthIn(max = 220.dp), hideCategory) {
                            onCategory(item.id)
                        }
                    }
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!recentSeries && categoryLayout == CategoryLayout.LEFT) {
                    VerticalCategories(tv, live, shortcut != null, categories, category, categoryWidth, onCategory, hideCategory)
                }
                if (accordion) {
                    LazyVerticalGrid(
                        GridCells.Fixed(columnCount),
                        Modifier.weight(1f), state = accordionState,
                        contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp,
                            bottom = if (category != null) accordionBottomPadding else 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        headers.forEachIndexed { headerIndex, header ->
                            val id = requireNotNull(header.id)
                            val expanded = category == id
                            item(key = "category/$id", span = { GridItemSpan(maxLineSpan) }) {
                                val needsFocus = id == pendingHeader || (category == null && id == lastOpen)
                                val focus = if (needsFocus) Modifier.focusRequester(accordionFocus) else Modifier
                                val down = if (tv && expanded && content.isNotEmpty()) Modifier.onTvDown {
                                    pendingFirstChannel = true
                                    val firstId = content.first().id
                                    val visible = accordionState.layoutInfo.visibleItemsInfo
                                    if (visible.none { it.key == firstId }) accordionState.requestScrollToItem(headerIndex + 1)
                                    true
                                } else Modifier
                                HideableCategory(tv, header, expanded, Modifier.fillMaxWidth().then(focus).then(down), hideCategory) {
                                    lastOpen = id
                                    onCategory(if (expanded) null else id)
                                    if (!expanded) {
                                        pendingHeader = if (tv) id else null
                                        accordionState.requestScrollToItem(headerIndex)
                                    }
                                }
                                if (tv && needsFocus) {
                                    LaunchedEffect(id) {
                                        withFrameNanos {}
                                        accordionFocus.requestFocus()
                                        if (pendingHeader == id) pendingHeader = null
                                    }
                                }
                            }
                            if (expanded) {
                                if (content.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                                    Text("Nessun contenuto in questa categoria.", Modifier.padding(12.dp))
                                }
                                itemsIndexed(content, key = { _, item -> requireNotNull(item.id) }) { index, item ->
                                    val first = tv && index == 0 && pendingFirstChannel
                                    val next = headers.getOrNull(headerIndex + 1)?.id
                                    val down = if (tv && next != null) Modifier.onTvDown {
                                        val info = accordionState.layoutInfo
                                        val focused = info.visibleItemsInfo.firstOrNull { it.key == item.id }
                                        val last = info.visibleItemsInfo.firstOrNull { it.key == content.last().id }
                                        val lastRow = if (live) index / columnCount == content.lastIndex / columnCount
                                            else focused != null && last != null && focused.row == last.row
                                        if (!lastRow) false else {
                                            lastOpen = next
                                            pendingHeader = next
                                            onCategory(next)
                                            accordionState.requestScrollToItem(headerIndex + 1)
                                            true
                                        }
                                    } else Modifier
                                    val focus = if (first) Modifier.focusRequester(firstChannelFocus) else Modifier
                                    tile(item, focus.then(down))
                                    if (first) LaunchedEffect(item.id) {
                                        withFrameNanos {}
                                        firstChannelFocus.requestFocus()
                                        pendingFirstChannel = false
                                    }
                                }
                            }
                        }
                    }
                } else if (content.isEmpty()) {
                    Text(if (query.isNotBlank()) "Nessun risultato." else "Nessun contenuto in questa categoria.",
                        Modifier.weight(1f).padding(12.dp))
                } else {
                    LazyVerticalGrid(
                            GridCells.Fixed(columnCount),
                            Modifier.weight(1f), state = gridState,
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                        items(content, key = { requireNotNull(it.id) }) { tile(it, Modifier) }
                    }
                }
                if (!recentSeries && categoryLayout == CategoryLayout.RIGHT) {
                    VerticalCategories(tv, live, shortcut != null, categories, category, categoryWidth, onCategory, hideCategory)
                }
            }
        }
    }
    LaunchedEffect(tv, searching) {
        if (returnItem == null && !restoreSettingsButton) {
            if (searching) searchFocus.requestFocus() else if (tv) initial.requestFocus()
        }
    }
    LaunchedEffect(category, accordion) {
        if (!accordion && gridCategory != category) gridState.requestScrollToItem(0)
        gridCategory = category
    }
    LaunchedEffect(tv, restoreSettingsButton, returnItem, content, accordion) {
        if (tv && restoreSettingsButton) {
            settingsFocus.requestFocus()
            onSettingsFocusRestored()
            return@LaunchedEffect
        }
        val index = content.indexOfFirst { it.id == returnItem }
        if (tv && index >= 0) {
            if (accordion) {
                val header = headers.indexOfFirst { it.id == category }
                if (header >= 0) accordionState.scrollToItem(header + 1 + index)
            } else gridState.scrollToItem(index)
        } else if (tv && returnItem != null && catalog != null) {
            initial.requestFocus()
            onReturnFocus()
        }
    }
}

private fun Modifier.onTvDown(move: () -> Boolean): Modifier = onPreviewKeyEvent {
    val event = it.nativeKeyEvent
    event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN &&
        event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 && move()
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
    tv: Boolean, live: Boolean, showShortcut: Boolean, categories: List<Category>, category: String?,
    width: androidx.compose.ui.unit.Dp, select: (String?) -> Unit, hide: (String) -> Unit
) {
    LazyColumn(
        Modifier.width(width).fillMaxHeight().focusGroup(),
        contentPadding = PaddingValues(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (showShortcut) item { CategoryShortcut(tv, live, category, Modifier.fillMaxWidth(), select) }
        items(categories, key = { requireNotNull(it.id) }) { item ->
            HideableCategory(tv, item, item.id == category, Modifier.fillMaxWidth(), hide) { select(item.id) }
        }
    }
}

@Composable
private fun HideableCategory(
    tv: Boolean, item: Category, selected: Boolean, modifier: Modifier, hide: (String) -> Unit, select: () -> Unit
) {
    val id = requireNotNull(item.id)
    val longClick = if (id == FAVORITES || id == ALL_CATEGORIES) null else ({ hide(id) })
    CompactAction(tv, select, modifier, true, selected, true, onLongClick = longClick) {
        val label = if (selected) "✓ ${item.name.orEmpty()}" else item.name.orEmpty()
        if (tv) androidx.tv.material3.Text(ui(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LiveTile(
    item: Channel, tv: Boolean, showNumber: Boolean, channelTextFilters: Set<String>, showLogo: Boolean, favorite: Boolean, loader: ImageLoader,
    providerUrl: HttpUrl, focus: Modifier, play: () -> Unit, toggle: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val remotePress = remoteLongPress(tv, play) { menu = true }
    val logo = remember(item.logo, providerUrl, showLogo) {
        item.logo?.takeIf { showLogo && it.isNotBlank() }?.let(providerUrl::resolve)
            ?.takeIf { (!providerUrl.isHttps || it.isHttps) && it.username.isEmpty() && it.password.isEmpty() }
    }
    val thin = LocalThinCatalogButtons.current
    CompactAction(tv, play, Modifier.fillMaxWidth().heightIn(min = if (thin) 28.dp else if (tv) 48.dp else 46.dp)
        .then(focus).then(remotePress),
        true, false, false, onLongClick = { menu = true }, thin = thin) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (logo != null) {
                    AsyncImage(logo.toString(), contentDescription = null, imageLoader = loader,
                        modifier = Modifier.size(if (thin) 22.dp else if (tv) 34.dp else 22.dp))
                }
                val label = item.displayName(showNumber, channelTextFilters)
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
private fun remoteLongPress(tv: Boolean, click: () -> Unit, longClick: () -> Unit): Modifier {
    var armedKey by remember { mutableIntStateOf(-1) }
    return if (tv) Modifier.onPreviewKeyEvent {
        val event = it.nativeKeyEvent
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
            android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, android.view.KeyEvent.KEYCODE_BUTTON_A -> {
                when (event.action) {
                    android.view.KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) armedKey = event.keyCode
                    android.view.KeyEvent.ACTION_UP -> if (armedKey == event.keyCode) {
                        armedKey = -1
                        if (!event.isCanceled) {
                            if (event.eventTime - event.downTime >= android.view.ViewConfiguration.getLongPressTimeout()) {
                                longClick()
                            } else click()
                        }
                    }
                }
                true
            }
            else -> false
        }
    } else Modifier
}

@Composable
private fun SectionHeader(
    tv: Boolean,
    section: CatalogSection,
    sections: List<CatalogSection>,
    focus: FocusRequester,
    select: (CatalogSection) -> Unit,
    search: () -> Unit,
    settings: () -> Unit, settingsFocus: FocusRequester
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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
        SettingsAction(tv, settings, Modifier.focusRequester(settingsFocus))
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
    displayChoice: DisplayChoice?,
    selectDisplay: (DisplayChoice?) -> Unit,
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
    filters: Set<String>,
    changeFilters: (Set<String>, String?) -> Unit,
    disabledFilters: Set<String>,
    toggleFilter: (String) -> Unit,
    thinButtons: Boolean,
    toggleThin: () -> Unit,
    columns: Map<CatalogSection, Int>,
    changeColumns: (CatalogSection, Int) -> Unit,
    liveOrder: List<String>,
    changeLiveOrder: (List<String>) -> Unit,
    showSubtitles: Boolean,
    bufferProfile: LiveBufferProfile,
    changeBufferProfile: (LiveBufferProfile) -> Unit,
    toggleSubtitles: () -> Unit,
    lockedCategories: Set<String>,
    toggleLock: (String) -> Unit,
    changePin: () -> Unit,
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
    signOut: () -> Unit
) {
    val focus = remember { FocusRequester() }
    var lastMenuPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    var lastChannelPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    var lastDisplayChoice by rememberSaveable { mutableStateOf<DisplayChoice?>(null) }
    var returnFromDownloads by rememberSaveable { mutableStateOf(false) }
    val menuPages = listOf(SettingsPage.DISPLAY, SettingsPage.CATALOGS, SettingsPage.CHANNELS, SettingsPage.PROVIDER,
        SettingsPage.EPG, SettingsPage.PLAYBACK, SettingsPage.LANGUAGE, SettingsPage.STARTUP, SettingsPage.ABOUT)
    val restoreIndex = when (page) {
        SettingsPage.MENU -> menuPages.indexOf(lastMenuPage)
        SettingsPage.CHANNELS -> channelSettings.indexOf(lastChannelPage)
        SettingsPage.DISPLAY -> if (displayChoice == null) lastDisplayChoice?.ordinal?.plus(2) ?: -1 else -1
        SettingsPage.PLAYBACK -> if (returnFromDownloads) 0 else -1
        else -> -1
    }
    val restoreFocus = remember { FocusRequester() }
    val transfer = LocalTransfer.current
    var filterInput by rememberSaveable(page) { mutableStateOf("") }
    var editingFilter by rememberSaveable(page) { mutableStateOf<String?>(null) }
    val filterFocus = remember { FocusRequester() }
    val settingsList = key(page, displayChoice) { androidx.compose.foundation.lazy.rememberLazyListState() }
    LaunchedEffect(editingFilter, page) {
        if (page in listOf(SettingsPage.FILTERS, SettingsPage.CHANNEL_TEXT) && editingFilter != null) {
            settingsList.scrollToItem(2)
            withFrameNanos {}
            if (tv) filterFocus.requestFocus()
        }
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(displayChoice?.label ?: page.label, style = MaterialTheme.typography.titleMedium)
        }
        CompositionLocalProvider(LocalSettingsAlignment provides true) {
        key(page, displayChoice) {
            LazyColumn(
                modifier = Modifier.focusRequester(focus).focusGroup(),
                state = settingsList,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (page) {
                    SettingsPage.MENU, SettingsPage.CHANNELS -> items(if (page == SettingsPage.CHANNELS) channelSettings else menuPages) { target ->
                        val previous = if (page == SettingsPage.CHANNELS) lastChannelPage else lastMenuPage
                        val row = if (target == previous) Modifier.focusRequester(restoreFocus) else Modifier
                        CategoryAction(tv, target.label, target == previous, row.fillMaxWidth()) {
                            if (page == SettingsPage.CHANNELS) lastChannelPage = target else lastMenuPage = target
                            navigate(target)
                        }
                    }
                    SettingsPage.CATEGORIES -> {
                        item {
                            Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CatalogSection.entries.forEach { item ->
                                    CategoryAction(tv, item.label, section == item, Modifier.weight(1f), { select(item) })
                                }
                            }
                        }
                        when {
                            enabled[section] != true -> item { Text("Catalogo disattivato.") }
                            catalog?.getOrNull() == null -> item { CatalogStatus(tv, catalog, "Categorie non disponibili.", retry) }
                            else -> {
                                val source = catalog.getOrNull()
                                val categories = (if (section == CatalogSection.LIVE) source?.liveCategories()?.orderedBy(liveOrder) else source?.categories).orEmpty()
                                if (categories.isEmpty()) item { Text("Nessuna categoria disponibile.") }
                                else item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Action("Mostra tutte", tv, showAll, Modifier.weight(1f))
                                        Action("Nascondi tutte", tv, hideAll, Modifier.weight(1f))
                                    }
                                }
                                if (section == CatalogSection.LIVE && liveOrder.isNotEmpty()) item {
                                    Action("Ripristina ordine del provider", tv, { changeLiveOrder(emptyList()) })
                                }
                                items(categories, key = { requireNotNull(it.id) }) { item ->
                                    val id = requireNotNull(item.id)
                                    if (section == CatalogSection.LIVE) {
                                        val index = categories.indexOf(item)
                                        val ids = categories.mapNotNull { it.id }
                                        fun move(step: Int) {
                                            val reordered = ids.toMutableList()
                                            reordered.add(index + step, reordered.removeAt(index))
                                            changeLiveOrder(reordered)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            ToggleSetting(tv, item.name.orEmpty(), id !in hidden, Modifier.weight(1f)) { onToggleCategory(id) }
                                            ReorderArrow(tv, true, index > 0) { move(-1) }
                                            ReorderArrow(tv, false, index < ids.lastIndex) { move(1) }
                                        }
                                    } else {
                                        ToggleSetting(tv, item.name.orEmpty(), id !in hidden) { onToggleCategory(id) }
                                    }
                                }
                            }
                        }
                    }
                    SettingsPage.DISPLAY -> {
                        if (displayChoice == null) item { ToggleSetting(tv, "Pulsanti fini", thinButtons, toggleThin) }
                        if (displayChoice == null) item { ToggleSetting(tv, "Mostra numero canale", showNumbers, onToggleNumbers) }
                        if (displayChoice == null) DisplayChoice.entries.forEach { choice ->
                            item(key = "display/${choice.name}") {
                                val row = if (choice == lastDisplayChoice) Modifier.focusRequester(restoreFocus) else Modifier
                                CategoryAction(tv, choice.label, false, row.fillMaxWidth()) {
                                    lastDisplayChoice = choice
                                    selectDisplay(choice)
                                }
                            }
                        } else when (displayChoice) {
                                DisplayChoice.LIVE_COLUMNS, DisplayChoice.MOVIE_COLUMNS, DisplayChoice.SERIES_COLUMNS -> {
                                    val catalog = when (displayChoice) {
                                        DisplayChoice.LIVE_COLUMNS -> CatalogSection.LIVE
                                        DisplayChoice.MOVIE_COLUMNS -> CatalogSection.MOVIES
                                        else -> CatalogSection.SERIES
                                    }
                                    displayOptions((1..6).toList(), columns.getValue(catalog), tv, { it.toString() }) { changeColumns(catalog, it) }
                                }
                                DisplayChoice.POSITION -> displayOptions(CategoryLayout.entries, layout, tv, { it.label }, changeLayout)
                                DisplayChoice.THEME -> displayOptions(AppTheme.entries, appearance.theme, tv, { it.label }) { appearance.theme = it }
                                DisplayChoice.COLOR -> displayOptions(ThemeColor.entries, appearance.color, tv, { it.label }) { appearance.color = it }
                                DisplayChoice.INTERFACE_SIZE -> displayOptions(InterfaceSize.entries, appearance.size, tv, { it.label }) { appearance.size = it }
                                DisplayChoice.TEXT_SIZE -> displayOptions(InterfaceSize.entries, appearance.textSize, tv, { it.label }) { appearance.textSize = it }
                                DisplayChoice.FONT -> displayOptions(InterfaceFont.entries, appearance.font, tv, { it.label }) { appearance.font = it }
                                DisplayChoice.LOGOS -> item { ToggleSetting(tv, "Mostra loghi dei canali", showLogos, toggleLogos) }
                        }
                    }
                    SettingsPage.LANGUAGE -> items(UiLanguage.displayOrder) { option ->
                        CategoryAction(tv, option.label, option == appearance.language, Modifier.fillMaxWidth(),
                            { appearance.language = option })
                    }
                    SettingsPage.CATALOGS -> {
                        items(listOf(CatalogSection.MOVIES, CatalogSection.SERIES)) { item ->
                            ToggleSetting(tv, item.label, enabled[item] == true) { onToggleSection(item) }
                        }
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
                        item { Action("Mostra QR delle impostazioni", tv, { transfer(TransferPage.OFFER_SETTINGS) }, Modifier.fillMaxWidth()) }
                        item { Action("Gestisci dal telefono via QR", tv, { transfer(TransferPage.RECEIVE_PROVIDER) }, Modifier.fillMaxWidth()) }
                        item { Action(if (tv) "Invia impostazioni a un dispositivo" else "Scansiona QR per collegare un dispositivo", tv,
                            { transfer(TransferPage.SEND) }, Modifier.fillMaxWidth()) }
                        item { Text("Indirizzo del provider", style = MaterialTheme.typography.titleSmall) }
                        item { Text(account.server.toString(), style = MaterialTheme.typography.bodySmall) }
                        item { Text("Account · ${account.username}", style = MaterialTheme.typography.bodySmall) }
                        item { Action("Modifica provider", tv, editProvider, Modifier.fillMaxWidth()) }
                        item { Action("Rimuovi provider", tv, signOut, Modifier.fillMaxWidth()) }
                    }
                    SettingsPage.PLAYBACK -> {
                        item { Action("Download", tv, { returnFromDownloads = true; navigate(SettingsPage.DOWNLOADS) },
                            Modifier.fillMaxWidth().then(if (returnFromDownloads) Modifier.focusRequester(restoreFocus) else Modifier)) }
                        item { ToggleSetting(tv, "Mostra sottotitoli", showSubtitles, toggleSubtitles) }
                        item {
                            Text("Buffering della diretta", style = MaterialTheme.typography.titleSmall)
                            Text("Avvio rapido attende meno dati. Più stabile attende più dati prima di riprodurre.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        displayOptions(LiveBufferProfile.entries, bufferProfile, tv, { it.label }, changeBufferProfile)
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
                    SettingsPage.STARTUP -> item { StartupSettings(tv, appearance) }
                    SettingsPage.PARENTAL -> {
                        item { Action("Cambia PIN", tv, changePin, Modifier.fillMaxWidth()) }
                        items(CatalogSection.entries.filter { enabled[it] == true }) { option ->
                            CategoryAction(tv, option.label, option == section, Modifier.fillMaxWidth(), { select(option) })
                        }
                        val source = catalog?.getOrNull()
                        if (enabled[section] != true) item { Text("Catalogo disattivato.") }
                        else if (source == null) item { CatalogStatus(tv, catalog, "Impossibile caricare il catalogo.", retry) }
                        else items(if (section == CatalogSection.LIVE) source.liveCategories() else source.categories) { option ->
                            option.id?.let { id ->
                                ToggleSetting(tv, option.name.orEmpty(), id in lockedCategories, { toggleLock(id) })
                            }
                        }
                    }
                    SettingsPage.DOWNLOADS -> item { DownloadSettings(tv) }
                    SettingsPage.ABOUT -> item { AppInformation(tv) }
                    SettingsPage.FILTERS, SettingsPage.CHANNEL_TEXT -> {
                        item { Action("Collega dispositivi", tv, { transfer(TransferPage.LINK_FILTERS) }, Modifier.fillMaxWidth()) }
                        item {
                            Text(if (page == SettingsPage.CHANNEL_TEXT) "Il testo inserito viene rimosso dal nome senza nascondere il canale."
                                else "Un testo semplice cerca ovunque nel nome. % e * sostituiscono qualsiasi sequenza.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        item {
                            RemoteTextField(tv, filterInput, { filterInput = it.take(120) }, Modifier.fillMaxWidth().focusRequester(filterFocus),
                                singleLine = true, label = { Text("Nome o filtro del canale") },
                                placeholder = { Text("%FHD%") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                        }
                        item {
                            val pattern = filterInput.trim()
                            Action(if (editingFilter == null) "Aggiungi filtro" else "Salva filtro", tv, {
                                changeFilters((filters - setOfNotNull(editingFilter)) + pattern, editingFilter)
                                editingFilter = null
                                filterInput = ""
                            }, Modifier.fillMaxWidth(), enabled = pattern.isNotEmpty() &&
                                filters.none { it != editingFilter && it.equals(pattern, ignoreCase = true) })
                            if (editingFilter != null) Action("Annulla", tv, { editingFilter = null; filterInput = "" })
                        }
                        if (filters.isEmpty()) item { Text("Nessun filtro attivo.") }
                        items(filters.sorted(), key = { it }) { pattern ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (page == SettingsPage.FILTERS) {
                                    ToggleSetting(tv, pattern, pattern !in disabledFilters, Modifier.weight(2f)) { toggleFilter(pattern) }
                                } else androidx.compose.material3.Text(pattern, Modifier.weight(1f), maxLines = 2)
                                FilterIconAction(tv, R.drawable.ic_edit_filter, "Modifica filtro") { editingFilter = pattern; filterInput = pattern }
                                FilterIconAction(tv, R.drawable.ic_delete_download, "Rimuovi filtro") {
                                    if (editingFilter == pattern) { editingFilter = null; filterInput = "" }
                                    changeFilters(filters - pattern, null)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
    LaunchedEffect(tv, page, displayChoice) {
        if (!tv) return@LaunchedEffect
        if (restoreIndex >= 0) {
            settingsList.scrollToItem(restoreIndex)
            withFrameNanos {}
            restoreFocus.requestFocus()
        } else focus.requestFocus()
    }
}

@Composable
private fun FilterIconAction(tv: Boolean, drawable: Int, label: String, click: () -> Unit) {
    CompactAction(tv, click, Modifier.width(44.dp), true, false, false, icon = true) {
        Icon(androidx.compose.ui.res.painterResource(drawable), ui(label), Modifier.size(18.dp),
            tint = if (tv) androidx.tv.material3.LocalContentColor.current else LocalContentColor.current)
    }
}

private fun <T> LazyListScope.displayOptions(
    options: List<T>, current: T, tv: Boolean, label: (T) -> String, select: (T) -> Unit
) {
    items(options) { option ->
        CategoryAction(tv, label(option), option == current, Modifier.fillMaxWidth()) {
            select(option)
        }
    }
}

@Composable
internal fun ToggleSetting(tv: Boolean, label: String, checked: Boolean, toggle: () -> Unit) =
    ToggleSetting(tv, label, checked, Modifier.fillMaxWidth(), toggle)

@Composable
private fun ReorderArrow(tv: Boolean, up: Boolean, enabled: Boolean, move: () -> Unit) {
    val label = ui(if (up) "Sposta su" else "Sposta giù")
    CompactAction(tv, move, Modifier.semantics { contentDescription = label }, enabled, false, false, icon = true) {
        Text(if (up) "↑" else "↓")
    }
}

@Composable
private fun ToggleSetting(tv: Boolean, label: String, checked: Boolean, modifier: Modifier, toggle: () -> Unit) {
    CompactAction(tv, toggle, modifier.heightIn(min = if (LocalThinCatalogButtons.current) 30.dp else 48.dp).semantics {
        role = Role.Switch
        toggleableState = ToggleableState(checked)
    }, true, false, false) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (tv) androidx.tv.material3.Text(ui(label), Modifier.weight(1f))
            else Text(label, Modifier.weight(1f))
            Switch(checked, onCheckedChange = null)
        }
    }
}

@Composable
private fun SeriesScreen(
    tv: Boolean,
    name: String,
    result: Result<List<Season>>?,
    returnEpisode: Long?,
    onReturnFocus: () -> Unit,
    retry: () -> Unit,
    download: (List<Episode>) -> Unit,
    play: (Episode) -> Unit
) {
    val initial = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val episodeList = androidx.compose.foundation.lazy.rememberLazyListState()
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val downloads by MediaDownloads.status.collectAsStateWithLifecycle()
        DownloadIndicator(downloads)
        val seasons = result?.getOrNull()
        if (seasons == null) {
            CatalogStatus(tv, result, "Impossibile caricare gli episodi.", retry)
        } else if (seasons.isEmpty()) {
            Text("Nessun episodio disponibile.")
        } else {
            LazyColumn(
                modifier = Modifier.focusRequester(initial).focusGroup(),
                state = episodeList,
                contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                seasons.forEach { season ->
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Stagione ${season.number}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            Action("Scarica stagione", tv, { download(season.episodes) })
                        }
                    }
                    items(season.episodes, key = { "${season.number}/${it.id}" }) { item ->
                        val shouldRestore = tv && item.id == returnEpisode
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Action(item.label(), tv, { play(item) },
                                Modifier.weight(1f).heightIn(min = if (LocalThinCatalogButtons.current) 34.dp else 54.dp)
                                    .then(if (shouldRestore) Modifier.focusRequester(restore) else Modifier))
                            CompactAction(tv, { download(listOf(item)) }, Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp),
                                enabled = true, selected = false, category = false, icon = true) {
                                Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_download), ui("Scarica episodio"), Modifier.size(20.dp))
                            }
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
    }
    LaunchedEffect(tv, result, returnEpisode) {
        val seasons = result?.getOrNull().orEmpty()
        if (!tv || seasons.isEmpty()) return@LaunchedEffect
        if (returnEpisode == null) return@LaunchedEffect
        val rows = seasons.flatMap { season -> listOf<Long?>(null) + season.episodes.map { it.id } }
        val index = rows.indexOf(returnEpisode)
        if (index >= 0) episodeList.scrollToItem(index)
    }
    LaunchedEffect(tv, result) { if (tv && result?.getOrNull()?.isNotEmpty() == true && returnEpisode == null) initial.requestFocus() }
}

@Composable
private fun OfflineSeriesScreen(
    tv: Boolean, available: List<OfflineEpisode>?, series: Long?, select: (Long) -> Unit,
    play: (OfflineEpisode) -> Unit, remove: suspend (OfflineEpisode) -> Unit
) {
    val focus = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val episodes = available.orEmpty().filter { series == null || it.series == series }
        Text(episodes.firstOrNull()?.seriesTitle?.takeIf { series != null } ?: "Serie offline",
            style = MaterialTheme.typography.headlineSmall)
        when {
            available == null -> CircularProgressIndicator(Modifier.size(24.dp))
            episodes.isEmpty() -> Text("Nessun episodio disponibile offline.")
            else -> LazyColumn(Modifier.focusRequester(focus).focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (series == null) {
                    items(episodes.distinctBy { it.series }, key = { it.series }) { item ->
                        Action(item.seriesTitle, tv, { select(item.series) }, Modifier.fillMaxWidth())
                    }
                } else items(episodes, key = { it.episode }) { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Action(item.title, tv, { play(item) }, Modifier.weight(1f))
                        DeleteDownloadAction(tv, item.title, item.uri) { remove(item) }
                    }
                }
            }
        }
    }
    LaunchedEffect(tv, series, available) { if (tv && available.orEmpty().any { series == null || it.series == series }) focus.requestFocus() }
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

private fun Channel.displayName(showNumber: Boolean, textFilters: Set<String>): String {
    val title = cleanChannelName(name.orEmpty(), textFilters)
    return if (showNumber && !number.isNullOrBlank() && number != "0") "$number · $title" else title
}

internal fun cleanChannelName(name: String, filters: Set<String>): String {
    if (filters.isEmpty()) return name
    val cleaned = filters.asSequence().map(String::trim).filter(String::isNotEmpty)
        .sortedByDescending(String::length).fold(name) { text, part -> text.replace(part, "", ignoreCase = true) }
    return cleaned.replace(Regex("\\s{2,}"), " ").trim().ifBlank { name }
}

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
