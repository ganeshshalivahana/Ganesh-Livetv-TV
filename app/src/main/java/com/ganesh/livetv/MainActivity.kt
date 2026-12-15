package com.ganesh.livetv

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
        // Apply the persisted accent BEFORE first composition: doing it in a
        // LaunchedEffect repainted/recomposed the whole tree right after the
        // first frame on every cold start.
        Accent = AccentPacks.firstOrNull { it.first == Store(applicationContext).accentName() }?.second ?: Accent
        setContent {
            GaneshLiveTvTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density.density,
                        // TV: scale relative to the user's own font setting
                        // (previously replaced outright with a fixed 1.18,
                        // discarding accessibility font-size preferences).
                        if (isTv) (density.fontScale * 1.18f).coerceIn(1.0f, 1.6f) else density.fontScale,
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
        } else {
            // Foreground again: the background-audio service + its stale
            // notification are no longer needed (onPause restarts it if
            // bg audio is still enabled when leaving again).
            PlaybackService.stopService(this)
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

/** Cap on keyword-alert alarms per keyword (nearest future programmes):
 * a broad keyword must not register thousands of alarms (UI freeze + ANR). */
private const val MAX_KEYWORD_ALERTS_PER_KEYWORD = 25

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
    // Text of a playlist loaded via URI this session (incl. non-persisted
    // external VIEW-intent loads, for Settings > Save current playlist).
    var sessionPlaylistText by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isCustom by remember { mutableStateOf(false) }
    val initialProfile = remember { store.profile() }
    var profile by remember { mutableStateOf(initialProfile) }
    var favorites by remember { mutableStateOf(store.favoritesFor(initialProfile)) }
    var recents by remember { mutableStateOf(store.recentsFor(initialProfile)) }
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
    var pinMsg by remember { mutableStateOf("") }
    var pinBusy by remember { mutableStateOf(false) }
    var enhanceEnabled by remember { mutableStateOf(store.enhanceEnabled()) }
    var perfModeState by remember { mutableStateOf(store.perfMode()) }
    var bgAudioState by remember { mutableStateOf(store.bgAudioEnabled()) }
    var resumeState by remember { mutableStateOf(store.resumeEnabled()) }
    var epg by remember { mutableStateOf<Map<String, List<Programme>>>(emptyMap()) }
    var healthyIds by remember { mutableStateOf(store.healthyIds()) }
    var brokenIds by remember { mutableStateOf(store.brokenIds()) }
    var miniChannel by remember { mutableStateOf<Channel?>(null) }
    // Sleep timer deadline, hoisted above the player screen so it survives
    // Back-to-mini-player (previously disposable player-local state that
    // silently cancelled on exit).
    var sleepMinutesSetting by remember { mutableIntStateOf(0) }
    var sleepDeadlineMs by remember { mutableLongStateOf(0L) }

    fun applySleepMinutes(mins: Int) {
        sleepMinutesSetting = mins
        sleepDeadlineMs = if (mins == 0) 0L else System.currentTimeMillis() + mins * 60_000L
    }

    // Home browse state hoisted above the navigation branches: home is
    // disposed while Player/Guide/Settings/MultiView show, so preview
    // selection + list scroll must survive here (rememberSaveable also
    // survives rotation/process recreation for the preview id).
    var homePreviewId by rememberSaveable { mutableStateOf<String?>(null) }
    val homeListState = rememberLazyListState()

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
                store.markHealthy(id)?.let { (h, b) -> healthyIds = h; brokenIds = b }
            },
            onBroken = { id ->
                store.markBroken(id)?.let { (h, b) -> healthyIds = h; brokenIds = b }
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
    var profileEffectRan by remember { mutableStateOf(false) }
    LaunchedEffect(profile) {
        // First run duplicates the initial state loaded above; only refresh
        // on an actual profile switch (applyProfile changes `profile`).
        if (!profileEffectRan) {
            profileEffectRan = true
            return@LaunchedEffect
        }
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
    var recordingsTick by remember { mutableIntStateOf(0) }

    // Sleep deadline lives here (not in the player) so it survives Back to
    // the mini-player; firing stops playback and clears mini/player state.
    LaunchedEffect(sleepDeadlineMs) {
        val deadline = sleepDeadlineMs
        if (deadline > 0L) {
            val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
            delay(remaining)
            sleepDeadlineMs = 0L
            sleepMinutesSetting = 0
            holder.stop()
            miniChannel = null
            playing = null
            Toast.makeText(context, "Sleep timer finished — playback stopped", Toast.LENGTH_LONG).show()
        }
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    suspend fun adoptParsedPlaylist(parsed: List<Channel>, text: String, label: String, persist: Boolean) {
        if (parsed.isEmpty()) {
            throw IllegalArgumentException("No channels found in that playlist.")
        }
        withContext(Dispatchers.IO) {
            if (persist) {
                val dest = File(context.filesDir, CUSTOM_PLAYLIST)
                // Keep the previous playlist recoverable before overwriting,
                // and write via temp-file + rename so a kill mid-write can't
                // leave a truncated playlist as the only copy.
                if (dest.isFile) {
                    runCatching {
                        dest.copyTo(File(context.filesDir, "$CUSTOM_PLAYLIST.bak"), overwrite = true)
                    }
                }
                val tmp = File(context.filesDir, "$CUSTOM_PLAYLIST.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(dest)) {
                    dest.writeText(text)
                    tmp.delete()
                }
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

    suspend fun adoptPlaylist(text: String, label: String, persist: Boolean) {
        // Parse off the main thread (callers run in Main scope; a multi-MB
        // playlist parse used to freeze the UI — twice, in loadFromUri).
        val parsed = withContext(Dispatchers.Default) { M3uParser.parse(text) }
        adoptParsedPlaylist(parsed, text, label, persist)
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
            sessionPlaylistText = null
            isCustom = custom.isFile
            loadError = if (parsed.isEmpty()) "The playlist contains no channels." else null
        } catch (e: Exception) {
            loadError = e.message ?: "Couldn't load the playlist."
        } finally {
            loading = false
        }
    }

    fun registerLoadedPlaylist(
        kind: String,
        name: String,
        sourceRef: String,
        text: String,
        count: Int,
        announce: Boolean = false,
    ) {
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
            // Announce only after the write+registration actually completed
            // (callers fire-and-forget this async registration).
            if (announce) toast("Saved “$name”")
        }
    }

    suspend fun loadFromUri(
        uri: Uri,
        libraryKind: String? = null,
        libraryName: String? = null,
        external: Boolean = false,
    ): String? {
        loading = true
        return try {
            // Fetch AND parse in one IO block: parsed exactly once here and
            // handed to adoptParsedPlaylist (was parsed on Main, then again
            // inside adoptPlaylist).
            val (text, parsed) = withContext(Dispatchers.IO) {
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
                raw to M3uParser.parse(raw)
            }
            // A single stream URL opened with the app becomes a one-channel playlist.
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
                    sessionPlaylistText = null
                    return null
                }
                throw IllegalArgumentException("No channels found in that playlist.")
            }
            // External VIEW/BROWSABLE intents (any app/browser can fire them
            // at this exported activity) load for this session only: they
            // must not silently overwrite + persistently replace the user's
            // saved playlist. In-app picks (file/URL/library) still persist.
            adoptParsedPlaylist(parsed, text, "Playlist", persist = !external)
            sessionPlaylistText = text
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
        // Accent is applied pre-composition in onCreate (see MainActivity).
        loadBuiltIn()
    }

    // EPG: show cache instantly; refresh (download+parse) deferred on TV so
    // first navigation/playback on slow boxes isn't fighting the parser.
    LaunchedEffect(channels) {
        if (channels.isEmpty()) return@LaunchedEffect
        // Peek once and hand the parsed entry to load(): the cache TSV was
        // previously read and parsed twice per launch/playlist change.
        val entry = withContext(Dispatchers.IO) { Epg.peekCache(context) }
        val cached = entry?.third ?: emptyMap()
        if (cached.isNotEmpty()) epg = cached
        if (isTv) delay(20_000)
        val loaded = withContext(Dispatchers.IO) { Epg.load(context, channels, entry) }
        if (loaded.isNotEmpty()) epg = loaded
    }

    LaunchedEffect(externalPlaylistUri) {
        val uri = externalPlaylistUri ?: return@LaunchedEffect
        // External intents: session-only load (see loadFromUri external=true).
        loadFromUri(uri, external = true)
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
        recents = store.recordPlay(channel.id, profile)
        historyTick++
    }

    // Voice/TV search: spoken or searched channel name opens that channel.
    LaunchedEffect(channels, pendingSearchQuery, showWelcome) {
        val q = pendingSearchQuery ?: return@LaunchedEffect
        if (channels.isEmpty() || showWelcome) return@LaunchedEffect
        // Mark resume handled BEFORE matching: a failed search must not then
        // auto-play the last-watched channel via the resume effect below.
        resumedDone = true
        onConsumeSearch()
        // Kids profile: never fall through to the unfiltered playlist.
        val match = findChannelByQuery(q, visibleChannels)
        if (match != null) {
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
    // Keyed on alertKeywordsState too, so adding a keyword in Settings takes
    // effect immediately instead of only on next app launch.
    LaunchedEffect(epg, channels, alertKeywordsState) {
        val kws = store.alertKeywords()
        if (kws.isEmpty() || epg.isEmpty() || channels.isEmpty()) return@LaunchedEffect
        // Without the notification permission the alerts could never be shown;
        // skip now (and don't mark them alerted) so they schedule once granted.
        val notifGranted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!notifGranted) return@LaunchedEffect
        // Scan + alarm IPC off the main thread (was: full EPG scan with a
        // prefs write + AlarmManager call per hit on Main — a broad keyword
        // freeze). Capped at the nearest 25 future programmes per keyword.
        val fresh = withContext(Dispatchers.Default) {
            data class Hit(val ch: Channel, val prog: Programme, val kw: String, val key: String)
            val now = System.currentTimeMillis()
            val already = store.alertedKeys()
            val hits = mutableListOf<Hit>()
            for (ch in channels) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                for (prog in epg[ch.id].orEmpty()) {
                    if (prog.startMs <= now + 5 * 60_000L) continue
                    val hit = kws.firstOrNull { prog.title.contains(it, ignoreCase = true) } ?: continue
                    val key = "${ch.id}|${prog.startMs}|$hit"
                    if (key in already) continue
                    hits += Hit(ch, prog, hit, key)
                }
            }
            val capped = hits.distinctBy { it.key }
                .groupBy { it.kw }.values
                .flatMap { l -> l.sortedBy { it.prog.startMs }.take(MAX_KEYWORD_ALERTS_PER_KEYWORD) }
            ReminderScheduler.rememberNames(
                context,
                capped.map { it.ch.id to it.ch.name }.distinct(),
            )
            val scheduled = mutableListOf<String>()
            for (h in capped.sortedBy { it.prog.startMs }) {
                if (ReminderScheduler.scheduleAlarm(context, h.ch.id, h.ch.name, h.prog.title, h.prog.startMs)) {
                    scheduled += h.key
                }
            }
            scheduled
        }
        if (fresh.isNotEmpty()) store.markAlerted(fresh)
    }


    fun refreshFavoritesWidget() {
        val ordered = (favoriteOrder + favorites.toList()).distinct()
        val orderIndex = ordered.withIndex().associate { (i, id) -> id to i }
        val names = channels.filter { it.id in favorites }
            .sortedBy { orderIndex[it.id] ?: Int.MAX_VALUE }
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
        // The visible channel set changes with the profile: reset browse
        // filters so a group/search from the other profile can't trap the
        // user on an empty list (same guard adoptPlaylist applies).
        selectedGroup = GROUP_ALL
        query = ""
    }

    fun switchProfile(target: String) {
        if (target == profile) return
        if (target == "main" && profile == "kids" && store.hasPin()) {
            pinMode = "enter"
            pinText = ""
            pinMsg = ""
            showPinDialog = true
            return
        }
        applyProfile(target)
    }

    fun activateSavedPlaylist(sp: SavedPlaylist) {
        scope.launch {
            if (sp.kind == "URL") {
                // Only mark active when the download actually succeeded
                // (loadFromUri returns the text, null on failure).
                val text = loadFromUri(Uri.parse(sp.ref))
                if (text != null) {
                    store.setActiveLibraryId(sp.id)
                    activeLibraryIdState = sp.id
                }
            } else {
                val f = File(File(context.filesDir, "playlists"), sp.ref)
                val exists = f.isFile
                val text = if (exists) {
                    withContext(Dispatchers.IO) { runCatching { f.readText() }.getOrNull() }
                } else null
                if (text != null) {
                    try {
                        adoptPlaylist(text, sp.name, persist = true)
                        store.setActiveLibraryId(sp.id)
                        activeLibraryIdState = sp.id
                    } catch (e: Exception) {
                        toast(e.message ?: "Couldn't open that playlist")
                    }
                } else {
                    toast(if (exists) "Couldn't open that playlist" else "Saved playlist file missing")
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
            // Prefer the in-session loaded text (covers non-persisted external
            // loads); fall back to the persisted custom file / built-in asset.
            val text = sessionPlaylistText ?: withContext(Dispatchers.IO) {
                if (isCustom) {
                    File(context.filesDir, CUSTOM_PLAYLIST).readText()
                } else {
                    context.assets.open("playlists/telugu_playlist.m3u").bufferedReader().readText()
                }
            }
            registerLoadedPlaylist("FILE", name, "", text, channels.size, announce = true)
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
                // Cap before materializing: callers only keep the first 1000.
                val n = minOf(a.length(), 2000)
                return (0 until n).mapNotNull { i ->
                    a.optString(i).takeIf { it.isNotBlank() }?.take(512)
                }
            }
            // Validate/compute everything BEFORE writing anything, so a bad
            // document can't leave half-old/half-new state behind. Accent and
            // perf mode are allowlisted (arbitrary strings previously went
            // straight into prefs and were displayed verbatim in Settings).
            val favMain = arr("favorites_main").take(1000)
            val favKids = arr("favorites_kids").take(1000)
            val favOrder = arr("favorite_order").take(1000)
            val hidden = arr("hidden").take(1000)
            val accent = root.optString("accent").takeIf { a -> AccentPacks.any { it.first == a } }
            val perf = root.optString("perf").takeIf { it == "fast" || it == "stable" }
            val lastChannel = root.optString("last_channel").takeIf { it.isNotBlank() }?.take(512)
            val targetProfile = root.optString("profile").takeIf { it == "main" || it == "kids" }
            val restoredPlaylists: List<SavedPlaylist>? = root.optJSONArray("saved_url_playlists")?.let { pls ->
                (0 until minOf(pls.length(), 50)).mapNotNull { i ->
                    val o = pls.optJSONObject(i) ?: return@mapNotNull null
                    val ref = o.optString("ref").take(2048)
                    SavedPlaylist(
                        id = System.currentTimeMillis().toString() + "_" + i,
                        name = o.optString("name", "Playlist").take(128).ifBlank { "Playlist" },
                        kind = "URL",
                        ref = ref,
                        count = o.optInt("count", 0).coerceIn(0, 100_000),
                    ).takeIf { it.ref.startsWith("http://") || it.ref.startsWith("https://") }
                }
            }

            store.replaceFavorites("main", favMain)
            store.replaceFavorites("kids", favKids)
            store.saveFavoriteOrder(favOrder)
            store.replaceHidden(hidden)
            if (accent != null) store.setAccentName(accent)
            if (root.has("enhance")) store.setEnhanceEnabled(root.optBoolean("enhance"))
            if (root.has("resume")) store.setResumeEnabled(root.optBoolean("resume"))
            if (perf != null) store.setPerfMode(perf)
            if (root.has("bg_audio")) store.setBgAudioEnabled(root.optBoolean("bg_audio"))
            if (root.has("last_channel")) store.setLastChannelId(lastChannel)
            if (restoredPlaylists != null) {
                val existingFiles = store.savedPlaylists().filter { it.kind == "FILE" }
                store.savePlaylists(existingFiles + restoredPlaylists)
            }
            store.commitPending()
            // Profile restore, but never bypass the Kids PIN gate via backup.
            if (targetProfile != null && targetProfile != profile &&
                !(targetProfile == "main" && profile == "kids" && store.hasPin())
            ) {
                applyProfile(targetProfile)
            }
            // Refresh ALL in-memory mirrors (Settings switches read these).
            favorites = store.favoritesFor(profile)
            hiddenIds = store.hiddenIds()
            favoriteOrder = store.favoriteOrder()
            savedPlaylistsState = store.savedPlaylists()
            enhanceEnabled = store.enhanceEnabled()
            holder.setEnhance(enhanceEnabled)
            accentName = store.accentName()
            Accent = AccentPacks.firstOrNull { it.first == accentName }?.second ?: Accent
            perfModeState = store.perfMode()
            holder.applyPerfMode()
            bgAudioState = store.bgAudioEnabled()
            resumeState = store.resumeEnabled()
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
                val ok = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(buildBackupJson().toByteArray(Charsets.UTF_8))
                        } != null
                    } catch (_: Exception) {
                        false
                    }
                }
                toast(if (ok) "Backup exported" else "Export failed — nothing was written")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    // Cap the import size: a wrong/huge picked file must not be
                    // buffered whole into memory (OOM crash). Over-cap = invalid.
                    val text = context.contentResolver.openInputStream(uri)?.use {
                        readTextCapped(it, MAX_PLAYLIST_BYTES)
                    }
                    text?.let { applyBackupJson(it) } ?: false
                }
                toast(if (ok) "Backup imported" else "Invalid backup file")
            }
        }
    }

    // Player EPG-panel reminders run through here (the Guide has its own
    // permission flow): on Android 13+ the notification permission must be
    // granted first, otherwise the bell would show ON but never alert.
    var pendingReminderAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val reminderPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingReminderAction
        pendingReminderAction = null
        if (granted) {
            pending?.invoke()
        } else if (pending != null) {
            toast("Notifications are off — reminder not set")
        }
    }

    fun notificationsGranted(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun toggleProgrammeReminder(channel: Channel, programme: Programme) {
        val key = store.reminderKey(channel.id, programme.startMs, programme.title)
        if (key in store.reminders()) {
            store.setReminder(key, false)
            ReminderScheduler.cancel(context, channel.id, channel.name, programme.title, programme.startMs)
            remindersTick++
        } else if (!notificationsGranted()) {
            pendingReminderAction = {
                if (ReminderScheduler.schedule(context, channel.id, channel.name, programme.title, programme.startMs)) {
                    store.setReminder(key, true)
                    remindersTick++
                } else {
                    toast("That programme has already started")
                }
            }
            reminderPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            if (ReminderScheduler.schedule(context, channel.id, channel.name, programme.title, programme.startMs)) {
                store.setReminder(key, true)
                remindersTick++
            } else {
                toast("That programme has already started")
            }
        }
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

    // Deep links from shortcuts / widgets / reminders. Resolved against the
    // profile-filtered list only: an external intent must not bypass the
    // Kids profile by naming an adult channel id.
    LaunchedEffect(channels, pendingOpenChannel, showWelcome, profile) {
        val id = pendingOpenChannel ?: return@LaunchedEffect
        if (showWelcome || channels.isEmpty()) return@LaunchedEffect
        visibleChannels.firstOrNull { it.id == id }?.let { play(it, visibleChannels) }
        onConsumePendingChannel()
    }
    LaunchedEffect(pendingOpenGroup) {
        val group = pendingOpenGroup ?: return@LaunchedEffect
        selectedGroup = group
        onConsumePendingGroup()
    }

    val groups = remember(channels) { channels.map { it.group }.distinct() }
    val groupCounts = remember(channels) { channels.groupingBy { it.group }.eachCount() }

    val visibleGroups = remember(visibleChannels) { visibleChannels.map { it.group }.distinct() }
    val displayed = remember(visibleChannels, visibleGroups, selectedGroup, query, favorites, recents, favoriteOrder) {
        val byId = visibleChannels.associateBy { it.id }
        // A selected group that doesn't exist in the visible profile (deep
        // link shortcut, or profile switched to Kids) must not trap the user
        // on an empty list with no on-screen way to clear it.
        val effectiveGroup = if (
            selectedGroup == GROUP_ALL || selectedGroup == GROUP_FAVORITES ||
            selectedGroup == GROUP_RECENT || selectedGroup in visibleGroups
        ) selectedGroup else GROUP_ALL
        val base = when (effectiveGroup) {
            GROUP_ALL -> visibleChannels
            GROUP_FAVORITES -> {
                val orderIndex = favoriteOrder.withIndex().associate { (i, id) -> id to i }
                visibleChannels.filter { it.id in favorites }
                    .sortedBy { orderIndex[it.id] ?: Int.MAX_VALUE }
            }
            GROUP_RECENT -> recents.mapNotNull { byId[it] }
            else -> visibleChannels.filter { it.group == effectiveGroup }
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
        var urlError by remember { mutableStateOf("") }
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
                        onValueChange = { urlText = it; urlError = "" },
                        placeholder = { Text("https://example.com/playlist.m3u") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth().focusRequester(urlFocusRequester),
                    )
                    if (urlError.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(urlError, color = AccentRed, fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        // Validate BEFORE dismissing: invalid input keeps the
                        // dialog (and the typed text) open with an inline error.
                        val raw = urlText.trim()
                        if (raw.isBlank()) {
                            urlError = "Enter an http(s) URL."
                            return@TextButton
                        }
                        val uri = Uri.parse(raw)
                        if (uri.scheme != "http" && uri.scheme != "https") {
                            urlError = "Enter an http(s) URL — it must start with http:// or https://"
                            return@TextButton
                        }
                        showUrlDialog = false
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
        val pinFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
        LaunchedEffect(showPinDialog) {
            if (showPinDialog && isTv) {
                delay(200)
                try {
                    pinFocusRequester.requestFocus()
                } catch (_: Exception) {
                }
            }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!pinBusy) showPinDialog = false },
            title = {
                Text(
                    when (pinMode) {
                        "set" -> "Set profile PIN"
                        "verify" -> "Enter current PIN"
                        else -> "Enter PIN"
                    },
                )
            },
            text = {
                Column {
                    Text(
                        when (pinMode) {
                            "set" -> "Choose a 4+ digit PIN to leave the Kids profile."
                            "verify" -> "Enter your current PIN to set a new one."
                            else -> "Enter your PIN to switch back to the Main profile."
                        },
                        color = TextMuted,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pinText,
                        onValueChange = { pinText = it.filter { c -> c.isDigit() }.take(8); pinMsg = "" },
                        placeholder = { Text("PIN") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(pinFocusRequester),
                    )
                    if (pinMsg.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(pinMsg, color = AccentRed, fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !pinBusy,
                    onClick = {
                        if (pinBusy) return@TextButton
                        // PBKDF2 (310k iterations) + synchronous commit() must
                        // not run on the main thread; keep the exact semantics
                        // (including lockout accounting) on Dispatchers.Default.
                        scope.launch {
                            pinBusy = true
                            try {
                                if (pinMode == "set") {
                                    if (pinText.length >= 4) {
                                        val pin = pinText
                                        withContext(Dispatchers.Default) { store.setPin(pin) }
                                        pinText = ""
                                        pinMsg = ""
                                        showPinDialog = false
                                        toast("Profile PIN set")
                                    } else {
                                        pinMsg = "PIN must be at least 4 digits"
                                        pinText = ""
                                    }
                                } else if (store.pinLockRemainingMs() > 0L) {
                                    val secs = (store.pinLockRemainingMs() / 1000) + 1
                                    pinMsg = "Too many wrong tries — wait ${secs}s"
                                    pinText = ""
                                } else if (withContext(Dispatchers.Default) { store.checkPin(pinText) }) {
                                    pinText = ""
                                    pinMsg = ""
                                    if (pinMode == "verify") {
                                        pinMode = "set"
                                    } else {
                                        showPinDialog = false
                                        applyProfile("main")
                                    }
                                } else {
                                    pinMsg = if (store.pinLockRemainingMs() > 0L) {
                                        "Too many wrong tries — wait 30s"
                                    } else {
                                        "Wrong PIN — try again"
                                    }
                                    pinText = ""
                                }
                            } finally {
                                pinBusy = false
                            }
                        }
                    },
                ) { Text(if (pinBusy) "…" else "OK") }
            },
            dismissButton = {
                TextButton(enabled = !pinBusy, onClick = { showPinDialog = false }) { Text("Cancel") }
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
            sleepMinutes = sleepMinutesSetting,
            onSleepChange = ::applySleepMinutes,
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
            onBack = { showGuide = false; holder.setMuted(false) },
            onPlay = { ch ->
                showGuide = false
                play(ch, visibleChannels)
            },
        )
        return
    }

    if (showSettings) {
        // Disk IO + the history join off the main thread (was: listFiles/stat
        // and an O(HxN) scan inside composition when Settings opened).
        val recordingsNow by produceState<List<File>>(
            emptyList(), showSettings, Recorder.isRecording, recordingsTick,
        ) {
            value = withContext(Dispatchers.IO) { Recorder.listRecordings(context) }
        }
        val historyResolved by produceState<List<Pair<Long, Channel>>>(
            emptyList(), channels, historyTick,
        ) {
            value = withContext(Dispatchers.IO) {
                val byId = channels.associateBy { it.id }
                store.history().mapNotNull { (ts, id) -> byId[id]?.let { ts to it } }
            }
        }
        SettingsScreen(
            // Kids: Settings' channel lists (current-file browser, history)
            // must only contain kid-safe channels — passing the full playlist
            // let Kids play news/sports straight from Settings.
            channels = if (profile == "kids") visibleChannels else channels,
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
                // Replacing an existing PIN requires proving the current one
                // first (Kids users can reach Settings; without this the PIN
                // was silently resettable with no old-PIN check).
                pinMode = if (store.hasPin()) "verify" else "set"
                pinText = ""
                pinMsg = ""
                showPinDialog = true
            },
            onOpenGuide = {
                holder.setMuted(true)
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
            onClearHealthMarks = {
                store.clearHealthMarks()
                healthyIds = store.healthyIds()
                brokenIds = store.brokenIds()
                toast("Channel health marks cleared")
            },
            onDeleteRecording = { f ->
                scope.launch {
                    withContext(Dispatchers.IO) { f.delete() }
                    recordingsTick++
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
            onBack = { showSettings = false; holder.setMuted(false) },
        )
        return
    }

    if (showMultiView) {
        MultiViewScreen(
            channels = visibleChannels,
            favorites = favorites,
            onPlay = { ch ->
                showMultiView = false
                holder.resumeFromBackground()
                play(ch, visibleChannels)
            },
            onBack = { showMultiView = false; holder.resumeFromBackground(); holder.setMuted(false) },
        )
        return
    }

    BackHandler(enabled = query.isNotEmpty()) { query = "" }

    if (isTv) {
        // Same loading/error treatment as phones (previously TV showed an
        // empty home forever on load failure, recovery buried in Settings),
        // and the group-filtered list so open_group shortcuts work on TV.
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
            else -> TvHomeScreen(
                channels = displayed,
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
                onOpenGuide = { holder.setMuted(true); showGuide = true },
                onOpenTheme = { showThemeDialog = true },
                onOpenSettings = { holder.setMuted(true); showSettings = true },
                onOpenMultiView = { holder.setMuted(true); holder.pauseForBackground(); showMultiView = true },
                onToggleFavorite = { toggleFavorite(it) },
                previewId = homePreviewId,
                onPreviewIdChange = { homePreviewId = it },
                listState = homeListState,
                previewSuspended = miniChannel != null && holder.channel?.id == miniChannel?.id,
            )
        }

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
                    subtitle = if (visibleChannels.isEmpty()) "Live channels" else "${visibleChannels.size} channels \u00b7 ${visibleGroups.size} groups" + if (isCustom) " \u00b7 your playlist" else " \u00b7 built-in playlist",
                    searchEnabled = true,
                    query = query,
                    onQueryChange = { query = it },
                    onToggleFavorite = { toggleFavorite(it) },
                    onWatch = { ch, queue -> play(ch, queue) },
                    onOpenGuide = { holder.setMuted(true); showGuide = true },
                    onOpenTheme = { showThemeDialog = true },
                    onOpenSettings = { holder.setMuted(true); showSettings = true },
                    onOpenMultiView = { holder.setMuted(true); holder.pauseForBackground(); showMultiView = true },
                    previewId = homePreviewId,
                    onPreviewIdChange = { homePreviewId = it },
                    listState = homeListState,
                    previewSuspended = miniChannel != null && holder.channel?.id == miniChannel?.id,
                )
            }
        }

        // Mini-player bar: playback continues while browsing.
        val mini = miniChannel
        if (mini != null && holder.channel?.id == mini.id) {
            val miniNow = Epg.nowAndNext(epg[mini.id].orEmpty(), System.currentTimeMillis()).first
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .liquidGlass(RoundedCornerShape(20.dp), elevated = true)
                    // Reopen through play() so queue/recents/last-channel refresh.
                    .clickable { play(mini, playQueue) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelLogoTile(mini, size = 44.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(mini.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(miniNow?.title ?: mini.group, color = TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sleepMinutesSetting > 0) {
                        Text("Sleep ${sleepMinutesSetting}m", color = Accent, fontSize = 11.sp, maxLines = 1)
                    }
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

/**
 * Reads [input] fully as UTF-8, but returns null as soon as more than
 * [maxBytes] bytes arrive — never buffers unbounded untrusted input.
 * Used for the backup import (user-picked file can be anything).
 */
internal fun readTextCapped(input: java.io.InputStream, maxBytes: Int): String? {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > maxBytes) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray().toString(Charsets.UTF_8)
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
    // Back completes welcome (and persists welcomed()) instead of exiting
    // the app and re-showing this overlay on every cold start.
    BackHandler { onDone() }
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
                    // Scrollable so "Get started" stays reachable in short
                    // landscape windows (previously clipped off-screen).
                    .verticalScroll(rememberScrollState())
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
