package app.kyktv.player

import android.view.View
import android.view.Window
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.PlayerView
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.common.VideoSize
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import java.io.IOException

internal data class StreamVariant(val id: Long, val quality: ChannelQuality)

internal data class Playback(
    val title: String, val directory: String, val id: Long, val extension: String? = null,
    val variants: List<StreamVariant> = emptyList(), val preference: ChannelQuality = ChannelQuality.AUTO,
    val preferListedStream: Boolean = false
) {
    val live: Boolean get() = directory == "live"
}

@OptIn(UnstableApi::class)
@Composable
internal fun FullscreenPlayer(
    account: Account, playback: Playback, tv: Boolean, window: Window,
    loadProgram: (suspend () -> String?)? = null, openGuide: (() -> Unit)? = null,
    zap: ((Int) -> Unit)? = null, showSubtitles: Boolean = true, close: () -> Unit
) {
    val context = LocalContext.current
    val language = LocalUiLanguage.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val bandwidth = remember(context) { DefaultBandwidthMeter.getSingletonInstance(context) }
    val receivedBytes = remember { AtomicLong() }
    var speed by remember { mutableLongStateOf(0L) }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var programTitle by remember { mutableStateOf<String?>(null) }
    val qualities = remember(playback) { playback.variants.map { it.quality } }
    var automatic by remember(playback) { mutableStateOf(playback.preference == ChannelQuality.AUTO && !playback.preferListedStream) }
    var qualityChanged by remember(playback) { mutableStateOf(false) }
    var qualityMenu by remember { mutableStateOf(false) }
    var subtitleMenu by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var variantIndex by remember(playback) {
        mutableIntStateOf(when {
            qualities.isEmpty() -> -1
            playback.preferListedStream -> playback.variants.indexOfFirst { it.id == playback.id }
            else -> preferredVariant(qualities, playback.preference, bandwidth.bitrateEstimate)
        })
    }
    val player = remember(context, account) {
        // Media3 exceptions may include credential-bearing stream paths.
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
        val client = OkHttpClient.Builder()
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val request = chain.request()
                if (account.server.isHttps && !request.url.isHttps) {
                    throw IOException("Un account HTTPS richiede risorse video HTTPS.")
                }
                chain.proceed(request)
            }
            .build()
        val source = OkHttpDataSource.Factory(client)
        val measuredSource = DataSource.Factory {
            source.createDataSource().apply {
                addTransferListener(object : TransferListener {
                    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
                    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
                    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
                    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                        if (isNetwork) receivedBytes.addAndGet(bytesTransferred.toLong())
                    }
                })
            }
        }
        ExoPlayer.Builder(context)
            .setBandwidthMeter(bandwidth)
            .setMediaSourceFactory(DefaultMediaSourceFactory(measuredSource))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }
    var failure by remember { mutableStateOf(false) }
    var transportStream by remember { mutableStateOf(false) }
    var resumePlayback by remember { mutableStateOf(true) }
    var controllerVisible by remember { mutableStateOf(false) }
    LaunchedEffect(controllerVisible) {
        if (!controllerVisible) return@LaunchedEffect
        var previous = receivedBytes.get()
        var time = SystemClock.elapsedRealtime()
        speed = 0
        while (true) {
            delay(1000)
            val current = receivedBytes.get()
            val now = SystemClock.elapsedRealtime()
            speed = (current - previous) / (now - time).coerceAtLeast(1)
            previous = current
            time = now
        }
    }
    LaunchedEffect(controllerVisible, playback.id) {
        if (controllerVisible && loadProgram != null) {
            try {
                programTitle = loadProgram()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                programTitle = null
            }
        }
    }
    var view by remember { mutableStateOf<PlayerView?>(null) }
    val retryFocus = remember { FocusRequester() }

    fun prepare() {
        failure = false
        val extension = if (playback.live) {
            if (transportStream) "ts" else "m3u8"
        } else playback.extension
        val media = MediaItem.Builder()
            .setUri(account.streamUrl(playback.directory, playback.variants.getOrNull(variantIndex)?.id ?: playback.id, extension).toString())
        if (playback.live && !qualityChanged) {
            val height = when (playback.preference) {
                ChannelQuality.SD -> 576
                ChannelQuality.HD -> 720
                ChannelQuality.FULL_HD -> 1080
                ChannelQuality.UHD -> 2160
                ChannelQuality.AUTO -> Int.MAX_VALUE
            }
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setMaxVideoSize(Int.MAX_VALUE, height).build()
        }
        if (extension.equals("m3u8", ignoreCase = true)) media.setMimeType(MimeTypes.APPLICATION_M3U8)
        player.setMediaItem(media.build())
        player.prepare()
        player.playWhenReady = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    DisposableEffect(player, playback, bandwidth) {
        var lastSwitch = SystemClock.elapsedRealtime()
        var pendingIndex = -1
        var samples = 0
        val listener = BandwidthMeter.EventListener { _, bytes, estimate ->
            if (automatic && qualities.isNotEmpty() && bytes > 0
                && player.playWhenReady && player.playbackState != Player.STATE_IDLE) {
                val candidate = preferredVariant(qualities, ChannelQuality.AUTO, estimate * 4 / 5)
                samples = if (pendingIndex == candidate) samples + 1 else 1
                pendingIndex = candidate
                val now = SystemClock.elapsedRealtime()
                if (candidate != variantIndex && samples >= 3 && now - lastSwitch >= 20_000L) {
                    variantIndex = candidate
                    lastSwitch = now
                    samples = 0
                }
            }
        }
        bandwidth.addEventListener(Handler(Looper.getMainLooper()), listener)
        onDispose { bandwidth.removeEventListener(listener) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
            override fun onTracksChanged(value: Tracks) { tracks = value }

            override fun onPlayerError(error: PlaybackException) {
                failure = true
            }
        }
        player.addListener(listener)
        onDispose {
            view?.player = null
            player.removeListener(listener)
            player.release()
        }
    }

    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumePlayback = player.playWhenReady
                    player.pause()
                }
                Lifecycle.Event.ON_START -> if (resumePlayback && !failure) player.play()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val previousBehavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = previousBehavior
        }
    }
    LaunchedEffect(player, showSubtitles) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !showSubtitles).build()
    }
    LaunchedEffect(account, playback, transportStream, variantIndex) { prepare() }
    LaunchedEffect(tv, failure, view) {
        if (tv && failure) retryFocus.requestFocus()
        else if (tv) view?.requestFocus()
    }

    val videoTracks = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) && group.getTrackFormat(it).height > 0 }
            .map { index -> Triple(group.getTrackFormat(index).height, group.mediaTrackGroup, index) }
    }.distinctBy { it.first }.sortedBy { it.first }
    val hasQuality = qualities.distinct().size > 1 || videoTracks.size > 1
    val canOpenQuality by rememberUpdatedState(hasQuality)
    val showGuide by rememberUpdatedState(openGuide)
    val zapChannel by rememberUpdatedState(zap)
    fun openQuality() { if (hasQuality) qualityMenu = true }
    Box(Modifier.fillMaxSize().background(Color.Black).keepScreenOnWhilePlaying(player).onPreviewKeyEvent {
        val event = it.nativeKeyEvent
        if (hasQuality && event.keyCode == android.view.KeyEvent.KEYCODE_MENU) {
            if (event.action == android.view.KeyEvent.ACTION_UP) openQuality()
            true
        } else false
    }) {
        AndroidView(
            factory = { viewContext ->
                val configuration = android.content.res.Configuration(viewContext.resources.configuration)
                configuration.setLocale(java.util.Locale.forLanguageTag(language.tag))
                object : PlayerView(viewContext.createConfigurationContext(configuration)) {
                    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                        val direction = when (event.keyCode) {
                            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -1
                            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                            else -> 0
                        }
                        if (direction != 0 && zapChannel != null && !isControllerFullyVisible) {
                            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) zapChannel?.invoke(direction)
                            return true
                        }
                        if (showGuide != null && event.keyCode == android.view.KeyEvent.KEYCODE_GUIDE) {
                            if (event.action == android.view.KeyEvent.ACTION_UP) showGuide?.invoke()
                            return true
                        }
                        if (canOpenQuality && event.keyCode == android.view.KeyEvent.KEYCODE_MENU) {
                            if (event.action == android.view.KeyEvent.ACTION_UP) qualityMenu = true
                            return true
                        }
                        return super.dispatchKeyEvent(event)
                    }
                }.apply {
                    this.player = player
                    isFocusable = tv
                    controllerAutoShow = !playback.live
                    controllerShowTimeoutMs = 4_000
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
                        controllerVisible = it == View.VISIBLE
                    })
                    view = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = {
                it.isFocusable = tv && !failure
                it.useController = !failure
            }
        )
        if (controllerVisible && !failure) {
            Row(
                Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = if (tv) 36.dp else 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!tv) Action("Indietro", false, close)
                val qualityLabel = qualities.getOrNull(variantIndex)?.label
                Text(listOfNotNull(playback.title, qualityLabel).joinToString(" · "),
                    Modifier.weight(1f).background(Color.Black.copy(alpha = 0.75f)).padding(8.dp),
                    color = Color.White, style = MaterialTheme.typography.titleMedium)
                if (tracks.containsType(C.TRACK_TYPE_TEXT)) Action("Sottotitoli", tv, { subtitleMenu = true })
                if (hasQuality) Action("Risoluzione", tv, { openQuality() })
                if (openGuide != null) Action("Guida TV", tv, openGuide)
                val pixels = if (videoSize.width > 0 && videoSize.height > 0)
                    "${videoSize.width} × ${videoSize.height} px" else "— px"
                Text("$pixels · $speed KB/s", Modifier.background(Color.Black.copy(alpha = 0.75f)).padding(8.dp),
                    color = Color.White)
            }
            programTitle?.let { title ->
                Text(title, Modifier.align(Alignment.BottomStart).safeDrawingPadding()
                    .padding(start = 20.dp, bottom = 100.dp)
                    .background(Color.Black.copy(alpha = 0.75f)).padding(8.dp), color = Color.White)
            }
        }
        if (failure) {
            Column(
                Modifier.align(Alignment.Center).background(MaterialTheme.colorScheme.surface).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(if (playback.live) "Impossibile riprodurre questo canale." else "Impossibile riprodurre questo contenuto.")
                Action("Riprova", tv, { prepare() }, Modifier.focusRequester(retryFocus), selected = true)
                if (playback.live) {
                    Action(if (transportStream) "Usa HLS" else "Usa MPEG-TS", tv, {
                        transportStream = !transportStream
                    })
                }
                Action("Indietro", tv, close)
            }
        }
    }
    if (subtitleMenu) {
        val focus = remember { FocusRequester() }
        fun select(override: TrackSelectionOverride?, disabled: Boolean) {
            val parameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, disabled)
            override?.let { parameters.setOverrideForType(it) }
            player.trackSelectionParameters = parameters.build()
            subtitleMenu = false
        }
        AlertDialog(
            onDismissRequest = { subtitleMenu = false },
            title = { Text("Sottotitoli") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Action("Disattiva", tv, { select(null, true) }, Modifier.fillMaxWidth().focusRequester(focus),
                        selected = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes)
                    Action("Automatica", tv, { select(null, false) }, Modifier.fillMaxWidth())
                    tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { group ->
                        for (index in 0 until group.length) {
                            if (!group.isTrackSupported(index)) continue
                            val format = group.getTrackFormat(index)
                            val label = format.label ?: format.language?.let {
                                java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale.forLanguageTag(language.tag))
                            } ?: "Sottotitoli ${index + 1}"
                            Action(label, tv, { select(TrackSelectionOverride(group.mediaTrackGroup, index), false) },
                                Modifier.fillMaxWidth(), selected = group.isTrackSelected(index))
                        }
                    }
                }
                LaunchedEffect(tv) { if (tv) focus.requestFocus() }
            },
            confirmButton = { Action("Chiudi", tv, { subtitleMenu = false }) }
        )
    }
    if (qualityMenu) {
        val focus = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { qualityMenu = false },
            title = { Text("Risoluzione") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Action("Automatica", tv, {
                        qualityChanged = true
                        automatic = true
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE).build()
                        if (qualities.isNotEmpty()) variantIndex = preferredVariant(qualities, ChannelQuality.AUTO, bandwidth.bitrateEstimate)
                        qualityMenu = false
                    }, Modifier.fillMaxWidth().focusRequester(focus), selected = automatic)
                    playback.variants.withIndex().distinctBy { it.value.quality }.sortedBy { it.value.quality }.forEach { (index, stream) ->
                        Action(stream.quality.label, tv, {
                            qualityChanged = true
                            automatic = false
                            variantIndex = index
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE).build()
                            qualityMenu = false
                        }, Modifier.fillMaxWidth(), selected = !automatic && variantIndex == index)
                    }
                    if (videoTracks.size > 1) videoTracks.forEach { (height, group, index) ->
                        Action("${height}p", tv, {
                            qualityChanged = true
                            automatic = false
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                                .setOverrideForType(TrackSelectionOverride(group, index)).build()
                            qualityMenu = false
                        }, Modifier.fillMaxWidth())
                    }
                }
                LaunchedEffect(tv) { if (tv) focus.requestFocus() }
            },
            confirmButton = { Action("Chiudi", tv, { qualityMenu = false }) }
        )
    }
}

@Composable
private fun Modifier.keepScreenOnWhilePlaying(player: Player): Modifier {
    val windowView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(player, windowView) {
        val initial = windowView.keepScreenOn
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                windowView.keepScreenOn = initial || isPlaying
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            windowView.keepScreenOn = initial
        }
    }
    return this
}
