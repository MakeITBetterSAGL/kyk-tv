package app.kyktv.player

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.Text as TvText
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme

internal val Background = Color(0xFF101113)
private val SurfaceColor = Color(0xFF1C1E22)
private val Foreground = Color(0xFFF5F5F7)
private val Accent = Color(0xFFA7C7BD)

class MainActivity : ComponentActivity() {
    private val model by viewModels<SessionViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val tv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContent {
            val session by model.session.collectAsStateWithLifecycle()
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Accent, onPrimary = Background, background = Background,
                onBackground = Foreground, surface = SurfaceColor, onSurface = Foreground
            )) {
                TvTheme(colorScheme = tvDarkColorScheme(
                    primary = Accent, onPrimary = Background, background = Background,
                    onBackground = Foreground, surface = SurfaceColor, onSurface = Foreground,
                    inverseSurface = Accent, inverseOnSurface = Background
                )) {
                    Surface(Modifier.fillMaxSize(), color = Background) {
                        when (val current = session) {
                            is Session.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(28.dp))
                            }
                            is Session.Login -> LoginScreen(tv, current, model::login)
                            is Session.RestoreFailed -> RestoreScreen(tv, current, model::restore, model::signOut)
                            is Session.Ready -> LiveScreen(tv, current, model::signOut)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Action(
    label: String,
    tv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false
) {
    if (tv) {
        TvButton(onClick = onClick, modifier = modifier, enabled = enabled) {
            TvText(label, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.Unspecified)
        }
    } else {
        val colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()
        Button(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LoginScreen(tv: Boolean, session: Session.Login, login: (String, String, String) -> Unit) {
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val initialFocus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("KYK TV", style = MaterialTheme.typography.displaySmall)
            Text("Accedi al tuo account Xtream", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                server, { server = it }, Modifier.fillMaxWidth().focusRequester(initialFocus),
                enabled = !session.busy, singleLine = true, label = { Text("Indirizzo del provider") },
                placeholder = { Text("https:// oppure http://") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            if (server.trimStart().startsWith("http://", ignoreCase = true)) {
                Text(
                    "Con HTTP, credenziali e video viaggiano senza cifratura.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            OutlinedTextField(
                username, { username = it }, Modifier.fillMaxWidth(),
                enabled = !session.busy, singleLine = true, label = { Text("Nome utente") }
            )
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(),
                enabled = !session.busy, singleLine = true, label = { Text("Password") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
            )
            session.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Action(if (session.busy) "Accesso in corso…" else "Accedi", tv,
                { login(server, username, password) }, enabled = !session.busy, selected = true)
        }
    }
    LaunchedEffect(tv) { if (tv) initialFocus.requestFocus() }
}

@Composable
private fun RestoreScreen(tv: Boolean, session: Session.RestoreFailed, retry: () -> Unit, signOut: () -> Unit) {
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Account salvato", style = MaterialTheme.typography.headlineSmall)
            Text(session.message)
            Action("Riprova", tv, retry, Modifier.focusRequester(focus), selected = true)
            Action("Rimuovi account", tv, signOut)
        }
    }
    LaunchedEffect(tv) { if (tv) focus.requestFocus() }
}

@Composable
private fun LiveScreen(tv: Boolean, session: Session.Ready, signOut: () -> Unit) {
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var playingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var categoryMenu by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val catalog = session.catalog
    val channel = remember(playingId, catalog) { catalog.channels.firstOrNull { it.id == playingId } }
    val channels = remember(category, catalog) {
        if (category == null) catalog.channels else catalog.channels.filter { it.categoryId == category }
    }
    val focus = remember { FocusRequester() }
    if (channel != null) {
        BackHandler { playingId = null }
        LivePlayer(session.account, channel, tv) { playingId = null }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val sidebar = tv || maxWidth >= 760.dp
        val gutter = if (tv) 36.dp else 16.dp
        Column(Modifier.fillMaxSize().padding(horizontal = gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("KYK TV · Diretta", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Action("Esci", tv, { confirmSignOut = true })
            }
            if (!session.credentialsSaved) Text("Impossibile salvare le credenziali su questo dispositivo.")
            if (!sidebar) {
                Box {
                    val label = catalog.categories.firstOrNull { it.id == category }?.name ?: "Tutti i canali"
                    Action(label, false, { categoryMenu = true })
                    DropdownMenu(categoryMenu, { categoryMenu = false }) {
                        DropdownMenuItem(text = { Text("Tutti i canali") }, onClick = {
                            category = null
                            categoryMenu = false
                        })
                        catalog.categories.forEach { item ->
                            DropdownMenuItem(text = { Text(item.name.orEmpty()) }, onClick = {
                                category = item.id
                                categoryMenu = false
                            })
                        }
                    }
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (sidebar) {
                    LazyColumn(Modifier.width(if (tv) 218.dp else 180.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
                        item {
                            Action(if (category == null) "✓ Tutti i canali" else "Tutti i canali",
                                tv, { category = null }, Modifier.fillMaxWidth().focusRequester(focus),
                                selected = category == null)
                        }
                        items(catalog.categories, key = { requireNotNull(it.id) }) { item ->
                            val label = if (category == item.id) "✓ ${item.name}" else item.name.orEmpty()
                            Action(label, tv, { category = item.id }, Modifier.fillMaxWidth(), selected = category == item.id)
                        }
                    }
                }
                if (channels.isEmpty()) {
                    Text("Nessun canale in questa categoria.", Modifier.padding(12.dp))
                } else {
                    key(category) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(if (tv) 180.dp else 156.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(channels, key = { requireNotNull(it.id) }) { item ->
                                Action(item.name.orEmpty(), tv, { playingId = item.id },
                                    Modifier.fillMaxWidth().heightIn(min = 56.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(tv) { if (tv) focus.requestFocus() }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Uscire dall’account?") },
            text = { Text("Le credenziali salvate verranno rimosse da questo dispositivo.") },
            confirmButton = { Action("Esci", tv, { confirmSignOut = false; signOut() }) },
            dismissButton = { Action("Annulla", tv, { confirmSignOut = false }) }
        )
    }
}
