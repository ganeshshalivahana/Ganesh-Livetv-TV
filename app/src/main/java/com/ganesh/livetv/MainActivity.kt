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
    private var pendingSearchQuery by mutableStateOf<String?>(null)
    private var isTv: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        isTv = detectTv()
        externalPlaylistUri = intent?.data?.takeIf { isPlaylistIntent(intent) }
        readOpenExtras(intent)
        readSearchIntent(intent)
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
                        pendingSearchQuery = pendingSearchQuery,
                        onConsumeSearch = { pendingSearchQuery = null },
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
        readSearchIntent(intent)
    }

    private fun readOpenExtras(intent: Intent?) {
        pendingOpenChannel = intent?.getStringExtra("open_channel")
        pendingOpenGroup = intent?.getStringExtra("open_group")
    }

    /** Voice/TV search ("Gemini TV", search intent): resolve to a channel in the app. */
    private fun readSearchIntent(intent: Intent?) {
        val fromSearch = intent?.getStringExtra(android.app.SearchManager.QUERY)
        val fromVoice = intent?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        val q = (fromSearch ?: fromVoice ?: intent?.getStringExtra("query"))?.trim()
        if (!q.isNullOrBlank()) pendingSearchQuery = q
    }

    override fun onPause() {
        super.onPause()
        val holder = PlaybackBridge.holder ?: return
        if (isInPictureInPictureMode) return // PiP video keeps playing by design
        if (PlaybackBridge.store?.bgAudioEnabled() == true && holder.isPlaying) {
            // Background audio explicitly enabled in Settings: keep sound via service.
            PlaybackService.start(this)
        } else {
            // Default: silence playback when leaving the app; resumed on return.
            holder.pauseForBackground()
        }
    }

    override fun onResume() {
        super.onResume()
        if (PlaybackBridge.store?.bgAudioEnabled() != true) {
            PlaybackBridge.holder?.resumeFromBackground()
        }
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
    pendingSearchQuery: String? = null,
    onConsumeSearch: () -> Unit = {},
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
    var profile by remember { mutableStateOf(store.profile()) }
    var favorites by remember { mutableStateOf(store.favoritesFor(store.profile())) }
    var recents by remember { mutableStateOf(store.recentsFor(store.profile())) }
    var hiddenIds by remember { mutableStateOf(store.hiddenIds()) }
    var favoriteOrder by remember { mutableStateOf(store.favoriteOrder()) }
    var savedPlaylistsState by remember { mutableStateOf(store.savedPlaylists()) }
    var activeLibraryIdState by remember { mutableStateOf(store.activeLibraryId()) }
    var alertKeywordsState by remember { mutableStateOf(store.alertKeywords()) }
    var historyTick by remember { mutableStateOf(0) }
    var resumedDone by remember { mutableStateOf(false) }
    var showWelcome by remember { mutableStateOf(!store.welcomed()) }
    var showPinDialog by remember { mutableStateOf(false) }
    var pinMode by remember { mutableStateOf("enter") }
    var pinText by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }
    var enhanceEnabled by remember { mutableStateOf(store.enhanceEnabled()) }
    var perfModeState by remember { mutableStateOf(store.perfMode()) }
    var bgAudioState by remember { mutableStateOf(store.bgAudioEnabled()) }
    var resumeState by remember { mutableStateOf(store.resumeEnabled()) }
    var epg by remember { mutableStateOf<Map<String, List<Programme>>>(emptyMap()) }
    var healthyIds by remember { mutableStateOf(store.healthyIds()) }
    var brokenIds by remember { mutableStateOf(store.brokenIds()) }
    var miniChannel by remember { mutableStateOf<Channel?>(null) }

    // Channels actually shown everywhere: hidden ones removed, Kids profile
    // filtered to kids channels. Digit numbers follow this list.
    val visibleChannels = remember(channels, hiddenIds, profile) {
        val base = channels.filter { it.id !in hiddenIds }
        if (profile == "kids") base.filter { isKidsChannel(it) } else base
    }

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
    androidx.compose.runtime.SideEffect {
        PlaybackBridge.holder = holder
        PlaybackBridge.store = store
    }
    LaunchedEffect(profile) {
        favorites = store.favoritesFor(profile)
        recents = store.recentsFor(profile)
    }

    var query by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf(GROUP_ALL) }
    var playing by remember { mutableStateOf<Channel?>(null) }
    var playQueue by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showMultiView by remember { mutableStateOf(false) }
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
            // Parse on IO too: a multi-MB imported playlist must not block the UI thread.
            val parsed = withContext(Dispatchers.IO) {
                val text = if (custom.isFile && custom.length() in 1..MAX_PLAYLIST_BYTES.toLong()) {
                    custom.readText()
                } else {
                    context.assets.open("playlists/telugu_playlist.m3u").bufferedReader().readText()
                }
                M3uParser.parse(text)
            }
            channels = parsed
            isCustom = custom.isFile
            loadError = if (parsed.isEmpty()) "The playlist contains no channels." else null
        } catch (e: Exception) {
            loadError = e.message ?: "Couldn't load the playlist."
        } finally {
            loading = false
        }
    }

    fun registerLoadedPlaylist(kind: String, name: String, sourceRef: String, text: String, count: Int) {
        scope.launch {
            val entryId = System.currentTimeMillis().toString()
            val ref = if (kind == "URL") {
                sourceRef
            } else {
                withContext(Dispatchers.IO) {
                    val dir = File(context.filesDir, "playlists").apply { mkdirs() }
                    val fn = "$entryId.m3u"
                    File(dir, fn).writeText(text)
                    fn
                }
            }
            val sp = SavedPlaylist(entryId, name, kind, ref, count)
            savedPlaylistsState = store.addSavedPlaylist(sp)
            store.setActiveLibraryId(entryId)
            activeLibraryIdState = entryId
        }
    }

    suspend fun loadFromUri(uri: Uri, libraryKind: String? = null, libraryName: String? = null): String? {
        loading = true
        return try {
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
                    return null
                }
                throw IllegalArgumentException("No channels found in that playlist.")
            }
            adoptPlaylist(text, "Playlist", persist = true)
            if (libraryKind != null) {
                registerLoadedPlaylist(libraryKind, libraryName ?: "Playlist", uri.toString(), text, parsed.size)
            } else {
                store.setActiveLibraryId(null)
                activeLibraryIdState = null
            }
            text
        } catch (e: Exception) {
            toast(e.message ?: "Couldn't load that playlist.")
            null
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
            val name = uri.lastPathSegment?.substringBeforeLast('.')?.replace('_', ' ')?.trim()
                ?.ifBlank { null } ?: "Playlist file"
            scope.launch { loadFromUri(uri, "FILE", name) }
        }
    }

    fun play(channel: Channel, queue: List<Channel>) {
        keyboardController?.hide()
        miniChannel = null
        playQueue = queue.ifEmpty { visibleChannels }
        playing = channel
        recents = store.pushRecentFor(channel.id, profile)
        store.pushHistory(channel.id)
        historyTick++
        store.setLastChannelId(channel.id)
    }

    // Voice/TV search: spoken or searched channel name opens that channel.
    LaunchedEffect(channels, pendingSearchQuery) {
        val q = pendingSearchQuery ?: return@LaunchedEffect
        if (channels.isEmpty()) return@LaunchedEffect
        onConsumeSearch()
        val match = findChannelByQuery(q, visibleChannels) ?: findChannelByQuery(q, channels)
        if (match != null) {
            resumedDone = true
            play(match, visibleChannels)
        } else {
            toast("No channel found for \u201c$q\u201d")
        }
    }

    // Resume last watched channel on launch (Settings toggle).
    LaunchedEffect(channels, pendingSearchQuery, showWelcome) {
        if (channels.isEmpty() || resumedDone || showWelcome) return@LaunchedEffect
        if (pendingSearchQuery != null) return@LaunchedEffect
        resumedDone = true
        if (store.resumeEnabled()) {
            val target = visibleChannels.firstOrNull { it.id == store.lastChannelId() }
            if (target != null) play(target, visibleChannels)
        }
    }

    // Keyword alerts: schedule a reminder for matching future programmes.
    LaunchedEffect(epg, channels) {
        val kws = store.alertKeywords()
        if (kws.isEmpty() || epg.isEmpty() || channels.isEmpty()) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val already = store.alertedKeys()
        val fresh = mutableListOf<String>()
        for (ch in channels) {
            for (prog in epg[ch.id].orEmpty()) {
                if (prog.startMs <= now + 5 * 60_000L) continue
                val hit = kws.firstOrNull { prog.title.contains(it, ignoreCase = true) } ?: continue
                val key = "${ch.id}|${prog.startMs}|$hit"
                if (key in already || key in fresh) continue
                fresh += key
                ReminderScheduler.schedule(context, ch.id, ch.name, prog.title, prog.startMs)
            }
        }
        if (fresh.isNotEmpty()) store.markAlerted(fresh)
    }


    fun refreshFavoritesWidget() {
        val ordered = (favoriteOrder + favorites.toList()).distinct()
        val names = channels.filter { it.id in favorites }
            .sortedBy { ordered.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
            .take(6).map { it.name }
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
        val makingFav = channel.id !in favorites
        favorites = store.setFavoriteFor(channel.id, makingFav, profile)
        favoriteOrder = if (makingFav) {
            if (channel.id in favoriteOrder) favoriteOrder else favoriteOrder + channel.id
        } else {
            favoriteOrder - channel.id
        }
        store.saveFavoriteOrder(favoriteOrder)
        refreshFavoritesWidget()
    }

    fun toggleHidden(channel: Channel) {
        hiddenIds = store.setHidden(channel.id, channel.id !in hiddenIds)
    }

    fun moveFavorite(channel: Channel, dir: Int) {
        val ordered = (favoriteOrder + favorites.toList()).distinct().filter { it in favorites }.toMutableList()
        val idx = ordered.indexOf(channel.id)
        val target = idx + dir
        if (idx < 0 || target !in ordered.indices) return
        val tmp = ordered[idx]
        ordered[idx] = ordered[target]
        ordered[target] = tmp
        favoriteOrder = ordered
        store.saveFavoriteOrder(ordered)
        refreshFavoritesWidget()
    }

    fun applyProfile(target: String) {
        store.setProfile(target)
        profile = target
    }

    fun switchProfile(target: String) {
        if (target == profile) return
        if (target == "main" && profile == "kids" && store.hasPin()) {
            pinMode = "enter"
            pinText = ""
            pinError = false
            showPinDialog = true
            return
        }
        applyProfile(target)
    }

    fun activateSavedPlaylist(sp: SavedPlaylist) {
        scope.launch {
            if (sp.kind == "URL") {
                loadFromUri(Uri.parse(sp.ref))
                store.setActiveLibraryId(sp.id)
                activeLibraryIdState = sp.id
            } else {
                val ok = withContext(Dispatchers.IO) {
                    val f = File(File(context.filesDir, "playlists"), sp.ref)
                    if (f.isFile) {
                        adoptPlaylist(f.readText(), sp.name, persist = true)
                        true
                    } else false
                }
                if (ok) {
                    store.setActiveLibraryId(sp.id)
                    activeLibraryIdState = sp.id
                } else {
                    toast("Saved playlist file missing")
                }
            }
        }
    }

    fun deleteSavedPlaylist(id: String) {
        val sp = savedPlaylistsState.firstOrNull { it.id == id }
        savedPlaylistsState = store.removeSavedPlaylist(id)
        if (sp != null && sp.kind == "FILE") {
            scope.launch {
                withContext(Dispatchers.IO) {
                    File(File(context.filesDir, "playlists"), sp.ref).delete()
                }
            }
        }
        if (activeLibraryIdState == id) {
            store.setActiveLibraryId(null)
            activeLibraryIdState = null
        }
        toast("Playlist removed")
    }

    fun saveCurrentPlaylistAs(name: String) {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                if (isCustom) {
                    File(context.filesDir, CUSTOM_PLAYLIST).readText()
                } else {
                    context.assets.open("playlists/telugu_playlist.m3u").bufferedReader().readText()
                }
            }
            registerLoadedPlaylist("FILE", name, "", text, channels.size)
            toast("Saved “$name”")
        }
    }

    fun buildBackupJson(): String {
        val root = org.json.JSONObject()
        root.put("app", "ganesh-livetv")
        root.put("version", 1)
        root.put("favorites_main", org.json.JSONArray(store.favoritesFor("main").toList()))
        root.put("favorites_kids", org.json.JSONArray(store.favoritesFor("kids").toList()))
        root.put("favorite_order", org.json.JSONArray(store.favoriteOrder()))
        root.put("hidden", org.json.JSONArray(store.hiddenIds().toList()))
        root.put("accent", store.accentName())
        root.put("enhance", store.enhanceEnabled())
        root.put("resume", store.resumeEnabled())
        root.put("perf", store.perfMode())
        root.put("bg_audio", store.bgAudioEnabled())
        root.put("profile", store.profile())
        root.put("last_channel", store.lastChannelId() ?: "")
        val pls = org.json.JSONArray()
        store.savedPlaylists().filter { it.kind == "URL" }.forEach { sp ->
            pls.put(org.json.JSONObject()
                .put("name", sp.name).put("kind", sp.kind).put("ref", sp.ref).put("count", sp.count))
        }
        root.put("saved_url_playlists", pls)
        return root.toString(2)
    }

    fun applyBackupJson(text: String): Boolean {
        return try {
            val root = org.json.JSONObject(text)
            if (root.optString("app") != "ganesh-livetv") return false
            fun arr(name: String): List<String> {
                val a = root.optJSONArray(name) ?: return emptyList()
                return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
            }
            store.replaceFavorites("main", arr("favorites_main").take(1000))
            store.replaceFavorites("kids", arr("favorites_kids").take(1000))
            store.saveFavoriteOrder(arr("favorite_order").take(1000))
            store.replaceHidden(arr("hidden").take(1000))
            if (root.has("accent")) store.setAccentName(root.optString("accent"))
            if (root.has("enhance")) store.setEnhanceEnabled(root.optBoolean("enhance"))
            if (root.has("resume")) store.setResumeEnabled(root.optBoolean("resume"))
            if (root.has("perf")) store.setPerfMode(root.optString("perf", "fast"))
            if (root.has("bg_audio")) store.setBgAudioEnabled(root.optBoolean("bg_audio"))
            if (root.has("last_channel")) store.setLastChannelId(root.optString("last_channel").takeIf { it.isNotBlank() })
            val pls = root.optJSONArray("saved_url_playlists")
            if (pls != null) {
                val restored = (0 until minOf(pls.length(), 50)).mapNotNull { i ->
                    val o = pls.optJSONObject(i) ?: return@mapNotNull null
                    val ref = o.optString("ref")
                    SavedPlaylist(
                        id = System.currentTimeMillis().toString() + "_" + i,
                        name = o.optString("name", "Playlist"),
                        kind = "URL",
                        ref = ref,
                        count = o.optInt("count", 0).coerceIn(0, 100_000),
                    ).takeIf { it.ref.startsWith("http://") || it.ref.startsWith("https://") }
                }
                val existingFiles = store.savedPlaylists().filter { it.kind == "FILE" }
                store.savePlaylists(existingFiles + restored)
            }
            // Refresh in-memory state.
            favorites = store.favoritesFor(profile)
            hiddenIds = store.hiddenIds()
            favoriteOrder = store.favoriteOrder()
            savedPlaylistsState = store.savedPlaylists()
            enhanceEnabled = store.enhanceEnabled()
            accentName = store.accentName()
            Accent = AccentPacks.firstOrNull { it.first == accentName }?.second ?: Accent
            true
        } catch (_: Exception) {
            false
        }
    }

    // Backup export/import (Settings > Data).
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(buildBackupJson().toByteArray()) }
                }
                toast("Backup exported")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
                    text?.let { applyBackupJson(it) } ?: false
                }
                toast(if (ok) "Backup imported" else "Invalid backup file")
            }
        }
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
        channels.firstOrNull { it.id == id }?.let { play(it, visibleChannels) }
        onConsumePendingChannel()
    }
    LaunchedEffect(pendingOpenGroup) {
        val group = pendingOpenGroup ?: return@LaunchedEffect
        selectedGroup = group
        onConsumePendingGroup()
    }

    val groups = remember(channels) { channels.map { it.group }.distinct() }
    val groupCounts = remember(channels) { channels.groupingBy { it.group }.eachCount() }

    val displayed = remember(visibleChannels, selectedGroup, query, favorites, recents, favoriteOrder) {
        val byId = visibleChannels.associateBy { it.id }
        val base = when (selectedGroup) {
            GROUP_ALL -> visibleChannels
            GROUP_FAVORITES -> visibleChannels.filter { it.id in favorites }
                .sortedBy { favoriteOrder.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
            GROUP_RECENT -> recents.mapNotNull { byId[it] }
            else -> visibleChannels.filter { it.group == selectedGroup }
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
                        scope.launch { loadFromUri(uri, "URL", raw.take(48)) }
                    },
                ) { Text("Load") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showWelcome) {
        WelcomeOverlay(
            isTv = isTv,
            onDone = {
                store.setWelcomed(true)
                showWelcome = false
            },
        )
        return
    }

    if (showPinDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text(if (pinMode == "set") "Set profile PIN" else "Enter PIN") },
            text = {
                Column {
                    Text(
                        if (pinMode == "set") "Choose a 4+ digit PIN to leave the Kids profile."
                        else "Enter your PIN to switch back to the Main profile.",
                        color = TextMuted,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pinText,
                        onValueChange = { pinText = it.filter { c -> c.isDigit() }.take(8) },
                        placeholder = { Text("PIN") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (pinError) {
                        Spacer(Modifier.height(6.dp))
                        Text("Wrong PIN - try again", color = AccentRed, fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pinMode == "set") {
                        if (pinText.length >= 4) {
                            store.setPin(pinText)
                            showPinDialog = false
                            toast("Profile PIN set")
                        } else {
                            pinError = true
                        }
                    } else {
                        if (store.checkPin(pinText)) {
                            showPinDialog = false
                            applyProfile("main")
                        } else {
                            pinError = true
                        }
                    }
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Cancel") }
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
            allChannels = visibleChannels,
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
            channels = visibleChannels,
            epg = epg,
            store = store,
            recents = recents,
            onBack = { showGuide = false },
            onPlay = { ch ->
                showGuide = false
                play(ch, visibleChannels)
            },
        )
        return
    }

    if (showSettings) {
        val recordingsNow = remember(showSettings, Recorder.isRecording) { Recorder.listRecordings(context) }
        val historyResolved = remember(channels, historyTick) {
            store.history().mapNotNull { (ts, id) -> channels.firstOrNull { it.id == id }?.let { ts to it } }
        }
        SettingsScreen(
            channels = channels,
            isCustom = isCustom,
            accentName = accentName,
            favoritesCount = favorites.size,
            favorites = favorites,
            favoriteOrder = favoriteOrder,
            hiddenIds = hiddenIds,
            savedPlaylists = savedPlaylistsState,
            activeLibraryId = activeLibraryIdState,
            recordings = recordingsNow,
            history = historyResolved,
            alertKeywords = alertKeywordsState,
            profile = profile,
            perfMode = perfModeState,
            bgAudioEnabled = bgAudioState,
            resumeEnabled = resumeState,
            enhanceEnabled = enhanceEnabled,
            isTv = isTv,
            onEnhanceChange = { v ->
                enhanceEnabled = v
                store.setEnhanceEnabled(v)
                holder.setEnhance(v)
            },
            onResumeChange = { v -> store.setResumeEnabled(v); resumeState = v },
            onBgAudioChange = { v -> store.setBgAudioEnabled(v); bgAudioState = v },
            onPerfModeChange = { mode ->
                store.setPerfMode(mode)
                perfModeState = mode
                holder.applyPerfMode()
                toast(if (mode == "stable") "Stable buffering mode" else "Fast zap mode")
            },
            onOpenFile = { filePicker.launch(arrayOf("*/*")) },
            onOpenUrl = { showUrlDialog = true },
            onResetBuiltIn = {
                scope.launch {
                    withContext(Dispatchers.IO) { File(context.filesDir, CUSTOM_PLAYLIST).delete() }
                    store.setActiveLibraryId(null)
                    activeLibraryIdState = null
                    loadBuiltIn()
                    toast("Back to the built-in playlist")
                }
            },
            onActivatePlaylist = { sp -> activateSavedPlaylist(sp) },
            onDeletePlaylist = { id -> deleteSavedPlaylist(id) },
            onSaveCurrentPlaylist = { name -> saveCurrentPlaylistAs(name) },
            onToggleHidden = { ch -> toggleHidden(ch) },
            onMoveFavorite = { ch, dir -> moveFavorite(ch, dir) },
            onSwitchProfile = { target -> switchProfile(target) },
            onSetProfilePin = {
                pinMode = "set"
                pinText = ""
                pinError = false
                showPinDialog = true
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
            onClearHistory = {
                store.clearHistory()
                historyTick++
                toast("Watch history cleared")
            },
            onDeleteRecording = { f ->
                scope.launch {
                    withContext(Dispatchers.IO) { f.delete() }
                    toast("Recording deleted")
                }
            },
            onExportBackup = { exportLauncher.launch("ganesh-livetv-backup.json") },
            onImportBackup = { importLauncher.launch(arrayOf("application/json", "*/*")) },
            onAddAlertKeyword = { kw ->
                alertKeywordsState = store.addAlertKeyword(kw)
                toast("Alert added for \u201c$kw\u201d")
            },
            onRemoveAlertKeyword = { kw ->
                alertKeywordsState = store.removeAlertKeyword(kw)
            },
            onPlayChannel = { ch ->
                showSettings = false
                play(ch, visibleChannels)
            },
            onBack = { showSettings = false },
        )
        return
    }

    if (showMultiView) {
        MultiViewScreen(
            channels = visibleChannels,
            favorites = favorites,
            onPlay = { ch ->
                showMultiView = false
                play(ch, visibleChannels)
            },
            onBack = { showMultiView = false },
        )
        return
    }

    BackHandler(enabled = query.isNotEmpty()) { query = "" }

    if (isTv) {
        TvHomeScreen(
            channels = visibleChannels,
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
            onOpenMultiView = { showMultiView = true },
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
                    allChannels = visibleChannels,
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
                    onOpenMultiView = { showMultiView = true },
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


/**
 * Kids-profile filter. The bundled playlist has no dedicated Kids group,
 * so match kid/cartoon/toon names AND the generally-safe entertainment,
 * comedy, music, religious, lifestyle and movies groups (news/finance/
 * sports/documentary stay out of the Kids profile).
 */
internal fun isKidsChannel(ch: Channel): Boolean {
    val g = ch.group.lowercase()
    val n = ch.name.lowercase()
    if ("kid" in g || "kid" in n || "cartoon" in g || "toon" in n) return true
    return ch.group in setOf("Entertainment", "Comedy", "Music", "Religious", "Lifestyle", "Movies")
}

/** Voice/search matching: exact normalized name, then containment, then tokens. */
internal fun findChannelByQuery(query: String, list: List<Channel>): Channel? {
    fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
    val q = norm(query)
    if (q.isBlank()) return null
    list.firstOrNull { norm(it.name) == q }?.let { return it }
    list.firstOrNull { norm(it.name).contains(q) || q.contains(norm(it.name)) }?.let { return it }
    val tokens = query.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 2 }
    if (tokens.isEmpty()) return null
    return list.firstOrNull { ch -> tokens.any { t -> ch.name.lowercase().contains(t) } }
}

/** First-run welcome overlay (remote tips), shown once until dismissed. */
@Composable
private fun WelcomeOverlay(isTv: Boolean, onDone: () -> Unit) {
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var focusDone by remember { mutableStateOf(false) }
    LaunchedEffect(isTv) {
        if (isTv) {
            repeat(20) {
                if (focusDone) return@LaunchedEffect
                try {
                    focusRequester.requestFocus()
                    focusDone = true
                    return@LaunchedEffect
                } catch (_: Exception) {
                    delay(500)
                }
            }
        }
    }
    GlassAmbientBackground(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .fillMaxWidth(0.72f)
                    .liquidGlass(RoundedCornerShape(28.dp), elevated = true)
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(AccentRed),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.LiveTv, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text("Welcome to Ganesh Live TV", color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Live TV with guide, favourites and a live preview.", color = TextMuted, fontSize = 14.sp)
                Spacer(Modifier.height(18.dp))
                val tips = listOf(
                    "Move with arrow keys - the preview follows focus",
                    "OK opens a channel full screen; OK again shows controls + guide",
                    "Type a channel number (e.g. 9, 105) to jump straight to it",
                    "Up/Down while watching zaps channels; Back returns to the guide",
                    "Gear button opens Settings: playlists, files, profile and more",
                )
                tips.forEach { tip ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("•", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        Text(tip, color = TextPrimary, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(20.dp))
                GlassPillButton(
                    onClick = onDone,
                    tintColor = Accent,
                    modifier = Modifier.focusRequester(focusRequester),
                ) {
                    Text("Get started", color = Color(0xFF1A1405), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
