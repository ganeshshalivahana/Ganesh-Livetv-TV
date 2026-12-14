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
            onHealthy = {
                healthyIds = store.healthyIds()
                brokenIds = store.brokenIds()
            },
            onBroken = {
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
    val gridFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val railFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var autoFocusDone by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var accentName by remember { mutableStateOf(store.accentName()) }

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

    // On TV, land focus on the first visible channel card (rail if present,
    // else grid) — not the search field, which traps D-pad down keys and
    // pops the keyboard. Retries until the target is composed/attached.
    LaunchedEffect(isTv, channels.isNotEmpty()) {
        if (isTv && channels.isNotEmpty()) {
            repeat(20) {
                if (autoFocusDone) return@LaunchedEffect
                val ok = try {
                    railFocusRequester.requestFocus()
                    true
                } catch (_: Exception) {
                    try {
                        gridFocusRequester.requestFocus()
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                if (ok) {
                    autoFocusDone = true
                    keyboardController?.hide()
                    return@LaunchedEffect
                }
                delay(700)
            }
        }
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
            onPlay = { ch, queue -> play(ch, queue) },
            onOpenGuide = { showGuide = true },
            onOpenTheme = { showThemeDialog = true },
        )
    } else {
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF0D1320), Bg, Color(0xFF090D14))),
        ),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(44.dp))

            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(AccentRed),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.LiveTv, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Ganesh Live TV", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (channels.isEmpty()) "Live channels" else
                            "${channels.size} channels · ${groups.size} groups" +
                                if (isCustom) " · your playlist" else " · built-in playlist",
                        color = TextMuted, fontSize = 13.sp,
                    )
                }
                var paletteFocused by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { showThemeDialog = true },
                    modifier = Modifier
                        .onFocusChanged { paletteFocused = it.isFocused }
                        .then(if (paletteFocused) Modifier.border(2.dp, Accent, CircleShape) else Modifier),
                ) {
                    Icon(Icons.Filled.Palette, contentDescription = "Theme accent", tint = Accent)
                }
                var guideFocused by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { showGuide = true },
                    modifier = Modifier
                        .onFocusChanged { guideFocused = it.isFocused }
                        .then(if (guideFocused) Modifier.border(2.dp, Accent, CircleShape) else Modifier),
                ) {
                    Icon(Icons.Filled.Schedule, contentDescription = "TV Guide", tint = TextPrimary)
                }
            }

            Spacer(Modifier.height(16.dp))

            // Search
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search channels", color = TextMuted) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search", tint = TextMuted) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = TextMuted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SurfaceCard,
                    unfocusedContainerColor = SurfaceCard,
                    focusedBorderColor = OutlineSoft,
                    unfocusedBorderColor = OutlineSoft,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = Accent,
                ),
            )

            Spacer(Modifier.height(10.dp))

            // Import actions
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp), tint = Accent)
                    Spacer(Modifier.width(6.dp))
                    Text("Open .m3u", color = TextPrimary)
                }
                OutlinedButton(
                    onClick = { showUrlDialog = true },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp), tint = Accent)
                    Spacer(Modifier.width(6.dp))
                    Text("Add URL", color = TextPrimary)
                }
                if (isCustom) {
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { File(context.filesDir, CUSTOM_PLAYLIST).delete() }
                            loadBuiltIn()
                            toast("Back to the built-in playlist")
                        }
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp), tint = Accent)
                        Spacer(Modifier.width(4.dp))
                        Text("Built-in", color = Accent)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Group chips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GroupChip(GROUP_ALL, channels.size, selectedGroup == GROUP_ALL) { selectedGroup = GROUP_ALL }
                GroupChip(GROUP_FAVORITES, favorites.size, selectedGroup == GROUP_FAVORITES) { selectedGroup = GROUP_FAVORITES }
                if (recents.isNotEmpty()) {
                    GroupChip(GROUP_RECENT, recents.size, selectedGroup == GROUP_RECENT) { selectedGroup = GROUP_RECENT }
                }
                groups.forEach { group ->
                    GroupChip(group, groupCounts[group] ?: 0, selectedGroup == group) { selectedGroup = group }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "${displayed.size} channel${if (displayed.size == 1) "" else "s"}" +
                    if (selectedGroup == GROUP_ALL) "" else " in $selectedGroup",
                color = TextMuted, fontSize = 13.sp,
            )
            Spacer(Modifier.height(8.dp))

            if (selectedGroup == GROUP_ALL && query.isBlank() && !loading && loadError == null) {
                val byId = channels.associateBy { it.id }
                val continueChannels = recents.mapNotNull { byId[it] }
                if (continueChannels.isNotEmpty()) {
                    RailSection(
                        "Continue Watching",
                        continueChannels,
                        firstItemModifier = Modifier
                            .focusRequester(railFocusRequester)
                            .onPlaced {
                                if (isTv && !autoFocusDone) {
                                    try {
                                        railFocusRequester.requestFocus()
                                        autoFocusDone = true
                                        keyboardController?.hide()
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                    ) { play(it, channels) }
                }
                val favChannels = channels.filter { it.id in favorites }
                if (favChannels.isNotEmpty()) {
                    RailSection("Favorites", favChannels) { play(it, channels) }
                }
            }

            when {
                loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Accent)
                            Spacer(Modifier.height(12.dp))
                            Text("Loading channels…", color = TextMuted)
                        }
                    }
                }
                loadError != null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(loadError!!, color = TextPrimary, fontSize = 16.sp)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { scope.launch { loadBuiltIn() } }) { Text("Retry") }
                        }
                    }
                }
                displayed.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                when {
                                    selectedGroup == GROUP_FAVORITES -> "No favorites yet"
                                    selectedGroup == GROUP_RECENT -> "Nothing watched yet"
                                    query.isNotBlank() -> "No results for “$query”"
                                    else -> "No channels"
                                },
                                color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                when {
                                    selectedGroup == GROUP_FAVORITES -> "Tap the star on any channel to favorite it."
                                    selectedGroup == GROUP_RECENT -> "Channels you play will appear here."
                                    else -> "Try a different search or group."
                                },
                                color = TextMuted, fontSize = 14.sp,
                            )
                            if (query.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                TextButton(onClick = { query = "" }) { Text("Clear search", color = Accent) }
                            }
                        }
                    }
                }
                else -> {
                    val gridCols = if (isTv || LocalConfiguration.current.screenWidthDp >= 720) 4 else 2
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridCols),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(displayed, key = { _, item -> item.id }) { index, channel ->
                            ChannelCard(
                                channel = channel,
                                isFavorite = channel.id in favorites,
                                programmes = epg[channel.id].orEmpty(),
                                healthy = channel.id in healthyIds,
                                broken = channel.id in brokenIds,
                                modifier = if (index == 0) {
                                    Modifier
                                        .focusRequester(gridFocusRequester)
                                        .onPlaced {
                                            if (isTv && !autoFocusDone) {
                                                try {
                                                    gridFocusRequester.requestFocus()
                                                    autoFocusDone = true
                                                    keyboardController?.hide()
                                                } catch (_: Exception) {
                                                }
                                            }
                                        }
                                } else {
                                    Modifier
                                },
                                onToggleFavorite = { toggleFavorite(channel) },
                                onClick = { play(channel, displayed) },
                            )
                        }
                    }
                }
            }
        }

        // Mini-player bar: playback continues while browsing the guide.
        val mini = miniChannel
        if (mini != null && holder.channel?.id == mini.id) {
            val miniNow = Epg.nowAndNext(epg[mini.id].orEmpty(), System.currentTimeMillis()).first
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .clickable { playing = mini },
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChannelLogoTile(mini, size = 44.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            mini.name,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            miniNow?.title ?: mini.group,
                            color = TextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { holder.togglePlay() }) {
                        Icon(
                            if (holder.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Play or pause",
                            tint = Accent,
                        )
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
                        modifier = Modifier.fillMaxWidth(),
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
}

@Composable
private fun GroupChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) Accent else SurfaceCard
    val fg = if (selected) Color(0xFF1A1405) else TextPrimary
    var chipFocused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        modifier = Modifier.clip(RoundedCornerShape(999.dp))
            .onFocusChanged { chipFocused = it.isFocused }
            .then(if (chipFocused) Modifier.border(2.dp, Accent, RoundedCornerShape(999.dp)) else Modifier)
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (label == GROUP_FAVORITES) {
                Icon(
                    if (selected) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(label, color = fg, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            Spacer(Modifier.width(6.dp))
            Text(
                "$count",
                color = if (selected) fg.copy(alpha = 0.75f) else TextMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun RailSection(
    title: String,
    items: List<Channel>,
    firstItemModifier: Modifier = Modifier,
    onClick: (Channel) -> Unit,
) {
    Text(
        title,
        color = TextPrimary,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(items, key = { _, item -> item.id }) { index, ch ->
            var focused by remember(ch.id) { mutableStateOf(false) }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SurfaceCard,
                modifier = Modifier.width(104.dp)
                    .then(if (index == 0) firstItemModifier else Modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(14.dp)) else Modifier)
                    .clickable { onClick(ch) },
            ) {
                Column(Modifier.padding(10.dp)) {
                    ChannelLogoTile(ch, size = 84.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        ch.name,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        minLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun ChannelCard(
    channel: Channel,
    isFavorite: Boolean,
    programmes: List<Programme> = emptyList(),
    healthy: Boolean = false,
    broken: Boolean = false,
    modifier: Modifier = Modifier,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    val (nowProgramme, _) = remember(channel.id, programmes) {
        Epg.nowAndNext(programmes, System.currentTimeMillis())
    }
    var focused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SurfaceCard,
        modifier = modifier
            .clickable(onClick = onClick)
            .onFocusChanged { focused = it.isFocused }
            .then(
                if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(18.dp)) else Modifier,
            ),
    ) {
        Column {
            Box {
                val logo = rememberLogoBitmap(channel.logoUrl)
                Box(
                    Modifier.fillMaxWidth().height(86.dp).padding(10.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Color(0xFFF4F6F9)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (logo != null) {
                        androidx.compose.foundation.Image(
                            bitmap = logo,
                            contentDescription = channel.name,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                        )
                    } else {
                        Text(
                            channel.name.take(1).uppercase(),
                            color = Color(0xFF27334A),
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Box(
                    modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).size(32.dp)
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (isFavorite) Accent else Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (healthy || broken) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(14.dp).size(12.dp)
                            .clip(CircleShape)
                            .background(if (healthy) Color(0xFF3ECF8E) else AccentRed)
                            .border(2.dp, Color.White, CircleShape),
                    )
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    channel.name,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    minLines = 2,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(channel.group, color = TextMuted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis)
                    if (channel.quality.isNotBlank()) {
                        Text(
                            channel.quality,
                            color = Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.background(SurfaceHover, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                if (nowProgramme != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "▶ ${nowProgramme.title} · till ${Epg.formatTime(nowProgramme.endMs)}",
                        color = Accent,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
