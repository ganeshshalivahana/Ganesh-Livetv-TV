package com.ganesh.livetv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {

    private var externalPlaylistUri by mutableStateOf<Uri?>(null)
    private var pendingOpenChannel by mutableStateOf<String?>(null)
    private var pendingOpenGroup by mutableStateOf<String?>(null)
    private var isTv: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        isTv = detectTv()
        externalPlaylistUri = intent?.data?.takeIf { isPlaylistIntent(intent) }
        readOpenExtras(intent)
        setContent {
            GaneshLiveTvTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density.density,
                        if (isTv) 1.18f else density.fontScale,
                    ),
                ) {
                    GaneshLiveTvApp(
                        externalPlaylistUri = externalPlaylistUri,
                        onExternalPlaylistConsumed = { externalPlaylistUri = null },
                        pendingOpenChannel = pendingOpenChannel,
                        onConsumePendingChannel = { pendingOpenChannel = null },
                        pendingOpenGroup = pendingOpenGroup,
                        onConsumePendingGroup = { pendingOpenGroup = null },
                        isTv = isTv,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isPlaylistIntent(intent)) {
            externalPlaylistUri = intent.data
        }
        readOpenExtras(intent)
    }

    private fun readOpenExtras(intent: Intent?) {
        pendingOpenChannel = intent?.getStringExtra("open_channel")
        pendingOpenGroup = intent?.getStringExtra("open_group")
    }

    private fun detectTv(): Boolean {
        val uiMode = getSystemService(android.app.UiModeManager::class.java)
            ?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        val leanback = packageManager.hasSystemFeature("android.software.leanback")
        return uiMode || leanback
    }

    private fun isPlaylistIntent(intent: Intent): Boolean {
        val data = intent.data ?: return false
        val scheme = data.scheme?.lowercase()
        if (scheme == "http" || scheme == "https") {
            val path = data.path?.lowercase().orEmpty()
            return path.endsWith(".m3u") || path.endsWith(".m3u8") || path.endsWith(".txt")
        }
        return scheme == "content" || scheme == "file"
    }
}

