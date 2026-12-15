@file:OptIn(markerClass = [UnstableApi::class])
@file:SuppressLint("UnsafeOptInUsageError")
package com.ganesh.livetv
import android.annotation.SuppressLint
import androidx.media3.common.util.UnstableApi

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.border
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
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
import androidx.media3.common.C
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

@Composable
fun PlayerScreen(
    channel: Channel,
    queue: List<Channel>,
    isFavorite: Boolean,
    onToggleFavorite: (Channel) -> Unit,
    onChannelChange: (Channel) -> Unit,
    enhanceEnabled: Boolean,
    onEnhanceChange: (Boolean) -> Unit,
    // Sleep deadline is owned by the caller (MainActivity) so it survives
    // leaving this screen to the mini-player/home preview.
    sleepMinutes: Int = 0,
    onSleepChange: (Int) -> Unit = {},
    epgProgrammes: List<Programme> = emptyList(),
    reminderKeys: Set<String> = emptySet(),
    onToggleReminder: (Channel, Programme) -> Unit = { _, _ -> },
    holder: LivePlayerHolder,
    isTv: Boolean = false,
    allChannels: List<Channel> = emptyList(),
    onExitPlayer: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val view = LocalView.current
    // PiP button only where the platform supports it (many TVs don't);
    // previously it always rendered and always failed with a toast there.
    val pipSupported = remember(context) {
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    val isPlaying = holder.isPlaying
    val isBuffering = holder.isBuffering
    val error = holder.error
    // On TV, fullscreen opens with NO controls showing (remote Up/Down zaps
    // channels; Centre brings controls up, they auto-hide again).
    var controlsVisible by remember { mutableStateOf(!isTv) }
    var numberBuffer by remember { mutableStateOf("") }
    // Reset the controls auto-hide timer on remote presses while shown.
    var controlsTick by remember { mutableIntStateOf(0) }
    // Classic TV style: flash "channel number + name" briefly on zap/open.
    var showChannelOsd by remember { mutableStateOf(false) }
    val channelNumber = remember(channel.id, allChannels, queue) {
        val idx = allChannels.indexOfFirst { it.id == channel.id }
            .takeIf { it >= 0 } ?: queue.indexOfFirst { it.id == channel.id }
        if (idx >= 0) idx + 1 else 0
    }
    val boxFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(numberBuffer) {
        if (numberBuffer.isNotEmpty()) {
            delay(1500)
            val n = numberBuffer.toIntOrNull()
            numberBuffer = ""
            if (n != null && allChannels.isNotEmpty()) {
                val idx = n - 1
                if (idx in allChannels.indices) onChannelChange(allChannels[idx])
            }
        }
    }
    var isFullscreen by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var audioOnly by remember { mutableStateOf(false) }
    var tickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            tickMs = System.currentTimeMillis()
        }
    }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showTracksDialog by remember { mutableStateOf(false) }
    // The 1s stream-info ticker lives in the PlaybackReadouts leaf composable
    // so only the readout recomposes every second, not this whole screen.
    val (nowProgramme, nextProgramme) = remember(channel.id, epgProgrammes, tickMs) {
        Epg.nowAndNext(epgProgrammes, tickMs)
    }
    // Start/resume this channel in the shared holder (no-op if already playing it).
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(channel.id) {
        keyboardController?.hide()
        holder.play(channel)
        controlsVisible = true
        showChannelOsd = true
        delay(2_500)
        showChannelOsd = false
    }
    // Surface terminal recording failures (storage full etc.) as soon as the
    // recorder reports them — never claim success for a dead recording.
    val recordingError = Recorder.recordingError
    LaunchedEffect(recordingError) {
        if (recordingError != null) {
            Toast.makeText(context, recordingError, Toast.LENGTH_LONG).show()
        }
    }

    // Sleep timer: the deadline effect lives in MainActivity (keyed on the
    // hoisted sleepMinutes/onSleepChange) so it still fires after leaving
    // this screen, and clears the mini-player state when it does.
    LaunchedEffect(audioOnly) {
        if (audioOnly) holder.clearVideoSurface()
    }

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

    val playFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    // On TV, open straight into fullscreen with controls hidden; focus sits
    // on the (invisible) player box so remote keys (zap/digits/centre) work.
    LaunchedEffect(isTv, channel.id) {
        if (isTv) {
            setFullscreen(true)
            controlsVisible = false
            try {
                boxFocusRequester.requestFocus()
            } catch (_: Exception) {
            }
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
        when {
            // First Back hides the controls/EPG panel; second Back leaves.
            controlsVisible && isFullscreen -> {
                controlsVisible = false
                if (isTv) {
                    try {
                        boxFocusRequester.requestFocus()
                    } catch (_: Exception) {
                    }
                }
            }
            isTv -> onExitPlayer()
            isFullscreen -> setFullscreen(false)
            else -> onBack()
        }
    }

    // When controls appear on TV, land focus on play/pause AFTER the
    // controls are composed (requesting in the key handler is too early).
    LaunchedEffect(controlsVisible, isTv) {
        if (controlsVisible && isTv) {
            delay(90)
            try {
                playFocusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    // Auto-hide controls 4 seconds after they appear in fullscreen (3.5s
    // in the small player). Every remote press while they are shown resets
    // the timer (controlsTick), so browsing the EPG panel keeps them up.
    LaunchedEffect(
        controlsVisible, isPlaying, error, isFullscreen, controlsTick,
        showQualityDialog, showTracksDialog, showSleepDialog,
    ) {
        // Never auto-hide while a dialog is open (controls would vanish
        // behind it); closing a dialog restarts the timer via these keys.
        if (controlsVisible && isPlaying && error == null &&
            !showQualityDialog && !showTracksDialog && !showSleepDialog
        ) {
            delay(if (isFullscreen) 4_000 else 3_500)
            controlsVisible = false
        }
        if (!controlsVisible && isTv) {
            try {
                boxFocusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }


    val indexInQueue = remember(queue, channel) { queue.indexOfFirst { it.id == channel.id } }
    // Keep the NOW row visible in the small-player queue when opening/zapping
    // to a channel deep in the list (previously the list stayed at the top).
    val queueListState = rememberLazyListState()
    LaunchedEffect(indexInQueue) {
        if (indexInQueue >= 0) queueListState.animateScrollToItem(indexInQueue)
    }
    fun zap(delta: Int) {
        if (queue.isEmpty()) return
        val from = if (indexInQueue < 0) 0 else indexInQueue
        val next = queue[(from + delta).mod(queue.size)]
        if (next.id != channel.id) {
            // Recording follows the channel being watched: zapping stops it
            // (the holder also stops it for programmatic plays/preview focus,
            // this toast makes the player-initiated stop visible).
            if (Recorder.isRecording) {
                Recorder.stop()
                Toast.makeText(
                    context,
                    "Recording saved: ${Recorder.currentFile?.name ?: ""}",
                    Toast.LENGTH_LONG,
                ).show()
            }
            onChannelChange(next)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            modifier = (if (isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            }).background(Color.Black)
                .focusRequester(boxFocusRequester)
                .focusable()
                .onKeyEvent { event ->
                    // TV remote keys (only active on TV; bubbling from focused
                    // children reaches here when they don't consume the key):
                    // digits buffer a channel number, Up/Down zap, Centre
                    // shows controls (focus moves to play/pause).
                    if (isTv && event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                        if (controlsVisible) controlsTick++
                        val digit = when (event.key) {
                            androidx.compose.ui.input.key.Key.Zero, androidx.compose.ui.input.key.Key.NumPad0 -> '0'
                            androidx.compose.ui.input.key.Key.One, androidx.compose.ui.input.key.Key.NumPad1 -> '1'
                            androidx.compose.ui.input.key.Key.Two, androidx.compose.ui.input.key.Key.NumPad2 -> '2'
                            androidx.compose.ui.input.key.Key.Three, androidx.compose.ui.input.key.Key.NumPad3 -> '3'
                            androidx.compose.ui.input.key.Key.Four, androidx.compose.ui.input.key.Key.NumPad4 -> '4'
                            androidx.compose.ui.input.key.Key.Five, androidx.compose.ui.input.key.Key.NumPad5 -> '5'
                            androidx.compose.ui.input.key.Key.Six, androidx.compose.ui.input.key.Key.NumPad6 -> '6'
                            androidx.compose.ui.input.key.Key.Seven, androidx.compose.ui.input.key.Key.NumPad7 -> '7'
                            androidx.compose.ui.input.key.Key.Eight, androidx.compose.ui.input.key.Key.NumPad8 -> '8'
                            androidx.compose.ui.input.key.Key.Nine, androidx.compose.ui.input.key.Key.NumPad9 -> '9'
                            else -> null
                        }
                        if (digit != null) {
                            if (numberBuffer.length < 3) numberBuffer += digit
                            true
                        } else if (event.key == androidx.compose.ui.input.key.Key.ChannelUp) {
                            // Remote CH+ = next channel (+1, like SkipNext /
                            // DirectionDown below), CH- = previous. (These were
                            // inverted: CH+ went to the previous channel.)
                            zap(1); true
                        } else if (event.key == androidx.compose.ui.input.key.Key.ChannelDown) {
                            zap(-1); true
                        } else if (!controlsVisible) {
                            when (event.key) {
                                androidx.compose.ui.input.key.Key.DirectionDown -> {
                                    zap(1); true
                                }
                                androidx.compose.ui.input.key.Key.DirectionUp -> {
                                    zap(-1); true
                                }
                                androidx.compose.ui.input.key.Key.DirectionCenter,
                                androidx.compose.ui.input.key.Key.Enter,
                                -> {
                                    controlsVisible = true
                                    try {
                                        playFocusRequester.requestFocus()
                                    } catch (_: Exception) {
                                    }
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                },
        ) {
            if (audioOnly) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ChannelLogoTile(channel, size = 72.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(channel.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Audio only", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                    }
                }
            } else {
                // Fullscreen video always fills the whole panel (any TV size
                // or phone screen): the chosen mode crops ("fill", default),
                // letterboxes ("fit") or stretches ("stretch") — the view
                // itself is fillMaxSize, so resizeMode decides bars vs fill.
                // The small (non-fullscreen) player always fits the frame.
                val aspectResizeMode = if (!isFullscreen) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                } else when (holder.videoAspectMode) {
                    "fit" -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    "stretch" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    else -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = aspectResizeMode
                            // Keep the previous channel's last frame during a
                            // zap until the new stream's first frame arrives,
                            // instead of cutting to black (perceived as a
                            // long freeze). Buffering spinner still shows above.
                            setKeepContentOnPlayerReset(true)
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        }.also { holder.bindPlayerView(it) }
                    },
                    // Re-bind on every recomposition: factory only runs once, so a
                    // channel zap (new ExoPlayer) must be attached here or the view
                    // keeps showing the previous channel's player. Binding goes
                    // through holder.bindPlayerView (Media3 switchTargetView) so
                    // the shared player transfers preview <-> fullscreen safely
                    // regardless of Compose disposal order (see holder). Resize
                    // mode is also re-applied here so entering fullscreen /
                    // cycling the video-size button takes effect immediately.
                    update = { view ->
                        holder.bindPlayerView(view)
                        view.resizeMode = aspectResizeMode
                    },
                    onRelease = { holder.unbindPlayerView(it) },
                    modifier = Modifier.fillMaxSize(),
                )
            }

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
                    // statusBarsPadding: keep the top controls clear of the
                    // status bar / camera cutout on phones (edge-to-edge);
                    // zero-height in fullscreen where the bars are hidden.
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { if (isFullscreen) setFullscreen(false) else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Spacer(Modifier.width(10.dp))
                    ChannelLogoTile(channel, size = 40.dp)
                    Spacer(Modifier.width(10.dp))
                    if (channelNumber > 0) {
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp)).background(Accent)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("#$channelNumber", color = Color(0xFF1A1405), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                    }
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
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { onToggleFavorite(channel) }) {
                        Icon(
                            if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = "Favorite",
                            tint = if (isFavorite) Accent else Color.White,
                        )
                    }
                    if (pipSupported) {
                        CircleIconButton(onFocusGained = { controlsTick++ }, onClick = {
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
                    }
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { setFullscreen(!isFullscreen) }) {
                        Icon(
                            if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            contentDescription = "Fullscreen",
                            tint = Color.White,
                        )
                    }
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = {
                        // Cycle Fill (crop-to-fill) -> Fit -> Stretch, persisted.
                        // Tapping it in the small player also goes fullscreen so
                        // the new video size is visible immediately.
                        val mode = holder.cycleVideoAspectMode()
                        if (!isFullscreen) setFullscreen(true)
                        Toast.makeText(context, "Video size: ${videoAspectLabel(mode)}", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(
                            Icons.Filled.AspectRatio,
                            contentDescription = "Video size (${videoAspectLabel(holder.videoAspectMode)})",
                            tint = if (holder.videoAspectMode == "fit") Color.White else Accent,
                        )
                    }
                }

                // Behind-live tint for the back-to-live button below: sampled
                // when controls appear (the 1s ticker lives in PlaybackReadouts).
                val behindLiveSecNow = remember(channel.id, controlsVisible) {
                    holder.streamInfo().behindLiveSec
                }
                Row(
                    // Horizontally scrollable so every button stays reachable
                    // on narrow screens (phones in portrait/landscape);
                    // focus brings off-screen buttons into view on TV.
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { zap(-1) }) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous channel", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(
                        onFocusGained = { controlsTick++ },
                        onClick = { holder.togglePlay() },
                        modifier = Modifier.focusRequester(playFocusRequester),
                    ) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { zap(1) }) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next channel", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = {
                        val v = !enhanceEnabled
                        onEnhanceChange(v)
                        runCatching {
                            holder.setEnhance(v)
                        }
                    }) {
                        Icon(
                            Icons.Filled.AutoFixHigh,
                            contentDescription = "HD enhance",
                            tint = if (enhanceEnabled) Accent else Color.White.copy(alpha = 0.6f),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { showSleepDialog = true }) {
                        Icon(
                            Icons.Filled.Bedtime,
                            contentDescription = "Sleep timer",
                            tint = if (sleepMinutes > 0) Accent else Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { audioOnly = !audioOnly }) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = "Audio only",
                            tint = if (audioOnly) Accent else Color.White.copy(alpha = 0.6f),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { holder.seekBy(-30_000) }) {
                        Icon(
                            Icons.Filled.FastRewind,
                            contentDescription = "Back 30 seconds",
                            tint = Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { holder.seekToLive() }) {
                        Icon(
                            Icons.Filled.LiveTv,
                            contentDescription = "Back to live",
                            tint = if (behindLiveSecNow > 5) Accent else Color.White.copy(alpha = 0.6f),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { showQualityDialog = true }) {
                        Icon(
                            Icons.Filled.HighQuality,
                            contentDescription = "Quality",
                            tint = if (holder.qualityCapLabel != "Auto") Accent else Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = { showTracksDialog = true }) {
                        Icon(
                            Icons.Filled.Audiotrack,
                            contentDescription = "Audio and subtitle tracks",
                            tint = Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(onFocusGained = { controlsTick++ }, onClick = {
                        if (Recorder.isRecording) {
                            Recorder.stop()
                            Toast.makeText(
                                context,
                                "Recording saved: ${Recorder.currentFile?.name ?: ""}",
                                Toast.LENGTH_LONG,
                            ).show()
                        } else {
                            Recorder.start(context, channel)
                            // Synchronous start failures surface immediately;
                            // async ones arrive via the recordingError effect.
                            val err = Recorder.recordingError
                            if (err == null) {
                                Toast.makeText(context, "Recording ${channel.name}...", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) {
                        Icon(
                            Icons.Filled.FiberManualRecord,
                            contentDescription = if (Recorder.isRecording) "Stop recording" else "Record channel",
                            tint = if (Recorder.isRecording) AccentRed else Color.White,
                        )
                    }
                    if (Recorder.isRecording) {
                        Spacer(Modifier.width(6.dp))
                        val elapsedSec = ((System.currentTimeMillis() - Recorder.startedAtMs) / 1000).toInt()
                        Text(
                            "%d:%02d".format(elapsedSec / 60, elapsedSec % 60),
                            color = AccentRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (sleepMinutes > 0) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${sleepMinutes}m",
                            color = Accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.width(16.dp))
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

            // EPG panel inside the fullscreen controls (shown with OK):
            // Now/Next plus today's upcoming programmes. Rows are focusable
            // so the TV remote can scroll them; OK toggles a reminder bell.
            if (controlsVisible && isFullscreen) {
                val upcoming = remember(channel.id, epgProgrammes, tickMs) {
                    epgProgrammes.filter { it.startMs > tickMs }.take(24)
                }
                Column(
                    Modifier.align(Alignment.TopEnd).padding(top = 84.dp, end = 16.dp)
                        .width(
                            minOf(
                                if (isTv) 384.dp else 320.dp,
                                (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp * 0.45f),
                            ),
                        )
                        .fillMaxHeight(0.92f)
                        .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChannelLogoTile(channel, size = 38.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                channel.name,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text("Programme Guide", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (nowProgramme != null) {
                        Text(
                            "NOW · till ${Epg.formatTime(nowProgramme.endMs)}",
                            color = Accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            nowProgramme.title,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        val span = (nowProgramme.endMs - nowProgramme.startMs).coerceAtLeast(1L)
                        val frac = ((tickMs - nowProgramme.startMs).toFloat() / span).coerceIn(0f, 1f)
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { frac },
                            color = Accent,
                            trackColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                        )
                    } else {
                        Text(
                            "No programme guide for this channel right now.",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 13.sp,
                        )
                    }
                    if (nextProgramme != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Next · ${Epg.formatTime(nextProgramme.startMs)} — ${nextProgramme.title}",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.16f)))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "UPCOMING",
                        color = Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    if (upcoming.isEmpty()) {
                        Text(
                            if (nowProgramme == null) "Guide data will appear here when available." else "No more programmes listed today.",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 13.sp,
                        )
                    } else {
                        LazyColumn(
                            Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(upcoming, key = { "${it.startMs}|${it.title}" }) { programme ->
                                var rowFocused by remember(programme.startMs, programme.title) { mutableStateOf(false) }
                                val reminded = "${channel.id}|${programme.startMs}|${android.net.Uri.encode(programme.title)}" in reminderKeys
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .onFocusChanged { rowFocused = it.isFocused }
                                        .then(
                                            if (rowFocused) {
                                                Modifier.border(2.dp, Accent, RoundedCornerShape(14.dp))
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (rowFocused) Accent.copy(alpha = 0.18f)
                                            else Color.White.copy(alpha = 0.04f),
                                        )
                                        .clickable { onToggleReminder(channel, programme) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.width(62.dp)) {
                                        Text(
                                            Epg.formatTime(programme.startMs),
                                            color = if (rowFocused) Accent else Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                        Text(Epg.formatTime(programme.endMs), color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1)
                                    }
                                    Text(
                                        programme.title,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        if (reminded) Icons.Filled.Notifications else Icons.Filled.NotificationsOff,
                                        contentDescription = if (reminded) "Reminder on" else "Set reminder",
                                        tint = if (reminded) Accent else Color.White.copy(alpha = 0.55f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            "Tap / OK a programme to set or clear its reminder",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }

            // Transient channel-number OSD (classic TV style): flashes on
            // open/zap in fullscreen, then fades away on its own.
            if (isFullscreen && showChannelOsd) {
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 76.dp)
                        .liquidGlass(RoundedCornerShape(999.dp), elevated = true)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (channelNumber > 0) {
                        Text("#$channelNumber", color = Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        channel.name,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Stream-info readout + paused indicator. Leaf owns the 1s ticker
            // so the whole player screen doesn't recompose every second.
            PlaybackReadouts(
                holder = holder,
                channelId = channel.id,
                controlsVisible = controlsVisible,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                error = error,
                audioOnly = audioOnly,
            )

            if (numberBuffer.isNotEmpty()) {
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)
                        .liquidGlass(RoundedCornerShape(999.dp), elevated = true)
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                ) {
                    Text(
                        numberBuffer,
                        color = Accent,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                    )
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
                            Button(onClick = { holder.retry() }) {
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
                            listOfNotNull(
                                if (channelNumber > 0) "#$channelNumber" else null,
                                channel.group.takeIf { it.isNotBlank() },
                                channel.quality.takeIf { it.isNotBlank() },
                            ).joinToString(" • "),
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
                LazyColumn(
                    state = queueListState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                ) {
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

    if (showQualityDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("Quality") },
            text = {
                Column {
                    listOf("Auto", "1080p", "720p", "480p", "360p").forEach { label ->
                        val selected = holder.qualityCapLabel == label
                        TextButton(
                            onClick = {
                                holder.setQualityCap(label)
                                showQualityDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                (if (selected) "● " else "○ ") + label +
                                    if (label == "Auto") " (recommended)" else "",
                                color = if (selected) Accent else TextPrimary,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Start,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showQualityDialog = false }) { Text("Close") }
            },
        )
    }

    if (showTracksDialog) {
        val audioTracks = remember(showTracksDialog) { holder.trackOptions(C.TRACK_TYPE_AUDIO) }
        val textTracks = remember(showTracksDialog) { holder.trackOptions(C.TRACK_TYPE_TEXT) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showTracksDialog = false },
            title = { Text("Audio / subtitle tracks") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("AUDIO", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    TextButton(
                        onClick = {
                            holder.clearTrackSelection(C.TRACK_TYPE_AUDIO)
                            showTracksDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            (if (holder.selectedTrack(C.TRACK_TYPE_AUDIO) == null) "● " else "○ ") + "Auto",
                            color = TextPrimary,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Start,
                        )
                    }
                    if (audioTracks.isEmpty()) {
                        Text("No alternate audio tracks", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                    }
                    audioTracks.forEach { opt ->
                        val selected = holder.selectedTrack(C.TRACK_TYPE_AUDIO) == opt
                        TextButton(
                            onClick = {
                                holder.selectTrack(opt)
                                showTracksDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                (if (selected) "● " else "○ ") + opt.label,
                                color = if (selected) Accent else TextPrimary,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Start,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("SUBTITLES", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    TextButton(
                        onClick = {
                            holder.clearTrackSelection(C.TRACK_TYPE_TEXT)
                            showTracksDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            (if (holder.selectedTrack(C.TRACK_TYPE_TEXT) == null) "● " else "○ ") + "Auto",
                            color = TextPrimary,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Start,
                        )
                    }
                    if (textTracks.isEmpty()) {
                        Text("No subtitle tracks on this channel", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                    }
                    textTracks.forEach { opt ->
                        val selected = holder.selectedTrack(C.TRACK_TYPE_TEXT) == opt
                        TextButton(
                            onClick = {
                                holder.selectTrack(opt)
                                showTracksDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                (if (selected) "● " else "○ ") + opt.label,
                                color = if (selected) Accent else TextPrimary,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Start,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showTracksDialog = false }) { Text("Close") }
            },
        )
    }

    if (showSleepDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("Sleep timer") },
            text = {
                Column {
                    Text(
                        "Stop playback automatically after:",
                        color = TextMuted,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    listOf(0 to "Off", 15 to "15 minutes", 30 to "30 minutes", 60 to "1 hour", 90 to "90 minutes")
                        .forEach { (mins, label) ->
                            TextButton(onClick = {
                                onSleepChange(mins)
                                showSleepDialog = false
                            }) {
                                Text(
                                    if (sleepMinutes == mins) "● $label" else label,
                                    color = if (sleepMinutes == mins) Accent else TextPrimary,
                                )
                            }
                        }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("Close") }
            },
        )
    }
}

/**
 * Stream-info readout + paused pill. Owns the 1-second ticker internally so
 * only this leaf recomposes per second — previously the tick state was read
 * at the PlayerScreen root, recomposing the entire ~1200-line screen (incl.
 * queue/EPG) every second while paused or controls were visible.
 */
@Composable
private fun BoxScope.PlaybackReadouts(
    holder: LivePlayerHolder,
    channelId: String,
    controlsVisible: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    error: String?,
    audioOnly: Boolean,
) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(controlsVisible, isPlaying) {
        if (controlsVisible || !isPlaying) {
            while (true) {
                // 1s only while controls are up (live buf readout); the
                // paused-only readout changes at second granularity — 5s
                // is plenty and quarters the wakeups while paused.
                delay(if (controlsVisible) 1_000 else 5_000)
                tick++
            }
        }
    }
    val info = remember(channelId, tick) { holder.streamInfo() }

    // Stream-info readout (above the bottom controls, right-aligned).
    if (controlsVisible && info.resolution.isNotBlank()) {
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 84.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.Black.copy(alpha = 0.5f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                "${info.resolution} · ${info.fps}fps · ${info.bitrateKbps} kbps · buf ${info.bufferedSec}s",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 11.sp,
                maxLines = 1,
            )
            if (info.behindLiveSec > 5) {
                Text(
                    "${info.behindLiveSec}s behind live",
                    color = Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }

    // Paused (timeshift) indicator.
    if (!isPlaying && !isBuffering && error == null && !audioOnly) {
        Box(
            Modifier.align(Alignment.Center)
                .liquidGlass(RoundedCornerShape(999.dp), elevated = true)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(
                "Paused" + if (info.behindLiveSec > 0) " · ${info.behindLiveSec}s behind live" else "",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun CircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 48.dp,
    onFocusGained: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    // Dense button row over video: no 16dp elevation shadow per button
    // (offscreen blur x~12 on phones; TV already skips shadows entirely).
    GlassCircleButton(onClick = onClick, modifier = modifier, size = size, elevated = false, onFocusGained = onFocusGained) {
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

private val WHITESPACE_REGEX = Regex("""\s+""")

private fun initials(name: String): String =
    name.split(WHITESPACE_REGEX).mapNotNull { it.firstOrNull() }.take(2)
        .joinToString("") { it.uppercaseChar().toString() }.ifBlank { "TV" }
