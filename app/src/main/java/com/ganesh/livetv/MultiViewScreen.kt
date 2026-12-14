@file:OptIn(markerClass = [UnstableApi::class])
@file:SuppressLint("UnsafeOptInUsageError")
package com.ganesh.livetv
import android.annotation.SuppressLint
import androidx.media3.common.util.UnstableApi

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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

    val players = remember {
        List(4) { buildMiniPlayer(context) }
    }
    DisposableEffect(players) {
        onDispose { players.forEach { runCatching { it.release() } } }
    }
    // Pause all four decoders when the app leaves the foreground so
    // multi-view cannot drain battery/bandwidth in the background.
    DisposableEffect(players) {
        val activity = context as? androidx.activity.ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP ->
                    players.forEach { runCatching { it.pause() } }
                androidx.lifecycle.Lifecycle.Event.ON_START ->
                    players.forEach { runCatching { it.play() } }
                else -> {}
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    fun loadTile(k: Int, chIdx: Int) {
        val ch = channels.getOrNull(chIdx) ?: return
        val p = players[k]
        p.setMediaItem(androidx.media3.common.MediaItem.fromUri(ch.url))
        p.volume = if (soundTile == k) 1f else 0f
        p.prepare()
        p.playWhenReady = true
    }

    LaunchedEffect(channels) {
        tileChannelIdx.forEachIndexed { k, idx -> if (channels.isNotEmpty()) loadTile(k, idx.coerceIn(0, channels.lastIndex)) }
    }

    fun cycleTile(dir: Int) {
        if (channels.isEmpty()) return
        val k = focusedTile
        val cur = tileChannelIdx.getOrNull(k) ?: 0
        val next = (cur + dir).mod(channels.size)
        tileChannelIdx = tileChannelIdx.toMutableList().apply { this[k] = next }
        loadTile(k, next)
    }

    fun toggleSound() {
        val k = focusedTile
        soundTile = if (soundTile == k) -1 else k
        players.forEachIndexed { i, p -> p.volume = if (i == soundTile) 1f else 0f }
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
                            Key.ChannelUp -> { cycleTile(-1); true }
                            Key.ChannelDown -> { cycleTile(1); true }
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
                        "Arrows move between tiles · CH+ / CH- changes channel · OK toggles sound",
                        color = TextMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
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
                                    // clickable() is the focusable node; no extra .focusable() (swallows Centre).
                                    .clickable { toggleSound() },
                            ) {
                                if (ch != null) {
                                    AndroidView(
                                        factory = { ctx ->
                                            PlayerView(ctx).apply {
                                                player = players[k]
                                                useController = false
                                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                            }
                                        },
                                        update = { view -> view.player = players[k] },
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

private fun buildMiniPlayer(context: Context): ExoPlayer {
    val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(12_000)
        .setAllowCrossProtocolRedirects(true)
    val dsFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)
    return ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
        .setTrackSelector(
            DefaultTrackSelector(context).apply {
                setParameters(
                    buildUponParameters().setMaxVideoSize(854, 480).build(),
                )
            },
        )
        .build()
        .apply { volume = 0f }
}
