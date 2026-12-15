@file:OptIn(markerClass = [UnstableApi::class])
@file:SuppressLint("UnsafeOptInUsageError")
package com.ganesh.livetv
import android.annotation.SuppressLint
import androidx.media3.common.util.UnstableApi

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/**
 * Split home: all channels as a single list on the left, a live preview
 * (with sound) of the focused/tapped channel on the right. No filter chips or
 * section rows. On TV, moving D-pad focus changes the preview and Centre
 * opens the channel full-screen; digit entry jumps by channel number.
 * On narrow portrait phones the preview sits above the list instead.
 */
@Composable
fun SplitBrowseHome(
    listChannels: List<Channel>,
    allChannels: List<Channel>,
    epg: Map<String, List<Programme>>,
    favorites: Set<String>,
    healthyIds: Set<String>,
    brokenIds: Set<String>,
    holder: LivePlayerHolder,
    isTv: Boolean,
    subtitle: String,
    searchEnabled: Boolean = false,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    digitEntry: Boolean = false,
    onToggleFavorite: (Channel) -> Unit,
    onWatch: (Channel, List<Channel>) -> Unit,
    onOpenGuide: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenMultiView: () -> Unit = {},
    headerActions: @Composable () -> Unit = {},
    // Hoisted browse state: home is disposed while Player/Guide/Settings show,
    // so preview selection + list scroll/focus must live in the caller or
    // returning home resets to channel 1 and hijacks mini-player playback.
    previewId: String? = null,
    onPreviewIdChange: (String?) -> Unit = {},
    listState: LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    previewSuspended: Boolean = false,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    var numberBuffer by remember { mutableStateOf("") }
    val firstFocusRequester = remember { FocusRequester() }
    var focusDone by remember { mutableStateOf(false) }

    val previewChannel = listChannels.firstOrNull { it.id == previewId }
        ?: listChannels.firstOrNull()
    val numberByIdAll = remember(allChannels) {
        allChannels.mapIndexed { index, ch -> ch.id to (index + 1) }.toMap()
    }

    // Preview playback of the focused/tapped channel WITH SOUND. Short
    // 300ms settle debounce: single Down presses react almost immediately,
    // while holding Down (focus keeps moving, timer keeps resetting) still
    // only loads the channel where focus finally stops.
    // NOTE: the 30s NOW-label tick is owned inside ChannelListPane /
    // PreviewPane now, so this root (header + search field) does not
    // recompose every 30s while browsing.

    LaunchedEffect(previewChannel?.id, previewSuspended) {
        // Mini-player session active (Back from player): keep its channel
        // playing instead of auto-zapping the preview to the first entry.
        if (previewSuspended) return@LaunchedEffect
        val ch = previewChannel ?: return@LaunchedEffect
        delay(300)
        if (holder.channel?.id != ch.id) {
            holder.play(ch, muted = false)
        } else {
            holder.setMuted(false)
        }
    }

    // Channel-number entry (TV remote digits): jump after a short pause.
    LaunchedEffect(numberBuffer) {
        if (numberBuffer.isNotEmpty()) {
            delay(1500)
            val n = numberBuffer.toIntOrNull()
            numberBuffer = ""
            if (n != null && digitEntry && allChannels.isNotEmpty()) {
                val idx = n - 1
                if (idx in allChannels.indices) onWatch(allChannels[idx], allChannels)
            }
        }
    }

    fun requestInitialFocus() {
        if (focusDone || !isTv) return
        try {
            firstFocusRequester.requestFocus()
            focusDone = true
            keyboardController?.hide()
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(isTv, listChannels.isNotEmpty()) {
        if (isTv && listChannels.isNotEmpty()) {
            repeat(20) {
                if (focusDone) return@LaunchedEffect
                requestInitialFocus()
                delay(700)
            }
        }
    }

    GlassAmbientBackground(Modifier.fillMaxSize()) {
        Column(
            // Restore the previously focused node when returning from the
            // player/settings (otherwise focus is lost and the first remote
            // keypresses - Menu/Guide/digits - are silently dropped).
            Modifier
                .fillMaxSize()
                .focusRestorer()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = if (isTv) 24.dp else 16.dp)
                .then(
                    if (digitEntry) {
                        Modifier.onKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                val digit = digitForKey(event.key)
                                when {
                                    digit != null -> {
                                        if (numberBuffer.length < 3) numberBuffer += digit
                                        true
                                    }
                                    // Remote Guide button opens the TV Guide.
                                    event.key == Key.Guide -> {
                                        onOpenGuide()
                                        true
                                    }
                                    // Remote Menu button opens Settings.
                                    event.key == Key.Menu -> {
                                        onOpenSettings()
                                        true
                                    }
                                    else -> false
                                }
                            } else {
                                false
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            Spacer(Modifier.height(if (isTv) 14.dp else 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(if (isTv) 50.dp else 44.dp)
                        .liquidGlass(RoundedCornerShape(14.dp), tintColor = AccentRed, elevated = true),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.LiveTv,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(if (isTv) 28.dp else 24.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Ganesh Live TV",
                        color = TextPrimary,
                        fontSize = if (isTv) 26.sp else 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(subtitle, color = TextMuted, fontSize = if (isTv) 14.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                headerActions()
                GlassCircleButton(onClick = onOpenTheme, size = if (isTv) 50.dp else 48.dp) {
                    Icon(Icons.Filled.Palette, contentDescription = "Theme accent", tint = Accent, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(8.dp))
                GlassCircleButton(onClick = onOpenGuide, size = if (isTv) 50.dp else 48.dp) {
                    Icon(Icons.Filled.Schedule, contentDescription = "TV Guide", tint = TextPrimary, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(8.dp))
                GlassCircleButton(onClick = onOpenSettings, size = if (isTv) 50.dp else 48.dp) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = TextPrimary, modifier = Modifier.size(24.dp))
                }
            }

            if (searchEnabled) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search channels", color = TextMuted) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = "Search", tint = TextMuted)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = SurfaceCard.copy(alpha = 0.72f),
                        unfocusedContainerColor = SurfaceCard.copy(alpha = 0.72f),
                        focusedBorderColor = Accent.copy(alpha = 0.6f),
                        unfocusedBorderColor = OutlineSoft,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent,
                    ),
                )
            }

            Spacer(Modifier.height(14.dp))

            BoxWithConstraints(Modifier.fillMaxSize()) {
                // Portrait phones (narrow + tall): preview on top, list below.
                // Short/wide screens (small landscape phones, TVs): side-by-side
                // split, otherwise a 16:9 preview would eat the whole height.
                if (maxWidth < 600.dp && maxHeight >= 450.dp) {
                    // Portrait phone: preview on top, channel list below.
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PreviewPane(
                            channel = previewChannel,
                            programmes = previewChannel?.let { epg[it.id].orEmpty() } ?: emptyList(),
                            holder = holder,
                            isFavorite = previewChannel?.id in favorites,
                            isTv = isTv,
                            onToggleFavorite = onToggleFavorite,
                            channelNumber = previewChannel?.let { numberByIdAll[it.id] ?: 0 } ?: 0,
                            onWatch = { previewChannel?.let { onWatch(it, listChannels) } },
                            onOpenMultiView = onOpenMultiView,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ChannelListPane(
                            listChannels = listChannels,
                            allChannels = allChannels,
                            numberByIdAll = numberByIdAll,
                            epg = epg,
                            favorites = favorites,
                            healthyIds = healthyIds,
                            brokenIds = brokenIds,
                            previewId = previewChannel?.id,
                            isTv = isTv,
                            firstFocusRequester = firstFocusRequester,
                            onFocusChannel = { onPreviewIdChange(it.id) },
                            onFirstPlaced = { requestInitialFocus() },
                            onTapChannel = { ch ->
                                if (isTv) {
                                    onWatch(ch, listChannels)
                                } else if (ch.id == previewChannel?.id && holder.player != null) {
                                    onWatch(ch, listChannels)
                                } else {
                                    onPreviewIdChange(ch.id)
                                }
                            },
                            onToggleFavorite = onToggleFavorite,
                            listState = listState,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                    }
                } else {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        ChannelListPane(
                            listChannels = listChannels,
                            allChannels = allChannels,
                            numberByIdAll = numberByIdAll,
                            epg = epg,
                            favorites = favorites,
                            healthyIds = healthyIds,
                            brokenIds = brokenIds,
                            previewId = previewChannel?.id,
                            isTv = isTv,
                            firstFocusRequester = firstFocusRequester,
                            onFocusChannel = { onPreviewIdChange(it.id) },
                            onFirstPlaced = { requestInitialFocus() },
                            onTapChannel = { ch ->
                                if (isTv) {
                                    onWatch(ch, listChannels)
                                } else if (ch.id == previewChannel?.id && holder.player != null) {
                                    onWatch(ch, listChannels)
                                } else {
                                    onPreviewIdChange(ch.id)
                                }
                            },
                            onToggleFavorite = onToggleFavorite,
                            listState = listState,
                            modifier = Modifier.weight(0.38f).fillMaxHeight(),
                        )
                        PreviewPane(
                            channel = previewChannel,
                            programmes = previewChannel?.let { epg[it.id].orEmpty() } ?: emptyList(),
                            holder = holder,
                            isFavorite = previewChannel?.id in favorites,
                            isTv = isTv,
                            fillHeight = true,
                            onToggleFavorite = onToggleFavorite,
                            channelNumber = previewChannel?.let { numberByIdAll[it.id] ?: 0 } ?: 0,
                            onWatch = { previewChannel?.let { onWatch(it, listChannels) } },
                            onOpenMultiView = onOpenMultiView,
                            modifier = Modifier.weight(0.62f).fillMaxHeight(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (numberBuffer.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                    .liquidGlass(RoundedCornerShape(999.dp), elevated = true)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            ) {
                Text(numberBuffer, color = Accent, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ChannelListPane(
    listChannels: List<Channel>,
    allChannels: List<Channel>,
    epg: Map<String, List<Programme>>,
    favorites: Set<String>,
    healthyIds: Set<String>,
    brokenIds: Set<String>,
    previewId: String?,
    isTv: Boolean,
    firstFocusRequester: FocusRequester,
    onFocusChannel: (Channel) -> Unit,
    onFirstPlaced: () -> Unit,
    onTapChannel: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    numberByIdAll: Map<String, Int>,
    modifier: Modifier = Modifier,
    listState: LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
) {
    // 30s tick owned HERE (was hoisted to the SplitBrowseHome root, which
    // recomposed the header/search field every 30s while browsing).
    var tickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tickMs = System.currentTimeMillis()
        }
    }
    // One pass for every row's "now playing" label (instead of sorting each
    // row's programme list during composition on every focus change).
    // Keyed on ALL channels (not the filtered list) so search keystrokes
    // don't recompute it; rolls over on the pane-local 30s tick.
    val nowTitles = remember(epg, allChannels, tickMs) {
        allChannels.associate { it.id to Epg.nowAndNext(epg[it.id].orEmpty(), tickMs).first }
    }
    Column(
        modifier
            .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
            .padding(8.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "All Channels",
                color = TextPrimary,
                fontSize = if (isTv) 18.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text("${listChannels.size}", color = TextMuted, fontSize = 13.sp)
        }
        if (listChannels.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No channels", color = TextMuted, fontSize = 15.sp)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(listChannels, key = { _, ch -> ch.id }, contentType = { _, _ -> "channel" }) { index, channel ->
                    ChannelRow(
                        channel = channel,
                        channelNumber = numberByIdAll[channel.id] ?: (index + 1),
                        isPreview = channel.id == previewId,
                        isTv = isTv,
                        isFirst = index == 0,
                        firstFocusRequester = firstFocusRequester,
                        nowProgramme = nowTitles[channel.id],
                        isHealthy = channel.id in healthyIds,
                        isBroken = channel.id in brokenIds,
                        isFavorite = channel.id in favorites,
                        onFocusChannel = onFocusChannel,
                        onFirstPlaced = onFirstPlaced,
                        onTapChannel = onTapChannel,
                        onToggleFavorite = onToggleFavorite,
                    )
                }
            }
        }
    }
}

/**
 * One channel row as a skippable composable with primitive/stable params:
 * on preview (focus) changes only the old/new preview rows recompose,
 * instead of every visible row re-executing (the previous inline item
 * lambda could not be skipped).
 */
@Composable
private fun ChannelRow(
    channel: Channel,
    channelNumber: Int,
    isPreview: Boolean,
    isTv: Boolean,
    isFirst: Boolean,
    firstFocusRequester: FocusRequester,
    nowProgramme: Programme?,
    isHealthy: Boolean,
    isBroken: Boolean,
    isFavorite: Boolean,
    onFocusChannel: (Channel) -> Unit,
    onFirstPlaced: () -> Unit,
    onTapChannel: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
) {
    val currentOnFocus by rememberUpdatedState(onFocusChannel)
    val currentOnFirstPlaced by rememberUpdatedState(onFirstPlaced)
    val currentOnTap by rememberUpdatedState(onTapChannel)
    val currentOnToggleFavorite by rememberUpdatedState(onToggleFavorite)
    var rowFocused by remember(channel.id) { mutableStateOf(false) }
    // No scale animation on rows: focus feedback is instant
    // (border + background only) so Down-key browsing on slow
    // TV hardware never waits on animation frames.
    val rowModifier = Modifier
        .fillMaxWidth()
        .then(
            if (isTv && isFirst) {
                Modifier
                    .focusRequester(firstFocusRequester)
                    .onPlaced { currentOnFirstPlaced() }
            } else {
                Modifier
            },
        )
        .onFocusChanged { state ->
            rowFocused = state.isFocused
            if (state.isFocused) currentOnFocus(channel)
        }
        .then(
            if (rowFocused) {
                Modifier.border(2.dp, Accent, RoundedCornerShape(16.dp))
            } else if (isPreview) {
                Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            } else {
                Modifier
            },
        )
        .clip(RoundedCornerShape(16.dp))
        .background(
            when {
                rowFocused -> Accent.copy(alpha = 0.16f)
                isPreview -> Color.White.copy(alpha = 0.07f)
                else -> Color.Transparent
            },
        )
        // NOTE: no explicit .focusable() — clickable() is
        // already focusable; a second one swallows Centre.
        .clickable { currentOnTap(channel) }
        .padding(horizontal = 8.dp, vertical = 6.dp)
    Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$channelNumber",
            color = if (rowFocused || isPreview) Accent else TextMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(30.dp),
            maxLines = 1,
        )
        ChannelLogoTile(channel, size = if (isTv) 50.dp else 46.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                channel.name,
                color = TextPrimary,
                fontSize = if (isTv) 16.sp else 15.sp,
                fontWeight = if (isPreview) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                nowProgramme?.let { "▶ ${it.title}" } ?: channel.group,
                color = if (nowProgramme != null) Accent else TextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isHealthy || isBroken) {
            Box(
                Modifier.size(10.dp).clip(CircleShape)
                    .background(if (isHealthy) Color(0xFF3ECF8E) else AccentRed)
                    .border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape),
            )
            Spacer(Modifier.width(8.dp))
        }
        if (isTv) {
            if (isFavorite) {
                Icon(Icons.Filled.Star, contentDescription = "Favorite", tint = Accent, modifier = Modifier.size(20.dp))
            }
        } else {
            IconButton(onClick = { currentOnToggleFavorite(channel) }, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = "Favorite",
                    tint = if (isFavorite) Accent else TextMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun PreviewPane(
    channel: Channel?,
    programmes: List<Programme>,
    holder: LivePlayerHolder,
    isFavorite: Boolean,
    isTv: Boolean,
    fillHeight: Boolean = false,
    channelNumber: Int = 0,
    onOpenMultiView: () -> Unit = {},
    onToggleFavorite: (Channel) -> Unit,
    onWatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Pane-local 30s tick (was hoisted to the SplitBrowseHome root, which
    // recomposed header/search/list every 30s while browsing).
    var tickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tickMs = System.currentTimeMillis()
        }
    }
    val (nowProgramme, nextProgramme) = remember(channel?.id, programmes, tickMs) {
        Epg.nowAndNext(programmes, tickMs)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Wide/TV: video takes the remaining height so the info panel below
        // always fits on screen. Portrait: fixed 16:9 box above the list.
        val videoModifier = if (fillHeight) {
            Modifier.fillMaxWidth().weight(1f)
        } else {
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        }
        Box(
            videoModifier
                .clip(RoundedCornerShape(24.dp))
                .background(Color.Black)
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                .clickable(enabled = channel != null) { onWatch() },
        ) {
            val loadedChannel = holder.channel
            val isThisChannel = channel != null && loadedChannel?.id == channel.id
            // Show whatever is actually loaded (keeps the previous channel's
            // video on screen during a switch instead of flashing black).
            val showVideo = holder.player != null && loadedChannel != null
            if (channel == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No channel selected", color = TextMuted, fontSize = 15.sp)
                }
            } else if (showVideo) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            // Keep previous frame visible while the previewed
                            // channel loads instead of flashing black.
                            setKeepContentOnPlayerReset(true)
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        }.also { holder.bindPlayerView(it) }
                    },
                    // Shared-player surface transfer via switchTargetView (see
                    // LivePlayerHolder.bindPlayerView): bare assignment raced
                    // the fullscreen player's binding on preview transitions.
                    update = { view -> holder.bindPlayerView(view) },
                    onRelease = { holder.unbindPlayerView(it) },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ChannelLogoTile(channel, size = if (isTv) 96.dp else 72.dp)
                        Spacer(Modifier.height(8.dp))
                        Text(channel.name, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            // Bottom gradient + LIVE / quality pills.
            Box(
                Modifier.fillMaxWidth().height(64.dp).align(Alignment.BottomCenter)
                    .background(PREVIEW_BOTTOM_GRADIENT),
            )
            Row(
                Modifier.align(Alignment.BottomStart).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp)).background(AccentRed).padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("LIVE PREVIEW", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (channel != null && channel.quality.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Color.Black.copy(alpha = 0.5f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(channel.quality, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (channel != null && !isThisChannel && showVideo) {
                Text(
                    "Loading ${channel.name}...",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp)
                        .clip(RoundedCornerShape(999.dp)).background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            if (isThisChannel && holder.isBuffering && holder.error == null) {
                CircularProgressIndicator(color = Accent, modifier = Modifier.align(Alignment.Center).size(44.dp))
            }
            if (isThisChannel && holder.error != null) {
                Text(
                    "Preview unavailable",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            if (channel == null) {
                Text("Select a channel to preview it here.", color = TextMuted, fontSize = 14.sp)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (channelNumber > 0) {
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp)).background(Accent)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("#$channelNumber", color = Color(0xFF1A1405), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            channel.name,
                            color = TextPrimary,
                            fontSize = if (isTv) 22.sp else 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOf(channel.group, channel.quality).filter { it.isNotBlank() }.joinToString(" · "),
                            color = TextMuted,
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                    GlassPillButton(onClick = { onToggleFavorite(channel) }) {
                        Icon(
                            if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = "Favorite",
                            tint = Accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isFavorite) "Favourited" else "Favourite", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Spacer(Modifier.height(10.dp))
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
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    val span = (nowProgramme.endMs - nowProgramme.startMs).coerceAtLeast(1L)
                    val frac = ((tickMs - nowProgramme.startMs).toFloat() / span).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { frac },
                        color = Accent,
                        trackColor = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                    )
                    if (nextProgramme != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Next · ${Epg.formatTime(nextProgramme.startMs)} — ${nextProgramme.title}",
                            color = TextMuted,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text("No programme guide for this channel right now.", color = TextMuted, fontSize = 13.sp)
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassPillButton(onClick = onWatch, tintColor = Accent) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color(0xFF1A1405), modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Watch full screen", color = Color(0xFF1A1405), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassPillButton(onClick = onOpenMultiView) {
                        Text("2×2 Multi-view", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(12.dp))
                    // Hint only where there is room for it (hidden on narrow phones).
                    if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 400) {
                        Text(
                            if (isTv) "OK opens fullscreen · type a channel number to jump" else "Tap the preview to watch fullscreen",
                            color = TextMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Constant preview scrim (was allocated per PreviewPane recomposition). */
private val PREVIEW_BOTTOM_GRADIENT = Brush.verticalGradient(
    listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
)

private fun digitForKey(key: Key): Char? = when (key) {
    Key.Zero, Key.NumPad0 -> '0'
    Key.One, Key.NumPad1 -> '1'
    Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'
    Key.Four, Key.NumPad4 -> '4'
    Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'
    Key.Seven, Key.NumPad7 -> '7'
    Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    else -> null
}
