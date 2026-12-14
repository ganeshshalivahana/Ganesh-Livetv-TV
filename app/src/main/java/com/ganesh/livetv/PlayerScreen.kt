package com.ganesh.livetv

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.LanczosResample
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private const val DEFAULT_STREAM_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

/**
 * HD-enhance chain: Lanczos upscale resampling (sharper than GPU bilinear
 * scaling) + mild contrast/brightness. Built-in effects only — no custom
 * shaders — and the player drops them automatically on any processing error.
 */
private fun enhanceEffects(): List<Effect> = listOf(
    LanczosResample.scaleToFit(2560, 1440),
    Contrast(1.15f),
    Brightness(0.02f),
)

@Composable
fun PlayerScreen(
    channel: Channel,
    queue: List<Channel>,
    isFavorite: Boolean,
    onToggleFavorite: (Channel) -> Unit,
    onChannelChange: (Channel) -> Unit,
    enhanceEnabled: Boolean,
    onEnhanceChange: (Boolean) -> Unit,
    epgProgrammes: List<Programme> = emptyList(),
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val view = LocalView.current

    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isFullscreen by remember { mutableStateOf(false) }
    var retryCount by remember { mutableIntStateOf(0) }
    var behindLiveRetries by remember { mutableIntStateOf(0) }
    var enhanceDropped by remember { mutableStateOf(false) }
    var tickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            tickMs = System.currentTimeMillis()
        }
    }
    val (nowProgramme, nextProgramme) = remember(channel.id, epgProgrammes, tickMs) {
        Epg.nowAndNext(epgProgrammes, tickMs)
    }
    val enhanceState by androidx.compose.runtime.rememberUpdatedState(enhanceEnabled)

    fun setFullscreen(value: Boolean) {
        isFullscreen = value
        val act = activity ?: return
        act.requestedOrientation = if (value) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val controller = WindowInsetsControllerCompat(act.window, view)
        if (value) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Keep the screen on while watching; restore everything on exit.
    DisposableEffect(Unit) {
        activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }

    BackHandler {
        if (isFullscreen) setFullscreen(false) else onBack()
    }

    // Auto-hide controls a few seconds after they appear (while playing cleanly).
    LaunchedEffect(controlsVisible, isPlaying, error) {
        if (controlsVisible && isPlaying && error == null) {
            delay(3_500)
            controlsVisible = false
        }
    }

    // Reset per-channel UI state when the channel (or a retry) changes.
    LaunchedEffect(channel.url, retryCount) {
        isBuffering = true
        error = null
        isPlaying = false
        controlsVisible = true
    }
    LaunchedEffect(channel.url) {
        behindLiveRetries = 0
        enhanceDropped = false
    }

    val player = remember(channel.url, channel.referrer, channel.userAgent, retryCount) {
        val headers = mutableMapOf<String, String>()
        channel.referrer?.let { headers["Referer"] = it }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(channel.userAgent ?: DEFAULT_STREAM_UA)
            .setDefaultRequestProperties(headers)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setTrackSelector(
                DefaultTrackSelector(context).apply {
                    // Always prefer the highest-quality track the source offers
                    // (up to 8K30 / 4K120) instead of capping at screen size.
                    setParameters(
                        buildUponParameters()
                            .setMaxVideoSize(7680, 4320)
                            .setMaxVideoFrameRate(120)
                            .setForceHighestSupportedBitrate(true)
                            .build(),
                    )
                },
            )
            .build()
            .apply {
                setHandleAudioBecomingNoisy(true)
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        isBuffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                        if (state == Player.STATE_READY) {
                            isBuffering = false
                            error = null
                        }
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                    }

                    override fun onPlayerError(playerError: PlaybackException) {
                        // Self-healing: if the enhance effects ever fail on this
                        // stream/device, drop them and recreate a plain player
                        // instead of dead-ending on the error panel.
                        val code = playerError.errorCode
                        if (enhanceState && !enhanceDropped &&
                            (code == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
                                code == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
                                code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
                        ) {
                            enhanceDropped = true
                            onEnhanceChange(false)
                            retryCount++
                            return
                        }
                        // Some live streams slide their DVR window past the playhead
                        // (ERROR_CODE_BEHIND_LIVE_WINDOW). Recreating the player
                        // re-joins at the live edge instead of dead-ending on the
                        // error panel. Capped so a truly broken stream still errors.
                        if (playerError.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW &&
                            behindLiveRetries < 3
                        ) {
                            behindLiveRetries++
                            retryCount++
                            return
                        }
                        isBuffering = false
                        error = playerError.errorCodeName + ": " +
                            (playerError.cause?.message ?: playerError.message ?: "Stream unavailable")
                    }
                })
                if (enhanceEnabled) {
                    runCatching { setVideoEffects(enhanceEffects()) }
                }
                setMediaItem(MediaItem.fromUri(channel.url))
                prepare()
                playWhenReady = true
            }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    val indexInQueue = remember(queue, channel) { queue.indexOfFirst { it.id == channel.id } }
    fun zap(delta: Int) {
        if (queue.isEmpty()) return
        val from = if (indexInQueue < 0) 0 else indexInQueue
        val next = queue[(from + delta).mod(queue.size)]
        if (next.id != channel.id) onChannelChange(next)
    }

    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            modifier = if (isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            }.background(Color.Black),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    }
                },
                // Re-bind on every recomposition: factory only runs once, so a
                // channel zap (new ExoPlayer) must be attached here or the view
                // keeps showing the previous channel's player.
                update = { view -> view.player = player },
                modifier = Modifier.fillMaxSize(),
            )

            // Tap anywhere toggles chrome.
            Box(
                modifier = Modifier.fillMaxSize().clickable {
                    controlsVisible = !controlsVisible
                },
            )

            if (controlsVisible) {
                Box(
                    Modifier.fillMaxWidth().height(96.dp)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)))
                        .align(Alignment.TopCenter),
                )
                Box(
                    Modifier.fillMaxWidth().height(96.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))))
                        .align(Alignment.BottomCenter),
                )
            }

            if (controlsVisible) {
                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircleIconButton(onClick = { if (isFullscreen) setFullscreen(false) else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Spacer(Modifier.width(10.dp))
                    ChannelLogoTile(channel, size = 40.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            channel.name,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOf(channel.group, channel.quality).filter { it.isNotBlank() }.joinToString(" • "),
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                    CircleIconButton(onClick = { onToggleFavorite(channel) }) {
                        Icon(
                            if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = "Favorite",
                            tint = if (isFavorite) Accent else Color.White,
                        )
                    }
                    CircleIconButton(onClick = {
                        try {
                            activity?.enterPictureInPictureMode(
                                PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build(),
                            )
                        } catch (e: Exception) {
                            Toast.makeText(context, "PiP unavailable: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Icon(Icons.Filled.PictureInPictureAlt, contentDescription = "Picture in picture", tint = Color.White)
                    }
                    CircleIconButton(onClick = { setFullscreen(!isFullscreen) }) {
                        Icon(
                            if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            contentDescription = "Fullscreen",
                            tint = Color.White,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircleIconButton(onClick = { zap(-1) }) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous channel", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onClick = {
                        if (player.isPlaying) player.pause() else player.play()
                    }) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onClick = { zap(1) }) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next channel", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onClick = {
                        val v = !enhanceEnabled
                        onEnhanceChange(v)
                        runCatching {
                            player.setVideoEffects(if (v) enhanceEffects() else emptyList())
                        }
                    }) {
                        Icon(
                            Icons.Filled.AutoFixHigh,
                            contentDescription = "HD enhance",
                            tint = if (enhanceEnabled) Accent else Color.White.copy(alpha = 0.6f),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (channel.quality.isNotBlank()) {
                        Text(
                            channel.quality,
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            when {
                isBuffering && error == null -> {
                    CircularProgressIndicator(
                        color = Accent,
                        modifier = Modifier.align(Alignment.Center).size(48.dp),
                    )
                }
                error != null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "Couldn't play this channel",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            error!!,
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { retryCount++ }) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry")
                            }
                            Button(onClick = { zap(1) }) {
                                Text("Next channel")
                            }
                        }
                    }
                }
                !isPlaying && controlsVisible.not() -> {
                    // Paused with chrome hidden: tap reveals controls (handled above).
                }
            }
        }

        if (!isFullscreen) {
            Column(Modifier.fillMaxSize().background(Bg)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(channel.name, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(channel.group, channel.quality).filter { it.isNotBlank() }.joinToString(" • "),
                            color = TextMuted, fontSize = 13.sp,
                        )
                        if (nowProgramme != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "▶ ${nowProgramme.title} · till ${Epg.formatTime(nowProgramme.endMs)}",
                                color = Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val span = (nowProgramme.endMs - nowProgramme.startMs).coerceAtLeast(1L)
                            val frac = ((tickMs - nowProgramme.startMs).toFloat() / span).coerceIn(0f, 1f)
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { frac },
                                color = Accent,
                                trackColor = SurfaceHover,
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                            )
                            if (nextProgramme != null) {
                                Text(
                                    "Next: ${nextProgramme.title} · ${Epg.formatTime(nextProgramme.startMs)}",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    IconButton(onClick = { onToggleFavorite(channel) }) {
                        Icon(
                            if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = "Favorite",
                            tint = if (isFavorite) Accent else TextMuted,
                        )
                    }
                    IconButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${channel.name}\n${channel.url}")
                        }
                        context.startActivity(Intent.createChooser(send, "Share channel"))
                    }) {
                        Icon(Icons.Filled.Share, contentDescription = "Share channel link", tint = TextMuted)
                    }
                }

                Text(
                    "Channels  ·  ${queue.size}",
                    color = TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                    items(queue, key = { it.id }) { item ->
                        val isCurrent = item.id == channel.id
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isCurrent) SurfaceHover else Color.Transparent)
                                .clickable { if (!isCurrent) onChannelChange(item) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChannelLogoTile(item, size = 52.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.name,
                                    color = if (isCurrent) Accent else TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(item.group, color = TextMuted, fontSize = 12.sp, maxLines = 1)
                            }
                            if (isCurrent) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(AccentRed))
                                Spacer(Modifier.width(6.dp))
                                Text("NOW", color = AccentRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CircleIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), CircleShape),
    ) {
        content()
    }
}

/** White logo tile (logos assume a light background) with initials fallback. */
@Composable
fun ChannelLogoTile(channel: Channel, size: androidx.compose.ui.unit.Dp) {
    val bitmap = rememberLogoBitmap(channel.logoUrl)
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(Color(0xFFF4F6F9)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = channel.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp))
        } else {
            Text(
                initials(channel.name),
                color = Color(0xFF27334A),
                fontSize = (size.value * 0.34f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private fun initials(name: String): String =
    name.split(Regex("""\s+""")).mapNotNull { it.firstOrNull() }.take(2)
        .joinToString("") { it.uppercaseChar().toString() }.ifBlank { "TV" }
