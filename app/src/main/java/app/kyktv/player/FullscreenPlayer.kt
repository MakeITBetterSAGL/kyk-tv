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
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
import okhttp3.OkHttpClient
import java.io.IOException

internal data class StreamVariant(val id: Long, val quality: ChannelQuality)

internal data class Playback(
    val title: String, val directory: String, val id: Long, val extension: String? = null,
    val variants: List<StreamVariant> = emptyList(), val preference: ChannelQuality = ChannelQuality.AUTO
) {
    val live: Boolean get() = directory == "live"
}

@OptIn(UnstableApi::class)
@Composable
internal fun FullscreenPlayer(account: Account, playback: Playback, tv: Boolean, window: Window, close: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val bandwidth = remember(context) { DefaultBandwidthMeter.getSingletonInstance(context) }
    val qualities = remember(playback) { playback.variants.map { it.quality } }
    var variantIndex by remember(playback) {
        mutableIntStateOf(if (qualities.isEmpty()) -1 else preferredVariant(qualities, playback.preference, bandwidth.bitrateEstimate))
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
        ExoPlayer.Builder(context)
            .setBandwidthMeter(bandwidth)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(client)))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }
    var failure by remember { mutableStateOf(false) }
    var transportStream by remember { mutableStateOf(false) }
    var resumePlayback by remember { mutableStateOf(true) }
    var controllerVisible by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<PlayerView?>(null) }
    val retryFocus = remember { FocusRequester() }

    fun prepare() {
        failure = false
        val extension = if (playback.live) {
            if (transportStream) "ts" else "m3u8"
        } else playback.extension
        val media = MediaItem.Builder()
            .setUri(account.streamUrl(playback.directory, playback.variants.getOrNull(variantIndex)?.id ?: playback.id, extension).toString())
        if (playback.live) {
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
            if (playback.preference == ChannelQuality.AUTO && qualities.isNotEmpty() && bytes > 0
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
    LaunchedEffect(account, playback, transportStream, variantIndex) { prepare() }
    LaunchedEffect(tv, failure, view) {
        if (tv && failure) retryFocus.requestFocus()
        else if (tv) view?.requestFocus()
    }

    Box(Modifier.fillMaxSize().background(Color.Black).keepScreenOnWhilePlaying(player)) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    this.player = player
                    isFocusable = tv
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
                    Modifier.background(Color.Black.copy(alpha = 0.75f)).padding(8.dp),
                    color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (failure) {
            Column(
                Modifier.align(Alignment.Center).background(MaterialTheme.colorScheme.surface).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Impossibile riprodurre questo contenuto.")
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
