package com.ganesh.livetv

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Dedicated Settings screen (gear button in the home header):
 * playlist FILE options (open .m3u, add URL, restore built-in, browse the
 * channels contained in the current file), playback, appearance, guide /
 * reminders and data options. Liquid Glass styling throughout.
 */
@Composable
fun SettingsScreen(
    channels: List<Channel>,
    isCustom: Boolean,
    accentName: String,
    favoritesCount: Int,
    enhanceEnabled: Boolean,
    isTv: Boolean,
    onEnhanceChange: (Boolean) -> Unit,
    onOpenFile: () -> Unit,
    onOpenUrl: () -> Unit,
    onResetBuiltIn: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenTheme: () -> Unit,
    onClearEpgCache: () -> Unit,
    onClearReminders: () -> Unit,
    onPlayChannel: (Channel) -> Unit,
    onBack: () -> Unit,
) {
    var showFileChannels by remember { mutableStateOf(false) }
    val backFocusRequester = remember { FocusRequester() }
    var focusDone by remember { mutableStateOf(false) }

    fun requestBackFocus() {
        if (focusDone) return
        try {
            backFocusRequester.requestFocus()
            focusDone = true
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(isTv, showFileChannels) {
        if (isTv) {
            repeat(20) {
                if (focusDone) return@LaunchedEffect
                requestBackFocus()
                delay(700)
            }
        }
    }

    BackHandler {
        if (showFileChannels) {
            showFileChannels = false
            focusDone = false
        } else {
            onBack()
        }
    }

    GlassAmbientBackground(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (isTv) 28.dp else 16.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassCircleButton(
                    onClick = {
                        if (showFileChannels) {
                            showFileChannels = false
                            focusDone = false
                        } else {
                            onBack()
                        }
                    },
                    modifier = Modifier.focusRequester(backFocusRequester),
                    size = if (isTv) 50.dp else 44.dp,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (showFileChannels) "Channels in current file" else "Settings",
                        color = TextPrimary,
                        fontSize = if (isTv) 26.sp else 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        if (showFileChannels) {
                            (if (isCustom) "custom_playlist.m3u" else "telugu_playlist.m3u") +
                                " · ${channels.size} channels"
                        } else {
                            "Ganesh Live TV · ${channels.size} channels · $favoritesCount favourites"
                        },
                        color = TextMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            if (showFileChannels) {
                FileChannelsList(
                    channels = channels,
                    isTv = isTv,
                    onPlay = { ch ->
                        showFileChannels = false
                        onPlayChannel(ch)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // ---- Playlist file options ----
                    SectionTitle("Playlist file")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.FolderOpen,
                            title = if (isCustom) "custom_playlist.m3u" else "telugu_playlist.m3u",
                            subtitle = (if (isCustom) "Your playlist file" else "Built-in playlist") +
                                " · ${channels.size} channels",
                            onClick = { showFileChannels = true },
                        ) {
                            Text("${channels.size}", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.ListAlt,
                            title = "Channels in current file",
                            subtitle = "Browse every channel stored in this playlist file",
                            onClick = { showFileChannels = true },
                        ) {
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.FolderOpen,
                            title = "Open .m3u file",
                            subtitle = "Load a playlist file from this device",
                            onClick = onOpenFile,
                        )
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.Link,
                            title = "Add playlist from URL",
                            subtitle = "Paste a direct .m3u / .m3u8 link",
                            onClick = onOpenUrl,
                        )
                        if (isCustom) {
                            PanelDivider()
                            SettingsRow(
                                icon = Icons.Filled.Refresh,
                                title = "Restore built-in playlist",
                                subtitle = "Remove your file and use the built-in 106 channels",
                                onClick = onResetBuiltIn,
                            )
                        }
                    }

                    // ---- Playback ----
                    SectionTitle("Playback")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.AutoFixHigh,
                            title = "HD enhance",
                            subtitle = "Upscale + contrast for a sharper picture",
                            onClick = { onEnhanceChange(!enhanceEnabled) },
                        ) {
                            Switch(
                                checked = enhanceEnabled,
                                onCheckedChange = onEnhanceChange,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = Accent,
                                    uncheckedThumbColor = TextMuted,
                                    uncheckedTrackColor = SurfaceHover,
                                ),
                            )
                        }
                    }

                    // ---- Appearance ----
                    SectionTitle("Appearance")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.Palette,
                            title = "Theme accent",
                            subtitle = "$accentName accent colour",
                            onClick = onOpenTheme,
                        ) {
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                    }

                    // ---- Guide & reminders ----
                    SectionTitle("Guide & reminders")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.Schedule,
                            title = "TV Guide",
                            subtitle = "Full programme schedule with search",
                            onClick = onOpenGuide,
                        )
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.NotificationsOff,
                            title = "Clear programme reminders",
                            subtitle = "Remove all reminder bells and alarms",
                            onClick = onClearReminders,
                        )
                    }

                    // ---- Data ----
                    SectionTitle("Data")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.DateRange,
                            title = "Clear guide (EPG) cache",
                            subtitle = "Next launch will download fresh programme data",
                            onClick = onClearEpgCache,
                        )
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.DeleteSweep,
                            title = "Channel health marks",
                            subtitle = "Dead channels are removed from the built-in playlist; green/red dots show recent playback results",
                            onClick = null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        color = Accent,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun SettingsPanel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
            .padding(vertical = 6.dp),
    ) {
        content()
    }
}

@Composable
private fun PanelDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 78.dp)
            .height(1.dp)
            .background(Color.White.copy(alpha = 0.10f)),
    )
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)?,
    trailing: @Composable () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(18.dp)) else Modifier)
            .clip(RoundedCornerShape(18.dp))
            .background(if (focused) Accent.copy(alpha = 0.14f) else Color.Transparent)
            // clickable() itself is focusable; no extra .focusable() (it would swallow Centre).
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .liquidGlass(RoundedCornerShape(14.dp), tintColor = Accent.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(23.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = TextMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        trailing()
    }
}

/** Full channel list contained in the current playlist file. */
@Composable
private fun FileChannelsList(
    channels: List<Channel>,
    isTv: Boolean,
    onPlay: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocusRequester = remember { FocusRequester() }
    var focusDone by remember { mutableStateOf(false) }
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    fun requestFirst() {
        if (focusDone || !isTv) return
        try {
            firstFocusRequester.requestFocus()
            focusDone = true
            keyboardController?.hide()
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(isTv, channels.isNotEmpty()) {
        if (isTv && channels.isNotEmpty()) {
            repeat(20) {
                if (focusDone) return@LaunchedEffect
                requestFirst()
                delay(700)
            }
        }
    }

    if (channels.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("No channels in this file", color = TextMuted, fontSize = 15.sp)
        }
        return
    }

    Column(
        modifier
            .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
            .padding(8.dp),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(channels, key = { _, ch -> ch.id }, contentType = { _, _ -> "file-channel" }) { index, channel ->
                var focused by remember(channel.id) { mutableStateOf(false) }
                val rowModifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isTv && index == 0) {
                            Modifier
                                .focusRequester(firstFocusRequester)
                                .onPlaced { requestFirst() }
                        } else {
                            Modifier
                        },
                    )
                    .onFocusChanged { focused = it.isFocused }
                    .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(16.dp)) else Modifier)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (focused) Accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onPlay(channel) }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${index + 1}",
                        color = if (focused) Accent else TextMuted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(36.dp),
                        maxLines = 1,
                    )
                    ChannelLogoTile(channel, size = if (isTv) 48.dp else 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            channel.name,
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(
                                channel.group.takeIf { it.isNotBlank() },
                                channel.quality.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            color = TextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