private const val GROUP_ALL = "All"
private const val GROUP_FAVORITES = "Favorites"
private const val GROUP_RECENT = "Recent"
private const val CUSTOM_PLAYLIST = "custom_playlist.m3u"
private const val MAX_PLAYLIST_BYTES = 5 * 1024 * 1024

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun GaneshLiveTvApp(
    externalPlaylistUri: Uri?,
    onExternalPlaylistConsumed: () -> Unit,
    pendingOpenChannel: String? = null,
    onConsumePendingChannel: () -> Unit = {},
    pendingOpenGroup: String? = null,
    onConsumePendingGroup: () -> Unit = {},
    isTv: Boolean = false,
) {
    val context = LocalContext.current
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val store = remember { Store(context) }
    val scope = rememberCoroutineScope()

    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isCustom by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(store.favorites()) }
    var recents by remember { mutableStateOf(store.recents()) }
    var enhanceEnabled by remember { mutableStateOf(store.enhanceEnabled()) }
    var epg by remember { mutableStateOf<Map<String, List<Programme>>>(emptyMap()) }
    var healthyIds by remember { mutableStateOf(store.healthyIds()) }
    var brokenIds by remember { mutableStateOf(store.brokenIds()) }
    var miniChannel by remember { mutableStateOf<Channel?>(null) }

    // Shared player: survives guide<->player navigation so the mini-player works.
    val holder = remember {
        LivePlayerHolder(
            context,
            store,
            onHealthy = { id ->
                store.markHealthy(id)
                healthyIds = store.healthyIds()
                brokenIds = store.brokenIds()
            },
            onBroken = { id ->
                store.markBroken(id)
                healthyIds = store.healthyIds()
                brokenIds = store.brokenIds()
            },
            onEnhanceDropped = { enhanceEnabled = false },
        )
    }
    DisposableEffect(holder) {
        onDispose { holder.stop() }
    }

    var query by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf(GROUP_ALL) }
    var playing by remember { mutableStateOf<Channel?>(null) }
    var playQueue by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var accentName by remember { mutableStateOf(store.accentName()) }
    var remindersTick by remember { mutableStateOf(0) }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    suspend fun adoptPlaylist(text: String, label: String, persist: Boolean) {
        val parsed = M3uParser.parse(text)
        if (parsed.isEmpty()) {
            throw IllegalArgumentException("No channels found in that playlist.")
        }
        withContext(Dispatchers.IO) {
            if (persist) {
                File(context.filesDir, CUSTOM_PLAYLIST).writeText(text)
            }
        }
        channels = parsed
        isCustom = persist
        loadError = null
        if (selectedGroup != GROUP_ALL && parsed.none { it.group == selectedGroup }) {
            selectedGroup = GROUP_ALL
        }
        toast("$label: ${parsed.size} channels loaded")
    }

    suspend fun loadBuiltIn() {
        loading = true
        try {
            val custom = File(context.filesDir, CUSTOM_PLAYLIST)
            val text = withContext(Dispatchers.IO) {
                if (custom.isFile && custom.length() in 1..MAX_PLAYLIST_BYTES.toLong()) {
                    custom.readText()
                } else {
                    context.assets.open("playlists/telugu_playlist.m3u").bufferedReader().readText()
                }
            }
            val parsed = M3uParser.parse(text)
            channels = parsed
            isCustom = custom.isFile
            loadError = if (parsed.isEmpty()) "The playlist contains no channels." else null
        } catch (e: Exception) {
            loadError = e.message ?: "Couldn't load the playlist."
        } finally {
            loading = false
        }
    }

    suspend fun loadFromUri(uri: Uri) {
        loading = true
        try {
            val text = withContext(Dispatchers.IO) {
                val raw = if (uri.scheme == "http" || uri.scheme == "https") {
                    fetchUrlText(uri.toString())
                        ?: throw IllegalArgumentException("Couldn't download that playlist URL.")
                } else {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_PLAYLIST_BYTES) {
                                throw IllegalArgumentException("Playlist is larger than 5 MB.")
                            }
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    } ?: throw IllegalArgumentException("Couldn't open that file.")
                    bytes.toString(Charsets.UTF_8)
                }
                raw
            }
            // A single stream URL opened with the app becomes a one-channel playlist.
            val parsed = M3uParser.parse(text)
            if (parsed.isEmpty()) {
                val looksLikeStream = uri.toString().contains(".m3u8", ignoreCase = true)
                if (looksLikeStream) {
                    val name = uri.lastPathSegment?.substringBeforeLast('.') ?: "Stream"
                    channels = listOf(
                        Channel(
                            id = "ext-${uri.hashCode()}",
                            name = name.replace('_', ' ').trim().ifBlank { "Stream" },
                            logoUrl = null,
                            group = "General",
                            url = uri.toString(),
                        ),
                    )
                    isCustom = false
                    loadError = null
                    return
                }
                throw IllegalArgumentException("No channels found in that playlist.")
            }
            adoptPlaylist(text, "Playlist", persist = true)
        } catch (e: Exception) {
            toast(e.message ?: "Couldn't load that playlist.")
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        Accent = AccentPacks.firstOrNull { it.first == accentName }?.second ?: Accent
        loadBuiltIn()
    }

    // EPG: show cache instantly; refresh (download+parse) deferred on TV so
    // first navigation/playback on slow boxes isn't fighting the parser.
    LaunchedEffect(channels) {
        if (channels.isEmpty()) return@LaunchedEffect
        val cached = withContext(Dispatchers.IO) { Epg.loadCached(context) }
        if (cached.isNotEmpty()) epg = cached
        if (isTv) delay(20_000)
        val loaded = withContext(Dispatchers.IO) { Epg.load(context, channels) }
        if (loaded.isNotEmpty()) epg = loaded
    }

    LaunchedEffect(externalPlaylistUri) {
        val uri = externalPlaylistUri ?: return@LaunchedEffect
        loadFromUri(uri)
        onExternalPlaylistConsumed()
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch { loadFromUri(uri) }
        }
    }

    fun play(channel: Channel, queue: List<Channel>) {
        keyboardController?.hide()
        miniChannel = null
        playQueue = queue.ifEmpty { channels }
        playing = channel
        recents = store.pushRecent(channel.id)
    }

    fun refreshFavoritesWidget() {
        val names = channels.filter { it.id in favorites }.take(6).map { it.name }
        store.setWidgetNames(names)
        try {
            val mgr = android.appwidget.AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(
                android.content.ComponentName(context, FavoritesWidgetProvider::class.java),
            )
            if (ids.isNotEmpty()) {
                val update = Intent(context, FavoritesWidgetProvider::class.java).apply {
                    action = android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                context.sendBroadcast(update)
            }
        } catch (_: Exception) {
        }
    }

    fun toggleFavorite(channel: Channel) {
        favorites = store.setFavorite(channel.id, channel.id !in favorites)
        refreshFavoritesWidget()
    }

    fun toggleProgrammeReminder(channel: Channel, programme: Programme) {
        val key = store.reminderKey(channel.id, programme.startMs, programme.title)
        if (key in store.reminders()) {
            store.setReminder(key, false)
            ReminderScheduler.cancel(context, channel.id, channel.name, programme.title, programme.startMs)
        } else {
            store.setReminder(key, true)
            ReminderScheduler.schedule(context, channel.id, channel.name, programme.title, programme.startMs)
        }
        remindersTick++
    }

    fun clearAllReminders() {
        val byId = channels.associateBy { it.id }
        store.reminders().forEach { key ->
            val parts = key.split("|", limit = 3)
            if (parts.size == 3) {
                val startMs = parts[1].toLongOrNull() ?: return@forEach
                val title = Uri.decode(parts[2])
                val chName = byId[parts[0]]?.name ?: parts[0]
                ReminderScheduler.cancel(context, parts[0], chName, title, startMs)
            }
        }
        store.clearReminders()
        remindersTick++
    }

    // Deep links from shortcuts / widgets / reminders.
    LaunchedEffect(channels, pendingOpenChannel) {
        val id = pendingOpenChannel ?: return@LaunchedEffect
        channels.firstOrNull { it.id == id }?.let { play(it, channels) }
        onConsumePendingChannel()
    }
    LaunchedEffect(pendingOpenGroup) {
        val group = pendingOpenGroup ?: return@LaunchedEffect
        selectedGroup = group
        onConsumePendingGroup()
    }

    val groups = remember(channels) { channels.map { it.group }.distinct() }
    val groupCounts = remember(channels) { channels.groupingBy { it.group }.eachCount() }

    val displayed = remember(channels, selectedGroup, query, favorites, recents) {
        val byId = channels.associateBy { it.id }
        val base = when (selectedGroup) {
            GROUP_ALL -> channels
            GROUP_FAVORITES -> channels.filter { it.id in favorites }
            GROUP_RECENT -> recents.mapNotNull { byId[it] }
            else -> channels.filter { it.group == selectedGroup }
        }
        val q = query.trim()
        if (q.isEmpty()) base else base.filter {
            it.name.contains(q, ignoreCase = true) || it.group.contains(q, ignoreCase = true)
        }
    }

    val reminderKeysNow = remember(remindersTick) { store.reminders() }
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Theme accent") },
            text = {
                Column {
                    AccentPacks.forEach { (name, color) ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    Accent = color
                                    accentName = name
                                    store.setAccentName(name)
                                    showThemeDialog = false
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(22.dp).clip(CircleShape).background(color),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                name,
                                color = TextPrimary,
                                fontSize = 15.sp,
                                modifier = Modifier.weight(1f),
                            )
                            if (accentName == name) {
                                Text("✓", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("Close") }
            },
        )
    }

    if (showUrlDialog) {
        var urlText by remember { mutableStateOf("") }
        val urlFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
        LaunchedEffect(showUrlDialog) {
            if (showUrlDialog && isTv) {
                delay(200)
                try {
                    urlFocusRequester.requestFocus()
                } catch (_: Exception) {
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("Load playlist from URL") },
            text = {
                Column {
                    Text("Paste a direct .m3u / .m3u8 link. It replaces the current playlist (saved on this device).", color = TextMuted, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        placeholder = { Text("https://example.com/playlist.m3u") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth().focusRequester(urlFocusRequester),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val raw = urlText.trim()
                        showUrlDialog = false
                        if (raw.isBlank()) return@TextButton
                        val uri = Uri.parse(raw)
                        if (uri.scheme != "http" && uri.scheme != "https") {
                            toast("Enter an http(s) URL.")
                            return@TextButton
                        }
                        scope.launch { loadFromUri(uri) }
                    },
                ) { Text("Load") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("Cancel") }
            },
        )
    }

    val currentPlaying = playing
    if (currentPlaying != null) {
        // If the playlist changed under the player, fall back to the same-id channel.
        val resolved = channels.firstOrNull { it.id == currentPlaying.id } ?: currentPlaying
        PlayerScreen(
            channel = resolved,
            queue = playQueue.ifEmpty { listOf(resolved) },
            isFavorite = resolved.id in favorites,
            onToggleFavorite = { toggleFavorite(it) },
            enhanceEnabled = enhanceEnabled,
            onEnhanceChange = { v ->
                enhanceEnabled = v
                store.setEnhanceEnabled(v)
            },
            onChannelChange = { play(it, playQueue) },
            epgProgrammes = epg[resolved.id].orEmpty(),
            reminderKeys = reminderKeysNow,
            onToggleReminder = ::toggleProgrammeReminder,
            holder = holder,
            isTv = isTv,
            allChannels = channels,
            onExitPlayer = {
                holder.stop()
                miniChannel = null
                playing = null
            },
            onBack = {
                // Back from player keeps playback going in the mini-player bar.
                miniChannel = resolved
                playing = null
            },
        )
        return
    }

    if (showGuide) {
        GuideScreen(
            channels = channels,
            epg = epg,
            store = store,
            onBack = { showGuide = false },
            onPlay = { ch ->
                showGuide = false
                play(ch, channels)
            },
        )
        return
    }

    if (showSettings) {
        SettingsScreen(
            channels = channels,
            isCustom = isCustom,
            accentName = accentName,
            favoritesCount = favorites.size,
            enhanceEnabled = enhanceEnabled,
            isTv = isTv,
            onEnhanceChange = { v ->
                enhanceEnabled = v
                store.setEnhanceEnabled(v)
                holder.setEnhance(v)
            },
            onOpenFile = { filePicker.launch(arrayOf("*/*")) },
            onOpenUrl = { showUrlDialog = true },
            onResetBuiltIn = {
                scope.launch {
                    withContext(Dispatchers.IO) { File(context.filesDir, CUSTOM_PLAYLIST).delete() }
                    loadBuiltIn()
                    toast("Back to the built-in playlist")
                }
            },
            onOpenGuide = {
                showSettings = false
                showGuide = true
            },
            onOpenTheme = { showThemeDialog = true },
            onClearEpgCache = {
                scope.launch {
                    withContext(Dispatchers.IO) { File(context.filesDir, "epg_cache.tsv").delete() }
                    toast("Guide cache cleared - it will reload")
                }
            },
            onClearReminders = {
                clearAllReminders()
                toast("All programme reminders cleared")
            },
            onPlayChannel = { ch ->
                showSettings = false
                play(ch, channels)
            },
            onBack = { showSettings = false },
        )
        return
    }

    BackHandler(enabled = query.isNotEmpty()) { query = "" }

    if (isTv) {
        TvHomeScreen(
            channels = channels,
            groups = groups,
            groupCounts = groupCounts,
            selectedGroup = selectedGroup,
            onGroupChange = { selectedGroup = it },
            favorites = favorites,
            healthyIds = healthyIds,
            brokenIds = brokenIds,
            recents = recents,
            epg = epg,
            holder = holder,
            onPlay = { ch, queue -> play(ch, queue) },
            onOpenGuide = { showGuide = true },
            onOpenTheme = { showThemeDialog = true },
            onOpenSettings = { showSettings = true },
            onToggleFavorite = { toggleFavorite(it) },
        )

    } else {
    Box(Modifier.fillMaxSize()) {
        when {
            loading -> {
                GlassAmbientBackground(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Accent)
                            Spacer(Modifier.height(12.dp))
                            Text("Loading channels\u2026", color = TextMuted)
                        }
                    }
                }
            }
            loadError != null -> {
                GlassAmbientBackground(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(loadError!!, color = TextPrimary, fontSize = 16.sp)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { scope.launch { loadBuiltIn() } }) { Text("Retry") }
                        }
                    }
                }
            }
            else -> {
                SplitBrowseHome(
                    listChannels = displayed,
                    allChannels = channels,
                    epg = epg,
                    favorites = favorites,
                    healthyIds = healthyIds,
                    brokenIds = brokenIds,
                    holder = holder,
                    isTv = false,
                    subtitle = if (channels.isEmpty()) "Live channels" else "${channels.size} channels \u00b7 ${groups.size} groups" + if (isCustom) " \u00b7 your playlist" else " \u00b7 built-in playlist",
                    searchEnabled = true,
                    query = query,
                    onQueryChange = { query = it },
                    onToggleFavorite = { toggleFavorite(it) },
                    onWatch = { ch, queue -> play(ch, queue) },
                    onOpenGuide = { showGuide = true },
                    onOpenTheme = { showThemeDialog = true },
                    onOpenSettings = { showSettings = true },
                )
            }
        }

        // Mini-player bar: playback continues while browsing.
        val mini = miniChannel
        if (mini != null && holder.channel?.id == mini.id) {
            val miniNow = Epg.nowAndNext(epg[mini.id].orEmpty(), System.currentTimeMillis()).first
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .liquidGlass(RoundedCornerShape(20.dp), elevated = true)
                    .clickable { playing = mini }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelLogoTile(mini, size = 44.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(mini.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(miniNow?.title ?: mini.group, color = TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { holder.togglePlay() }) {
                    Icon(if (holder.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = "Play or pause", tint = Accent)
                }
                IconButton(onClick = {
                    holder.stop()
                    miniChannel = null
                }) {
                    Icon(Icons.Filled.Close, contentDescription = "Stop", tint = TextMuted)
                }
            }
        }
    }
    }
}

/** Downloads a playlist from an http(s) URL (5 MB cap). Runs on IO at call sites. */
private fun fetchUrlText(urlStr: String): String? {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 15_000
        instanceFollowRedirects = true
        setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36",
        )
    }
    if (conn.responseCode !in 200..299) {
        conn.disconnect()
        return null
    }
    return conn.inputStream.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_PLAYLIST_BYTES) return null
            out.write(buf, 0, n)
        }
        out.toByteArray().toString(Charsets.UTF_8)
    }
}
