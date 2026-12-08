package app.kyktv.player

import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults as TvButtonDefaults
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.Text as TvText
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme

internal val Background = Color(0xFF101113)
private val SurfaceColor = Color(0xFF1C1E22)
private val Foreground = Color(0xFFF5F5F7)
private val Accent = Color(0xFFA7C7BD)

class MainActivity : ComponentActivity() {
    private val model by viewModels<SessionViewModel>()
    private var usingRemote by mutableStateOf(false)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        detectRemote(event)
        return super.onKeyDown(keyCode, event)
    }

    private fun detectRemote(event: KeyEvent) {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER) {
            usingRemote = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val television = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            getSystemService(UiModeManager::class.java).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        setContent {
            val tv = television || usingRemote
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
                    Surface(Modifier.fillMaxSize().onPreviewKeyEvent {
                        detectRemote(it.nativeKeyEvent)
                        false
                    }, color = Background) {
                        when (val current = session) {
                            is Session.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(28.dp))
                            }
                            is Session.Login -> LoginScreen(tv, current, model::login)
                            is Session.RestoreFailed -> RestoreScreen(tv, current, model::restore, model::signOut)
                            is Session.Ready -> LibraryScreen(tv, window, current, model::signOut)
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
        TvButton(onClick = onClick, modifier = modifier, enabled = enabled,
            colors = TvButtonDefaults.colors(
                containerColor = if (selected) Accent.copy(alpha = 0.22f) else SurfaceColor,
                contentColor = Foreground,
                focusedContainerColor = Accent,
                focusedContentColor = Background
            )) {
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
