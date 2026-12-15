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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dedicated Settings (gear in the home header). Sections:
 * Playlist file (current file, channels-in-file list, saved-playlist
 * library, open/add/restore), Playback (HD enhance, resume-last,
 * background audio, performance mode), Profile (Main/Kids), Appearance,
 * Guide & reminders (guide, keyword alerts, clear reminders), Data
 * (watch history, recordings, EPG cache). Sub-screens: file channel list,
 * saved playlists, channel manager, history, keyword alerts, recordings.
 */
@Composable
fun SettingsScreen(
    channels: List<Channel>,
    isCustom: Boolean,
    accentName: String,
    favoritesCount: Int,
    favorites: Set<String>,
    favoriteOrder: List<String>,
    hiddenIds: Set<String>,
    savedPlaylists: List<SavedPlaylist>,
    activeLibraryId: String?,
    recordings: List<File>,
    history: List<Pair<Long, Channel>>,
    alertKeywords: List<String>,
    profile: String,
    perfMode: String,
    bgAudioEnabled: Boolean,
    resumeEnabled: Boolean,
    enhanceEnabled: Boolean,
    isTv: Boolean,
    onEnhanceChange: (Boolean) -> Unit,
    onResumeChange: (Boolean) -> Unit,
    onBgAudioChange: (Boolean) -> Unit,
    onPerfModeChange: (String) -> Unit,
    onOpenFile: () -> Unit,
    onOpenUrl: () -> Unit,
    onResetBuiltIn: () -> Unit,
    onActivatePlaylist: (SavedPlaylist) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onSaveCurrentPlaylist: (String) -> Unit,
    onToggleHidden: (Channel) -> Unit,
    onMoveFavorite: (Channel, Int) -> Unit,
    onSwitchProfile: (String) -> Unit,
    onSetProfilePin: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenTheme: () -> Unit,
    onClearEpgCache: () -> Unit,
    onClearReminders: () -> Unit,
    onClearHistory: () -> Unit,
    onClearHealthMarks: () -> Unit = {},
    onDeleteRecording: (File) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onAddAlertKeyword: (String) -> Unit,
    onRemoveAlertKeyword: (String) -> Unit,
    onPlayChannel: (Channel) -> Unit,
    onBack: () -> Unit,
) {
    var subScreen by remember { mutableStateOf<String?>(null) }
    var showSaveNameDialog by remember { mutableStateOf(false) }
    var showKeywordDialog by remember { mutableStateOf(false) }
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

    LaunchedEffect(subScreen) { focusDone = false }
    LaunchedEffect(isTv, subScreen) {
        if (isTv) {
            repeat(20) {
                if (focusDone) return@LaunchedEffect
                requestBackFocus()
                delay(700)
            }
        }
    }

    BackHandler {
        if (subScreen != null) {
            subScreen = null
            focusDone = false
        } else {
            onBack()
        }
    }

    val title = when (subScreen) {
        "fileChannels" -> "Channels in current file"
        "savedPlaylists" -> "Saved playlists"
        "manager" -> "Channel manager"
        "history" -> "Watch history"
        "alerts" -> "Keyword alerts"
        "recordings" -> "Recordings"
        else -> "Settings"
    }
    val subtitle = when (subScreen) {
        "fileChannels" -> (if (isCustom) "custom_playlist.m3u" else "telugu_playlist.m3u") +
            " · ${channels.size} channels"
        "savedPlaylists" -> "${savedPlaylists.size} saved · tap to load"
        "manager" -> "Hide channels everywhere · reorder favourites"
        "history" -> "${history.size} watched channels"
        "alerts" -> "Notify me when these words start in the guide"
        "recordings" -> "${recordings.size} recordings"
        else -> "Ganesh Live TV · ${channels.size} channels · $favoritesCount favourites"
    }

    GlassAmbientBackground(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = if (isTv) 28.dp else 16.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassCircleButton(
                    onClick = {
                        if (subScreen != null) {
                            subScreen = null
                            focusDone = false
                        } else {
                            onBack()
                        }
                    },
                    modifier = Modifier.focusRequester(backFocusRequester),
                    size = if (isTv) 50.dp else 48.dp,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = TextPrimary, fontSize = if (isTv) 26.sp else 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(subtitle, color = TextMuted, fontSize = 13.sp, maxLines = 1)
                }
                if (subScreen == "savedPlaylists") {
                    GlassPillButton(onClick = { showSaveNameDialog = true }) {
                        Text("Save current", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (subScreen == "alerts") {
                    GlassPillButton(onClick = { showKeywordDialog = true }) {
                        Text("Add keyword", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (subScreen == "history" && history.isNotEmpty()) {
                    GlassPillButton(onClick = onClearHistory) {
                        Text("Clear", color = AccentRed, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            when (subScreen) {
                "fileChannels" -> FileChannelsList(
                    channels = channels,
                    isTv = isTv,
                    onPlay = { ch -> subScreen = null; onPlayChannel(ch) },
                    modifier = Modifier.fillMaxSize(),
                )
                "savedPlaylists" -> SavedPlaylistsList(
                    playlists = savedPlaylists,
                    isCustom = isCustom,
                    activeLibraryId = activeLibraryId,
                    isTv = isTv,
                    onActivate = { sp -> subScreen = null; onActivatePlaylist(sp) },
                    onDelete = onDeletePlaylist,
                    onActivateBuiltIn = onResetBuiltIn,
                    modifier = Modifier.fillMaxSize(),
                )
                "manager" -> ChannelManagerList(
                    channels = channels,
                    favorites = favorites,
                    favoriteOrder = favoriteOrder,
                    hiddenIds = hiddenIds,
                    isTv = isTv,
                    onToggleHidden = onToggleHidden,
                    onMoveFavorite = onMoveFavorite,
                    onPlay = { ch -> subScreen = null; onPlayChannel(ch) },
                    modifier = Modifier.fillMaxSize(),
                )
                "history" -> HistoryList(
                    history = history,
                    isTv = isTv,
                    onPlay = { ch -> subScreen = null; onPlayChannel(ch) },
                    modifier = Modifier.fillMaxSize(),
                )
                "alerts" -> AlertsList(
                    keywords = alertKeywords,
                    isTv = isTv,
                    onRemove = onRemoveAlertKeyword,
                    modifier = Modifier.fillMaxSize(),
                )
                "recordings" -> RecordingsList(
                    recordings = recordings,
                    isTv = isTv,
                    onDelete = onDeleteRecording,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    SectionTitle("Playlist file")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.FolderOpen,
                            title = if (isCustom) "custom_playlist.m3u" else "telugu_playlist.m3u",
                            subtitle = (if (isCustom) "Your playlist file" else "Built-in playlist") +
                                " · ${channels.size} channels",
                            onClick = { subScreen = "fileChannels" },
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
                            onClick = { subScreen = "fileChannels" },
                        ) {
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.ListAlt,
                            title = "Saved playlists",
                            subtitle = "Your library of loaded files and URLs",
                            onClick = { subScreen = "savedPlaylists" },
                        ) {
                            Text("${savedPlaylists.size}", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(4.dp))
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
                                subtitle = "Remove your file and use the built-in channels",
                                onClick = onResetBuiltIn,
                            )
                        }
                    }

                    SectionTitle("Channels")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.VisibilityOff,
                            title = "Channel manager",
                            subtitle = "Hide channels you don't watch · reorder favourites",
                            onClick = { subScreen = "manager" },
                        ) {
                            if (hiddenIds.isNotEmpty()) {
                                Text("${hiddenIds.size} hidden", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(4.dp))
                            }
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                    }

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
                                colors = switchColors(),
                            )
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.PlayCircleOutline,
                            title = "Resume last channel",
                            subtitle = "Open on the last watched channel at launch",
                            onClick = { onResumeChange(!resumeEnabled) },
                        ) {
                            Switch(
                                checked = resumeEnabled,
                                onCheckedChange = onResumeChange,
                                colors = switchColors(),
                            )
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.Speed,
                            title = "Performance mode",
                            subtitle = "Fast zap response, or stable deep buffering",
                            onClick = { onPerfModeChange(if (perfMode == "stable") "fast" else "stable") },
                        ) {
                            Text(
                                if (perfMode == "stable") "Stable" else "Fast zap",
                                color = Accent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.NotificationsOff,
                            title = "Background audio",
                            subtitle = "Keep channel sound playing after pressing Home",
                            onClick = { onBgAudioChange(!bgAudioEnabled) },
                        ) {
                            Switch(
                                checked = bgAudioEnabled,
                                onCheckedChange = onBgAudioChange,
                                colors = switchColors(),
                            )
                        }
                    }

                    SectionTitle("Profile")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.Star,
                            title = "Profile: ${if (profile == "kids") "Kids" else "Main"}",
                            subtitle = if (profile == "kids") {
                                "Kids channels only · separate favourites (PIN to switch back)"
                            } else {
                                "Switch to Kids profile with its own channels list"
                            },
                            onClick = { onSwitchProfile(if (profile == "kids") "main" else "kids") },
                        ) {
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.NotificationsActive,
                            title = "Set profile PIN",
                            subtitle = "PIN required to leave the Kids profile",
                            onClick = onSetProfilePin,
                        )
                    }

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
                            icon = Icons.Filled.NotificationsActive,
                            title = "Keyword alerts",
                            subtitle = "Get notified when a movie/serial you name starts",
                            onClick = { subScreen = "alerts" },
                        ) {
                            if (alertKeywords.isNotEmpty()) {
                                Text("${alertKeywords.size}", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(4.dp))
                            }
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.NotificationsOff,
                            title = "Clear programme reminders",
                            subtitle = "Remove all reminder bells and alarms",
                            onClick = onClearReminders,
                        )
                    }

                    SectionTitle("Data")
                    SettingsPanel {
                        SettingsRow(
                            icon = Icons.Filled.History,
                            title = "Watch history",
                            subtitle = "Every channel you opened, newest first",
                            onClick = { subScreen = "history" },
                        ) {
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.Videocam,
                            title = "Recordings",
                            subtitle = "Channels recorded from the player",
                            onClick = { subScreen = "recordings" },
                        ) {
                            if (recordings.isNotEmpty()) {
                                Text("${recordings.size}", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(4.dp))
                            }
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.DateRange,
                            title = "Clear guide (EPG) cache",
                            subtitle = "Next launch will download fresh programme data",
                            onClick = onClearEpgCache,
                        )
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.Download,
                            title = "Export backup",
                            subtitle = "Save favourites, hidden channels & settings to a file",
                            onClick = onExportBackup,
                        )
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.Upload,
                            title = "Import backup",
                            subtitle = "Restore favourites & settings from a backup file",
                            onClick = onImportBackup,
                        )
                        PanelDivider()
                        SettingsRow(
                            icon = Icons.Filled.DeleteSweep,
                            title = "Channel health marks",
                            subtitle = "Green/red dots show recent playback results — tap to clear all marks",
                            onClick = onClearHealthMarks,
                        )
                    }
                }
            }
        }
    }

    if (showSaveNameDialog) {
        var nameText by remember { mutableStateOf("") }
        val nameFocus = remember { FocusRequester() }
        LaunchedEffect(isTv) {
            if (isTv) {
                delay(200)
                try { nameFocus.requestFocus() } catch (_: Exception) {}
            }
        }
        AlertDialog(
            onDismissRequest = { showSaveNameDialog = false },
            title = { Text("Save current playlist") },
            text = {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(nameFocus),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveCurrentPlaylist(nameText.trim().ifBlank { "My playlist" })
                    showSaveNameDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveNameDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showKeywordDialog) {
        var kwText by remember { mutableStateOf("") }
        val kwFocus = remember { FocusRequester() }
        LaunchedEffect(isTv) {
            if (isTv) {
                delay(200)
                try { kwFocus.requestFocus() } catch (_: Exception) {}
            }
        }
        AlertDialog(
            onDismissRequest = { showKeywordDialog = false },
            title = { Text("Add keyword alert") },
            text = {
                Column {
                    Text("You'll get a reminder 5 minutes before a matching programme starts.", color = TextMuted, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = kwText,
                        onValueChange = { kwText = it },
                        placeholder = { Text("e.g. Bommarillu") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(kwFocus),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (kwText.isNotBlank()) onAddAlertKeyword(kwText.trim())
                    showKeywordDialog = false
                }) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showKeywordDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = Accent,
    uncheckedThumbColor = TextMuted,
    uncheckedTrackColor = SurfaceHover,
)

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
    val keyboardController = LocalSoftwareKeyboardController.current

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

@Composable
private fun SavedPlaylistsList(
    playlists: List<SavedPlaylist>,
    isCustom: Boolean,
    activeLibraryId: String?,
    isTv: Boolean,
    onActivate: (SavedPlaylist) -> Unit,
    onDelete: (String) -> Unit,
    onActivateBuiltIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focusedBuiltIn by remember { mutableStateOf(false) }
    Column(
        modifier
            .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
            .padding(8.dp),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "builtin") {
                var focused by remember { mutableStateOf(false) }
                val isActive = !isCustom && activeLibraryId == null
                Row(
                    Modifier.fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused; focusedBuiltIn = it.isFocused }
                        .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(16.dp)) else Modifier)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (focused) Accent.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable(onClick = onActivateBuiltIn)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Built-in playlist", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("telugu_playlist.m3u · app default", color = TextMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    if (isActive) {
                        Icon(Icons.Filled.Check, contentDescription = "Active", tint = Accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
            if (playlists.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "No saved playlists yet. Open a file or URL, then tap “Save current” above.",
                        color = TextMuted,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(playlists, key = { it.id }) { sp ->
                var focused by remember(sp.id) { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                        .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(16.dp)) else Modifier)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (focused) Accent.copy(alpha = 0.16f) else Color.Transparent)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Clickable on the text column only, so D-pad Right can
                    // still reach the Delete button beside it.
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onActivate(sp) }) {
                        Text(sp.name, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${if (sp.kind == "URL") "URL" else "File"} · ${sp.count} channels" +
                                if (sp.kind == "URL") " · ${sp.ref}" else "",
                            color = TextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (activeLibraryId == sp.id) {
                        Icon(Icons.Filled.Check, contentDescription = "Active", tint = Accent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    IconButton(onClick = { onDelete(sp.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete playlist", tint = AccentRed, modifier = Modifier.size(21.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelManagerList(
    channels: List<Channel>,
    favorites: Set<String>,
    favoriteOrder: List<String>,
    hiddenIds: Set<String>,
    isTv: Boolean,
    onToggleHidden: (Channel) -> Unit,
    onMoveFavorite: (Channel, Int) -> Unit,
    onPlay: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstEyeRequester = remember { FocusRequester() }
    var focusDone by remember { mutableStateOf(false) }

    fun requestFirst() {
        if (focusDone || !isTv) return
        try {
            firstEyeRequester.requestFocus()
            focusDone = true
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

    Column(
        modifier
            .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
            .padding(8.dp),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(channels, key = { _, ch -> ch.id }, contentType = { _, _ -> "manager-row" }) { index, channel ->
                val isFav = channel.id in favorites
                val isHidden = channel.id in hiddenIds
                var rowFocused by remember(channel.id) { mutableStateOf(false) }
                // NOTE: row is deliberately NOT clickable — the eye/arrow
                // buttons inside it must be reachable by D-pad focus, and a
                // full-width clickable row swallows Right-key focus moves.
                val rowModifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { rowFocused = it.isFocused }
                    .then(if (rowFocused) Modifier.border(2.dp, Accent, RoundedCornerShape(16.dp)) else Modifier)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (rowFocused) Accent.copy(alpha = 0.12f) else Color.Transparent)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${index + 1}",
                        color = if (isHidden) AccentRed else TextMuted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(36.dp),
                        maxLines = 1,
                    )
                    ChannelLogoTile(channel, size = if (isTv) 46.dp else 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            channel.name + if (isHidden) " · Hidden" else "",
                            color = if (isHidden) TextMuted else TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(
                                channel.group.takeIf { it.isNotBlank() },
                                channel.quality.takeIf { it.isNotBlank() },
                                if (isFav) "Favourite" else null,
                            ).joinToString(" · "),
                            color = TextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (isFav) {
                        IconButton(onClick = { onMoveFavorite(channel, -1) }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move favourite up", tint = TextPrimary, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = { onMoveFavorite(channel, 1) }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move favourite down", tint = TextPrimary, modifier = Modifier.size(22.dp))
                        }
                    }
                    IconButton(
                        onClick = { onToggleHidden(channel) },
                        modifier = Modifier
                            .size(44.dp)
                            .then(if (index == 0) Modifier.focusRequester(firstEyeRequester).onPlaced { requestFirst() } else Modifier),
                    ) {
                        Icon(
                            if (isHidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (isHidden) "Unhide channel" else "Hide channel",
                            tint = if (isHidden) AccentRed else TextMuted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryList(
    history: List<Pair<Long, Channel>>,
    isTv: Boolean,
    onPlay: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (history.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("Nothing watched yet — channels you open will appear here.", color = TextMuted, fontSize = 15.sp, modifier = Modifier.padding(24.dp))
        }
        return
    }
    val fmt = remember { SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()) }
    Column(
        modifier
            .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
            .padding(8.dp),
    ) {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(history, key = { idx, _ -> idx }, contentType = { _, _ -> "history-row" }) { _, (ts, channel) ->
                var focused by remember(channel.id, ts) { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                        .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(16.dp)) else Modifier)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (focused) Accent.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onPlay(channel) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChannelLogoTile(channel, size = if (isTv) 46.dp else 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(channel.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(channel.group, color = TextMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    Text(fmt.format(Date(ts)), color = TextMuted, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun AlertsList(
    keywords: List<String>,
    isTv: Boolean,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
            .padding(8.dp),
    ) {
        if (keywords.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No keyword alerts yet. Tap “Add keyword” and name a movie or serial.",
                    color = TextMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(keywords, key = { it }) { kw ->
                    var focused by remember(kw) { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                            .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(16.dp)) else Modifier)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (focused) Accent.copy(alpha = 0.14f) else Color.Transparent)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("“$kw”", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { onRemove(kw) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove keyword", tint = AccentRed, modifier = Modifier.size(21.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingsList(
    recordings: List<File>,
    isTv: Boolean,
    onDelete: (File) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fmt = remember { SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()) }
    Column(
        modifier
            .liquidGlass(RoundedCornerShape(24.dp), elevated = true)
            .padding(8.dp),
    ) {
        if (recordings.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No recordings yet — press the red record button in the player controls.",
                    color = TextMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(recordings, key = { it.absolutePath }) { file ->
                    var focused by remember(file.absolutePath) { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                            .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(16.dp)) else Modifier)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (focused) Accent.copy(alpha = 0.14f) else Color.Transparent)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(file.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${"%.1f".format(file.length() / 1_048_576.0)} MB · ${fmt.format(Date(file.lastModified()))}",
                                color = TextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                        IconButton(onClick = { onDelete(file) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete recording", tint = AccentRed, modifier = Modifier.size(21.dp))
                        }
                    }
                }
            }
        }
    }
}
