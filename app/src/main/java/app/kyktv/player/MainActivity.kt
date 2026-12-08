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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults as TvButtonDefaults
import androidx.tv.material3.LocalContentColor as TvContentColor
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
            val appearance = remember { AppearancePreferences(this) }
            var theme by remember { mutableStateOf(appearance.theme) }
            val dark = when (theme) {
                AppTheme.DARK -> true
                AppTheme.LIGHT -> false
                AppTheme.SYSTEM -> isSystemInDarkTheme()
            }
            val colors = if (dark) darkColorScheme(
                primary = Accent, onPrimary = Background, background = Background, surface = SurfaceColor,
                onBackground = Foreground, onSurface = Foreground,
                secondaryContainer = Color(0xFF293A35), onSecondaryContainer = Color(0xFFD4E7DF)
            ) else lightColorScheme(
                primary = Color(0xFF356457), onPrimary = Color.White,
                background = Color(0xFFF5F6F3), surface = Color(0xFFE6EAE6),
                onBackground = Color(0xFF18221E), onSurface = Color(0xFF18221E),
                secondaryContainer = Color(0xFFD2E5DC), onSecondaryContainer = Color(0xFF203B32)
            )
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                    navigationBarStyle = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                )
            }
            MaterialTheme(colorScheme = colors) {
                TvTheme(colorScheme = tvDarkColorScheme(
                    primary = colors.primary, onPrimary = colors.onPrimary, background = colors.background,
                    onBackground = colors.onBackground, surface = colors.surface, onSurface = colors.onSurface,
                    inverseSurface = colors.primary, inverseOnSurface = colors.onPrimary
                )) {
                    Surface(Modifier.fillMaxSize().onPreviewKeyEvent {
                        detectRemote(it.nativeKeyEvent)
                        false
                    }, color = colors.background) {
                        when (val current = session) {
                            is Session.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(28.dp))
                            }
                            is Session.Login -> LoginScreen(tv, current, model::login)
                            is Session.RestoreFailed -> RestoreScreen(tv, current, model::restore, model::signOut)
                            is Session.Ready -> LibraryScreen(tv, window, current, theme, {
                                theme = it
                                appearance.theme = it
                            }, model::signOut)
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
    selected: Boolean = false,
    category: Boolean = false
) {
    CompactAction(tv, onClick, modifier, enabled, selected, category) {
        val style = MaterialTheme.typography.labelMedium.copy(fontSize = if (tv) 13.sp else 12.sp)
        if (tv) TvText(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SettingsAction(tv: Boolean, onClick: () -> Unit) {
    CompactAction(tv, onClick, Modifier, true, false, false, icon = true) {
        Icon(
            Icons.Default.Settings, contentDescription = "Impostazioni", modifier = Modifier.size(19.dp),
            tint = if (tv) TvContentColor.current else LocalContentColor.current
        )
    }
}

@Composable
private fun CompactAction(
    tv: Boolean, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, selected: Boolean,
    category: Boolean, icon: Boolean = false, content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(7.dp)
    val container = when {
        selected -> colors.primary
        category -> colors.secondaryContainer
        else -> colors.surface
    }
    val foreground = when {
        selected -> colors.onPrimary
        category -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    val padding = PaddingValues(horizontal = if (icon) 10.dp else 13.dp, vertical = 6.dp)
    if (tv) {
        TvButton(onClick = onClick, modifier = modifier, enabled = enabled,
            shape = TvButtonDefaults.shape(shape), contentPadding = padding,
            colors = TvButtonDefaults.colors(
                containerColor = container, contentColor = foreground,
                focusedContainerColor = colors.primary, focusedContentColor = colors.onPrimary
            )) {
            content()
        }
    } else {
        Button(onClick = onClick, modifier = modifier, enabled = enabled, shape = shape, contentPadding = padding,
            colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = foreground)) {
            content()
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
