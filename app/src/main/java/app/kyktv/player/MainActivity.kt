package app.kyktv.player

import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults as TvButtonDefaults
import androidx.tv.material3.LocalContentColor as TvContentColor
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.Text as TvText
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme

internal val Background = Color(0xFF101113)
private val SurfaceColor = Color(0xFF1C1E22)
private val Foreground = Color(0xFFF5F5F7)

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
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val television = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            getSystemService(UiModeManager::class.java).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        setContent {
            val tv = television || usingRemote
            val session by model.session.collectAsStateWithLifecycle()
            val activeAccount = (session as? Session.Ready)?.account
            val appearance = remember(activeAccount) { AppearancePreferences(this) }
            var filtersRevision by remember { mutableIntStateOf(0) }
            var transferPage by remember { mutableStateOf<TransferPage?>(null) }
            val dark = when (appearance.theme) {
                AppTheme.DARK, AppTheme.DIM -> true
                AppTheme.LIGHT -> false
                AppTheme.SYSTEM -> isSystemInDarkTheme()
            }
            val dim = appearance.theme == AppTheme.DIM
            val darkSurface = if (dim) Color(0xFF3B434C) else SurfaceColor
            val lightSurface = Color(0xFFE6EAE6)
            val primary = Color(if (dark) appearance.color.darkAccent else appearance.color.lightAccent)
            val categorySurface = lerp(if (dark) darkSurface else lightSurface, primary, if (dark) 0.17f else 0.18f)
            val categoryText = lerp(if (dark) Foreground else Color(0xFF18221E), primary, 0.32f)
            val colors = if (dark) darkColorScheme(
                primary = primary, onPrimary = Background,
                background = if (dim) Color(0xFF2A3037) else Background, surface = darkSurface,
                onBackground = Foreground, onSurface = Foreground,
                secondaryContainer = categorySurface, onSecondaryContainer = categoryText
            ) else lightColorScheme(
                primary = primary, onPrimary = Color.White,
                background = Color(0xFFF5F6F3), surface = lightSurface,
                onBackground = Color(0xFF18221E), onSurface = Color(0xFF18221E),
                secondaryContainer = categorySurface, onSecondaryContainer = categoryText
            )
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                    navigationBarStyle = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                )
            }
            val density = LocalDensity.current
            val typography = remember(appearance.font) { interfaceTypography(appearance.font) }
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density.density * appearance.size.scale,
                    density.fontScale * appearance.textSize.scale / appearance.size.scale
                ),
                LocalUiLanguage provides appearance.language,
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (appearance.language == UiLanguage.AR) androidx.compose.ui.unit.LayoutDirection.Rtl
                    else androidx.compose.ui.unit.LayoutDirection.Ltr,
                LocalTransfer provides { transferPage = it }
            ) {
                MaterialTheme(colorScheme = colors, typography = typography) {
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
                                is Session.Loading -> Box(
                                    Modifier.fillMaxSize().background(Background), contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Image(painterResource(R.drawable.tv_banner), "KYK TV",
                                            Modifier.width(240.dp).aspectRatio(16f / 9f))
                                        CircularProgressIndicator(Modifier.size(24.dp), color = Color(0xFFA7C7BD))
                                    }
                                }
                                is Session.Login -> LoginScreen(tv, current, login = model::login)
                                is Session.RestoreFailed -> RestoreScreen(tv, current, model::restore, model::signOut)
                                is Session.Ready -> LibraryScreen(tv, window, current, appearance, model::editProvider, model::signOut, filtersRevision)
                                is Session.ProviderEdit -> LoginScreen(
                                    tv, Session.Login(current.message, current.busy), current.previous.account,
                                    model::cancelProviderEdit, model::saveProvider
                                )
                            }
                            transferPage?.let { page ->
                                PairingDialog(page, tv, activeAccount, { transferPage = null }) { mode, data ->
                                    if (mode == PairingMode.FILTERS_OFFER) {
                                        activeAccount?.let { LibraryPreferences(this, it).importChannelFilters(data) }
                                        filtersRevision++
                                    } else model.applyPairing(mode, data)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun interfaceTypography(font: InterfaceFont): Typography {
    val defaults = Typography()
    val name = font.family ?: return defaults
    val family = FontFamily(Typeface(android.graphics.Typeface.create(name, android.graphics.Typeface.NORMAL)))
    return defaults.copy(
        displayLarge = defaults.displayLarge.copy(fontFamily = family),
        displayMedium = defaults.displayMedium.copy(fontFamily = family),
        displaySmall = defaults.displaySmall.copy(fontFamily = family),
        headlineLarge = defaults.headlineLarge.copy(fontFamily = family),
        headlineMedium = defaults.headlineMedium.copy(fontFamily = family),
        headlineSmall = defaults.headlineSmall.copy(fontFamily = family),
        titleLarge = defaults.titleLarge.copy(fontFamily = family),
        titleMedium = defaults.titleMedium.copy(fontFamily = family),
        titleSmall = defaults.titleSmall.copy(fontFamily = family),
        bodyLarge = defaults.bodyLarge.copy(fontFamily = family),
        bodyMedium = defaults.bodyMedium.copy(fontFamily = family),
        bodySmall = defaults.bodySmall.copy(fontFamily = family),
        labelLarge = defaults.labelLarge.copy(fontFamily = family),
        labelMedium = defaults.labelMedium.copy(fontFamily = family),
        labelSmall = defaults.labelSmall.copy(fontFamily = family)
    )
}

internal val LocalThinCatalogButtons = staticCompositionLocalOf { false }

internal val LocalSettingsAlignment = staticCompositionLocalOf { false }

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
        val alignment = if (LocalSettingsAlignment.current) Modifier.fillMaxWidth() else Modifier
        if (tv) TvText(ui(label), alignment, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text(label, alignment, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SettingsAction(tv: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    HeaderIcon(tv, Icons.Default.Settings, "Impostazioni", onClick, modifier)
}

@Composable
internal fun SearchAction(tv: Boolean, onClick: () -> Unit) {
    HeaderIcon(tv, Icons.Default.Search, "Cerca", onClick)
}

@Composable
private fun HeaderIcon(tv: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CompactAction(tv, onClick, modifier, true, false, false, icon = true) {
        Icon(
            icon, contentDescription = ui(label), modifier = Modifier.size(19.dp),
            tint = if (tv) TvContentColor.current else LocalContentColor.current
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun CompactAction(
    tv: Boolean, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, selected: Boolean,
    category: Boolean, icon: Boolean = false, onLongClick: (() -> Unit)? = null, thin: Boolean = false, content: @Composable () -> Unit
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
    val padding = PaddingValues(horizontal = if (icon) 10.dp else 13.dp, vertical = if (thin || LocalThinCatalogButtons.current) 0.dp else 6.dp)
    if (tv) {
        var focused by remember { mutableStateOf(false) }
        TvButton(onClick = onClick, onLongClick = onLongClick, modifier = modifier.onFocusChanged { focused = it.isFocused }, enabled = enabled,
            shape = TvButtonDefaults.shape(shape), contentPadding = padding,
            scale = TvButtonDefaults.scale(focusedScale = 1f),
            colors = TvButtonDefaults.colors(
                containerColor = container, contentColor = foreground,
                focusedContainerColor = Color(0xFF81D4FA),
                focusedContentColor = Color(0xFF10243A)
            )) {
            if (focused) {
                androidx.tv.material3.ProvideTextStyle(androidx.tv.material3.LocalTextStyle.current.copy(fontWeight = FontWeight.Bold)) {
                    ProvideTextStyle(LocalTextStyle.current.copy(fontWeight = FontWeight.Bold), content)
                }
            } else content()
        }
    } else if (onLongClick != null) {
        Surface(modifier, shape = shape, color = container, contentColor = foreground) {
            Box(
                Modifier.combinedClickable(enabled = enabled, role = Role.Button,
                    onClick = onClick, onLongClick = onLongClick).padding(padding),
                contentAlignment = Alignment.Center
            ) { content() }
        }
    } else {
        Button(onClick = onClick, modifier = modifier, enabled = enabled, shape = shape, contentPadding = padding,
            colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = foreground)) {
            content()
        }
    }
}

internal fun focusColor(accent: Color): Color {
    var color = lerp(accent, Color.Black, 0.45f)
    while (color.luminance() > 0.18f) color = lerp(color, Color.Black, 0.15f)
    return color
}

@Composable
private fun LoginScreen(
    tv: Boolean, session: Session.Login, existing: Account? = null, cancel: (() -> Unit)? = null,
    login: (String, String, String) -> Unit
) {
    val transfer = LocalTransfer.current
    var server by remember { mutableStateOf(existing?.server?.toString().orEmpty()) }
    var username by remember { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    val initialFocus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("KYK TV", style = MaterialTheme.typography.displaySmall)
            Text(if (existing == null) "Accedi al tuo account Xtream" else "Modifica provider Xtream",
                style = MaterialTheme.typography.titleMedium)
            RemoteTextField(tv,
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
            RemoteTextField(tv,
                username, { username = it }, Modifier.fillMaxWidth(),
                enabled = !session.busy, singleLine = true, label = { Text("Nome utente") }
            )
            RemoteTextField(tv,
                password, { password = it }, Modifier.fillMaxWidth(),
                enabled = !session.busy, singleLine = true, label = { Text("Password") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
            )
            session.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Action(if (session.busy) "Verifica in corso…" else if (existing != null) "Verifica e salva" else "Accedi", tv,
                { login(server, username, password) }, enabled = !session.busy, selected = true)
            if (cancel != null) Action("Annulla", tv, cancel, enabled = !session.busy)
            if (existing == null && !session.busy) {
                Action("Scansiona QR delle impostazioni", tv, { transfer(TransferPage.SCAN_SETTINGS) })
                Action("Ricevi impostazioni via QR", tv, { transfer(TransferPage.RECEIVE_SETTINGS) })
                Action("Ricevi provider via QR", tv, { transfer(TransferPage.RECEIVE_PROVIDER) })
                if (!tv) Action("Collega tramite QR", false, { transfer(TransferPage.SEND) })
            }
        }
    }
    LaunchedEffect(tv) { if (tv) initialFocus.requestFocus() }
    if (cancel != null) BackHandler { if (!session.busy) cancel() }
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
