@file:OptIn(markerClass = [UnstableApi::class])
@file:SuppressLint("UnsafeOptInUsageError")
package com.ganesh.livetv
import android.annotation.SuppressLint
import androidx.media3.common.util.UnstableApi

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/**
 * 2x2 multi-view: four small muted live tiles. D-pad focus a tile, Left/Right
 * changes that tile's channel, Centre toggles its sound, long-press (or the
 * fullscreen button in the header) opens the focused tile full-screen.
 * Tiles decode at low resolution to stay light on weak TV hardware.
 */
@Composable
fun MultiViewScreen(
    channels: List<Channel>,
    favorites: Set<String>,
    onPlay: (Channel) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    BackHandler { onBack() }

    val startChannels = remember(channels, favorites) {
        val picked = (channels.filter { it.id in favorites } + channels).distinctBy { it.id }
        List(4) { i -> picked.getOrNull(i) ?: channels.firstOrNull() }
    }
    var tileChannelIdx by remember {
        mutableStateOf(startChannels.map { ch -> channels.indexOfFirst { it.id == ch?.id } })
    }
    var focusedTile by remember { mutableIntStateOf(0) }
    var soundTile by remember { mutableIntStateOf(-1) }
    val tileFocusRequesters = remember { List(4) { FocusRequester() } }
    var focusDone by remember { mutableStateOf(false) }

    val tileErrors = remember { mutableStateListOf<String?>(null, null, null, null) }
    // Snapshot list: loadTile replaces a tile's player when its channel
    // changes (per-channel HTTP headers live at the data-source level, so a
    // header-less reused player 403s on referrer/UA-protected channels).
    // Built once per tile WITH media prepared — previously four throwaway
    // players were built here and four fresh ones in a LaunchedEffect.
    val players = remember {
        mutableStateListOf<TilePlayer>().apply {
            repeat(4) { i ->
                val ch = startChannels.getOrNull(i)
                val tp = buildMiniPlayer(context, ch, audioEnabled = false) { msg ->
                    if (tileErrors[i] != msg) tileErrors[i] = msg
                }
                if (ch != null) {
                    tp.player.setMediaItem(androidx.media3.common.MediaItem.fromUri(ch.url))
                    tp.player.prepare()
                    tp.player.playWhenReady = true
                }
                add(tp)
            }
        }
    }
    DisposableEffect(players) {
        onDispose { players.forEach { runCatching { it.player.release() } } }
    }
    // Pause all four decoders when the app leaves the foreground so
    // multi-view cannot drain battery/bandwidth in the background.
    DisposableEffect(players) {
        val activity = context as? androidx.activity.ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP ->
                    players.forEach { runCatching { it.player.pause() } }
                androidx.lifecycle.Lifecycle.Event.ON_START ->
                    players.forEach { runCatching { it.player.play() } }
                else -> {}
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    fun loadTile(k: Int, chIdx: Int) {
        val ch = channels.getOrNull(chIdx) ?: return
        val fresh = buildMiniPlayer(context, ch, audioEnabled = soundTile == k) { msg ->
            if (tileErrors[k] != msg) tileErrors[k] = msg
        }
        // Release the old player BEFORE preparing the new one: preparing
        // first briefly ran five decoders, which stalls/fails on TV SoCs
        // with only 1-2 hardware decoders.
        val old = players[k]
        players[k] = fresh
        if (old !== fresh) runCatching { old.player.release() }
        fresh.player.setMediaItem(androidx.media3.common.MediaItem.fromUri(ch.url))
        fresh.player.volume = if (soundTile == k) 1f else 0f
        fresh.player.prepare()
        fresh.player.playWhenReady = true
        if (tileErrors[k] != null) tileErrors[k] = null
    }

    // Debounced tile zaps (300ms settle, same pattern as the home preview):
    // rapid CH+ presses move the label immediately but rebuild once.
    var loadedTileIdx by remember {
        mutableStateOf(startChannels.map { ch -> channels.indexOfFirst { it.id == ch?.id } })
    }
    LaunchedEffect(tileChannelIdx) {
        kotlinx.coroutines.delay(300)
        tileChannelIdx.forEachIndexed { k, idx ->
            if (idx != loadedTileIdx.getOrNull(k) && channels.isNotEmpty()) {
                val coerced = idx.coerceIn(0, channels.lastIndex)
                loadTile(k, coerced)
                loadedTileIdx = loadedTileIdx.toMutableList().apply { this[k] = coerced }
            }
        }
    }

    fun cycleTile(k: Int, dir: Int) {
        if (channels.isEmpty()) return
        val cur = tileChannelIdx.getOrNull(k) ?: 0
        val next = (cur + dir).mod(channels.size)
        tileChannelIdx = tileChannelIdx.toMutableList().apply { this[k] = next }
    }

    fun toggleSound() {
        val k = focusedTile
        soundTile = if (soundTile == k) -1 else k
        players.forEachIndexed { i, tp ->
            tp.player.volume = if (i == soundTile) 1f else 0f
            // Muted tiles don't decode their audio track at all.
            runCatching {
                tp.selector.setParameters(
                    tp.selector.buildUponParameters()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, i != soundTile)
                        .build(),
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        repeat(20) {
            if (focusDone) return@LaunchedEffect
            try {
                tileFocusRequesters[0].requestFocus()
                focusDone = true
                return@LaunchedEffect
            } catch (_: Exception) {
                kotlinx.coroutines.delay(700)
            }
        }
    }

    GlassAmbientBackground(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .onKeyEvent { event ->
                    // Left/Right stay free for D-pad focus movement between
                    // tiles; CH+/- zaps the focused tile's channel instead.
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            // CH+ = next channel, CH- = previous (were inverted).
                            Key.ChannelUp -> { cycleTile(focusedTile, 1); true }
                            Key.ChannelDown -> { cycleTile(focusedTile, -1); true }
                            else -> false
                        }
                    } else {
                        false
                    }
                },
        ) {
            Spacer(Modifier.size(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassCircleButton(onClick = onBack, size = 48.dp) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Multi-view", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(
                        if (LocalConfiguration.current.screenWidthDp < 600) {
                            "CH± changes channel · tap = sound · long-press = open"
                        } else {
                            "Arrows move between tiles · CH+ / CH- changes channel · OK toggles sound · long-press opens"
                        },
                        color = TextMuted,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                GlassCircleButton(onClick = {
                    val idx = tileChannelIdx.getOrNull(focusedTile) ?: 0
                    channels.getOrNull(idx)?.let(onPlay)
                }, size = 48.dp) {
                    Icon(Icons.Filled.Fullscreen, contentDescription = "Open focused tile full screen", tint = Accent, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.size(14.dp))
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (row in 0..1) {
                    Row(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for (col in 0..1) {
                            val k = row * 2 + col
                            val chIdx = tileChannelIdx.getOrNull(k) ?: 0
                            val ch = channels.getOrNull(chIdx)
                            var focused by remember(k) { mutableStateOf(false) }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .onFocusChanged { state ->
                                        focused = state.isFocused
                                        if (state.isFocused) focusedTile = k
                                    }
                                    .then(if (focused) Modifier.border(3.dp, Accent, RoundedCornerShape(20.dp)) else Modifier)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color.Black)
                                    .focusRequester(tileFocusRequesters[k])
                                    // combinedClickable is the focusable node; no
                                    // extra .focusable() (swallows Centre). Tap =
                                    // sound, long-press = open this tile (the
                                    // touch workflow the KDoc always promised).
                                    .combinedClickable(
                                        onClick = { focusedTile = k; toggleSound() },
                                        onLongClick = { focusedTile = k; ch?.let(onPlay) },
                                    ),
                            ) {
                                if (ch != null) {
                                    AndroidView(
                                        factory = { ctx ->
                                            PlayerView(ctx).apply {
                                                player = players[k].player
                                                useController = false
                                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                            }
                                        },
                                        update = { view -> view.player = players[k].player },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Row(
                                        Modifier.align(Alignment.BottomStart).padding(10.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color.Black.copy(alpha = 0.6f))
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (soundTile == k) {
                                            Icon(Icons.Filled.VolumeUp, contentDescription = "Sound on", tint = Accent, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(
                                            "#${chIdx + 1} ${ch.name}",
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    // Dead-tile state instead of silent black:
                                    // per-tile error from the player listener.
                                    tileErrors.getOrNull(k)?.let { err ->
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    err,
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    ch.name,
                                                    color = Color.White.copy(alpha = 0.7f),
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    // Touch channel cycling (remote uses CH±):
                                    // prev/next for THIS tile, 48dp targets.
                                    Row(
                                        Modifier.align(Alignment.BottomEnd).padding(8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        IconButton(
                                            onClick = { focusedTile = k; cycleTile(k, -1) },
                                            modifier = Modifier.size(48.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.6f)),
                                        ) {
                                            Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous channel", tint = Color.White)
                                        }
                                        IconButton(
                                            onClick = { focusedTile = k; cycleTile(k, 1) },
                                            modifier = Modifier.size(48.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.6f)),
                                        ) {
                                            Icon(Icons.Filled.ChevronRight, contentDescription = "Next channel", tint = Color.White)
                                        }
                                    }

                                } else {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text("No channel", color = TextMuted, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private class TilePlayer(val player: ExoPlayer, val selector: DefaultTrackSelector)

/** Per-tile buffer ceiling: 4 tiles x 8 MiB worst case (was unbounded~50s each). */
private const val TILE_TARGET_BUFFER_BYTES = 8 * 1024 * 1024

private fun buildMiniPlayer(
    context: Context,
    channel: Channel?,
    audioEnabled: Boolean,
    onError: ((String?) -> Unit)? = null,
): TilePlayer {
    // Per-channel headers: many imported-playlist streams require the
    // entry's Referer/UA and 403 without them (the main holder already did
    // this; multi-view silently stayed black before).
    val headers = mutableMapOf<String, String>()
    channel?.referrer?.let { headers["Referer"] = it }
    val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(
            channel?.userAgent
                ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36",
        )
        .setDefaultRequestProperties(headers)
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(12_000)
        .setAllowCrossProtocolRedirects(true)
    val dsFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)
    val selector = DefaultTrackSelector(context).apply {
        setParameters(
            buildUponParameters()
                .setMaxVideoSize(854, 480)
                // Muted tiles skip audio decoding entirely (3 of 4 tiles).
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !audioEnabled)
                .build(),
        )
    }
    val player = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
        .setTrackSelector(selector)
        // Explicit light load control: Media3 defaults (50s buffers, no byte
        // ceiling) x4 tiles could reach 60-150 MB on the 2 GB TV box.
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setPrioritizeTimeOverSizeThresholds(true)
                .setBufferDurationsMs(
                    FAST_BUFFER_DURATIONS_MS[0], FAST_BUFFER_DURATIONS_MS[1],
                    FAST_BUFFER_DURATIONS_MS[2], FAST_BUFFER_DURATIONS_MS[3],
                )
                .setTargetBufferBytes(TILE_TARGET_BUFFER_BYTES)
                .build(),
        )
        .setBandwidthMeter(
            DefaultBandwidthMeter.Builder(context.applicationContext)
                .setInitialBitrateEstimate(800_000)
                .build(),
        )
        .build()
        .apply {
            volume = 0f
            if (onError != null) {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        onError("Couldn't load this channel")
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY) onError(null)
                    }
                })
            }
        }
    return TilePlayer(player, selector)
}
