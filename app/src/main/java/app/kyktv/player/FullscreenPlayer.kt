package app.kyktv.player

import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.media3.exoplayer.DefaultLoadControl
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
    val preferListedStream: Boolean = false,
    val seriesId: Long? = null, val startPosition: Long = 0L,
    val seriesTitle: String? = null, val seriesCategory: String? = null, val offlineUri: String? = null
) {
    val live: Boolean get() = directory == "live"
}

@OptIn(UnstableApi::class)
@Composable
internal fun FullscreenPlayer(
    account: Account, playback: Playback, tv: Boolean, window: Window,
    loadProgram: (suspend () -> String?)? = null, openGuide: (() -> Unit)? = null,
    zap: ((Int) -> Unit)? = null, showSubtitles: Boolean = true, bufferProfile: LiveBufferProfile = LiveBufferProfile.BALANCED, savePosition: ((Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val language = LocalUiLanguage.current
    val remoteMode by rememberUpdatedState(tv)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val bandwidth = remember(context) { DefaultBandwidthMeter.getSingletonInstance(context) }
    val receivedBytes = remember { AtomicLong() }
    val firstNetworkByteAt = remember { AtomicLong() }
    var startupAt by remember { mutableLongStateOf(0L) }
    var networkDelayMs by remember { mutableStateOf<Long?>(null) }
    var firstFrameMs by remember { mutableStateOf<Long?>(null) }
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
    val player = remember(context, account, playback.live, bufferProfile) {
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
                        if (isNetwork && bytesTransferred > 0) {
                            receivedBytes.addAndGet(bytesTransferred.toLong())
                            if (firstNetworkByteAt.get() == 0L) firstNetworkByteAt.compareAndSet(0L, SystemClock.elapsedRealtime())
                        }
                    }
                })
            }
        }
        ExoPlayer.Builder(context)
            .apply {
                if (playback.live && bufferProfile != LiveBufferProfile.BALANCED) {
                    setLoadControl(DefaultLoadControl.Builder()
                        .setBufferDurationsMs(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                            DefaultLoadControl.DEFAULT_MAX_BUFFER_MS, bufferProfile.startMs, bufferProfile.rebufferMs)
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .build())
                }
            }
            .setBandwidthMeter(bandwidth)
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, measuredSource)))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }
    var failure by remember { mutableStateOf(false) }
    var transportStream by remember { mutableStateOf(false) }
    var resumePlayback by remember { mutableStateOf(true) }
    var controllerVisible by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    val persistPosition by rememberUpdatedState(savePosition)
    val remoteFocus = remember { FocusRequester() }
    val controlsFocus = remember { FocusRequester() }
    fun saveProgress() {
        if (started) persistPosition?.invoke(if (player.playbackState == Player.STATE_ENDED) SeriesProgress.COMPLETED_POSITION else player.currentPosition)
    }
    LaunchedEffect(player) {
        if (savePosition != null) while (true) {
            delay(5_000)
            if (player.isPlaying) saveProgress()
        }
    }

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
    BackHandler(controllerVisible && !failure && !subtitleMenu && !qualityMenu) {
        if (tv) controllerVisible = false else view?.hideController()
    }
    val retryFocus = remember { FocusRequester() }

    fun prepare() {
        failure = false
        val extension = if (playback.live) {
            if (transportStream) "ts" else "m3u8"
        } else playback.extension
        val media = MediaItem.Builder()
            .setUri(playback.offlineUri?.let(android.net.Uri::parse) ?: MediaDownloads.localUri(context, account, playback)
                ?: android.net.Uri.parse(account.streamUrl(playback.directory,
                    playback.variants.getOrNull(variantIndex)?.id ?: playback.id, extension).toString()))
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
        val position = if (playback.live) 0L else if (started) player.currentPosition else playback.startPosition
        player.setMediaItem(media.build(), position)
        firstNetworkByteAt.set(0L)
        networkDelayMs = null
        firstFrameMs = null
        startupAt = SystemClock.elapsedRealtime()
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
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) started = true else saveProgress()
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) saveProgress() }
            override fun onRenderedFirstFrame() {
                if (!playback.live || startupAt == 0L || firstFrameMs != null) return
                firstFrameMs = SystemClock.elapsedRealtime() - startupAt
                networkDelayMs = firstNetworkByteAt.get().takeIf { it >= startupAt }?.minus(startupAt)
            }

            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
            override fun onTracksChanged(value: Tracks) { tracks = value }

            override fun onPlayerError(error: PlaybackException) {
                failure = true
            }
        }
        player.addListener(listener)
        onDispose {
            saveProgress()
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
    LaunchedEffect(tv, failure, controllerVisible, qualityMenu, subtitleMenu) {
        if (!tv || qualityMenu || subtitleMenu) return@LaunchedEffect
        withFrameNanos {}
        when {
            failure -> retryFocus.requestFocus()
            controllerVisible -> controlsFocus.requestFocus()
            else -> remoteFocus.requestFocus()
        }
    }

    val videoTracks = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) && group.getTrackFormat(it).height > 0 }
            .map { index -> Triple(group.getTrackFormat(index).height, group.mediaTrackGroup, index) }
    }.distinctBy { it.first }.sortedBy { it.first }
    val hasQuality = qualities.distinct().size > 1 || videoTracks.size > 1
    val showGuide by rememberUpdatedState(openGuide)
    val zapChannel by rememberUpdatedState(zap)
    fun openQuality() { if (hasQuality) qualityMenu = true }
    fun togglePlayback() {
        if (player.isPlaying || player.playWhenReady) player.pause() else player.play()
    }
    Box(Modifier.fillMaxSize().background(Color.Black).keepScreenOnWhilePlaying(player).onPreviewKeyEvent {
        val event = it.nativeKeyEvent
        val action: (() -> Unit)? = when (event.keyCode) {
            KeyEvent.KEYCODE_MENU -> if (hasQuality) ::openQuality else null
            KeyEvent.KEYCODE_GUIDE -> showGuide
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> ::togglePlayback
            KeyEvent.KEYCODE_MEDIA_PLAY -> player::play
            KeyEvent.KEYCODE_MEDIA_PAUSE -> player::pause
            KeyEvent.KEYCODE_MEDIA_REWIND -> { { player.seekBack() } }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { { player.seekForward() } }
            else -> null
        }
        if (!tv || failure || action == null) false
        else {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) action()
            true
        }
    }) {
        AndroidView(
            factory = { viewContext ->
                val configuration = android.content.res.Configuration(viewContext.resources.configuration)
                configuration.setLocale(java.util.Locale.forLanguageTag(language.tag))
                PlayerView(viewContext.createConfigurationContext(configuration)).apply {
                    this.player = player
                    isFocusable = false
                    controllerAutoShow = !playback.live
                    controllerShowTimeoutMs = 4_000
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
                        if (!remoteMode) controllerVisible = it == View.VISIBLE
                    })
                    view = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = {
                it.useController = !tv && !failure
            }
        )
        if (tv && !controllerVisible && !failure) {
            Box(Modifier.fillMaxSize().focusRequester(remoteFocus).onPreviewKeyEvent { key ->
                val event = key.nativeKeyEvent
                val step = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> -1
                    KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                    else -> 0
                }
                val navigation = event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.keyCode in listOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A)
                if (navigation && event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    if (step != 0 && zapChannel != null) zapChannel?.invoke(step)
                    else controllerVisible = true
                }
                navigation
            }.focusable().pointerInput(Unit) { detectTapGestures { controllerVisible = true } })
        }
        if (controllerVisible && !failure) {
            Row(
                Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = if (tv) 36.dp else 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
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
            if (tv) {
                Column(
                    Modifier.align(Alignment.BottomCenter).safeDrawingPadding()
                        .fillMaxWidth().background(Color.Black.copy(alpha = 0.8f)).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!playback.live) TvSeekBar(player)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!playback.live) Action("−10 s", true, { player.seekBack() })
                        Action(if (playing) "Pausa" else "Riproduci", true, ::togglePlayback, Modifier.focusRequester(controlsFocus))
                        if (!playback.live) Action("+10 s", true, { player.seekForward() })
                        Action("Nascondi comandi", true, { controllerVisible = false })
                    }
                }
            }
            if (playback.live) Column(
                Modifier.align(Alignment.CenterEnd).safeDrawingPadding().background(Color.Black.copy(alpha = 0.75f)).padding(8.dp),
                horizontalAlignment = Alignment.End
            ) {
                val protocol = if (transportStream) "MPEG-TS" else "HLS"
                val frame = firstFrameMs?.let { "${ui("Primo fotogramma")} $it ms" } ?: ui("Avvio in corso…")
                val network = networkDelayMs?.let { "${ui("Primi dati")} $it ms" }
                Text(listOfNotNull(protocol, network, frame).joinToString(" · "), color = Color.White)
                Action(if (transportStream) "Usa HLS" else "Usa MPEG-TS", tv, { transportStream = !transportStream })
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
private fun TvSeekBar(player: Player) {
    var duration by remember(player) { mutableLongStateOf(0L) }
    var position by remember(player) { mutableLongStateOf(0L) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        while (true) {
            duration = player.duration.takeIf { player.isCurrentMediaItemSeekable && it > 0 } ?: 0L
            position = player.currentPosition.coerceIn(0L, duration)
            delay(350)
        }
    }
    if (duration <= 0L) return
    fun seek(target: Long) {
        position = target.coerceIn(0L, duration)
        player.seekTo(position)
    }
    val color = if (focused) focusColor(MaterialTheme.colorScheme.primary) else MaterialTheme.colorScheme.primary
    Slider(
        value = (position.toDouble() / duration).toFloat(),
        onValueChange = { seek((it * duration).toLong()) },
        colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = color, activeTrackColor = color),
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }.onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            val offset = when (key.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> -10_000L
                KeyEvent.KEYCODE_DPAD_RIGHT -> 10_000L
                else -> 0L
            }
            if (offset != 0L && key.action == KeyEvent.ACTION_DOWN) seek(position + offset)
            offset != 0L
        }
    )
    Text("${playbackTime(position)} / ${playbackTime(duration)}", color = Color.White)
}

private fun playbackTime(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
        else "%d:%02d".format(seconds / 60, seconds % 60)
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
