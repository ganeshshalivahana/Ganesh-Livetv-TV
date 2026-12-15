package com.ganesh.livetv

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Full programme guide: today's schedule per channel (from the cached EPG)
 * plus programme-title search. Future programmes can be bookmarked with a
 * bell reminder (notification 5 minutes before start).
 */
@Composable
fun GuideScreen(
    channels: List<Channel>,
    epg: Map<String, List<Programme>>,
    store: Store,
    recents: List<String> = emptyList(),
    onBack: () -> Unit,
    onPlay: (Channel) -> Unit,
) {
    val context = LocalContext.current
    BackHandler { onBack() }
    val backFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) {
        repeat(4) {
            try {
                backFocusRequester.requestFocus()
                return@LaunchedEffect
            } catch (_: Exception) {
                delay(400)
            }
        }
    }
    var query by remember { mutableStateOf("") }
    // First Back clears the programme search (registered after the exit
    // handler, so it wins while enabled); second Back exits the guide.
    BackHandler(enabled = query.isNotEmpty()) { query = "" }
    var gridMode by remember { mutableStateOf(false) }
    var tickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var remindersTick by remember { mutableIntStateOf(0) }
    val reminders = remember(remindersTick) { store.reminders() }

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            tickMs = System.currentTimeMillis()
        }
    }

    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingAction
        pendingAction = null
        // Only save the reminder when notifications will actually be shown;
        // otherwise the bell would look ON while nothing can ever alert.
        if (granted) {
            pending?.invoke()
        } else if (pending != null) {
            Toast.makeText(context, "Notifications are off — reminder not set", Toast.LENGTH_SHORT).show()
        }
    }

    fun toggleReminder(channel: Channel, programme: Programme) {
        val key = store.reminderKey(channel.id, programme.startMs, programme.title)
        if (key in reminders) {
            store.setReminder(key, false)
            ReminderScheduler.cancel(context, channel.id, channel.name, programme.title, programme.startMs)
            remindersTick++
            return
        }
        val schedule: () -> Unit = {
            if (ReminderScheduler.schedule(context, channel.id, channel.name, programme.title, programme.startMs)) {
                store.setReminder(key, true)
                remindersTick++
            } else {
                Toast.makeText(context, "That programme has already started", Toast.LENGTH_SHORT).show()
            }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingAction = schedule
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            schedule()
        }
    }

    val guideChannels = remember(channels, epg) {
        channels.filter { !epg[it.id].isNullOrEmpty() }
    }

    // "For you" rail: other channels from the groups you watch most.
    val recommended = remember(channels, recents) {
        val byId = channels.associateBy { it.id }
        val recentGroups = recents.mapNotNull { byId[it]?.group }.distinct().take(3).toSet()
        val recentIds = recents.toSet()
        if (recentGroups.isEmpty()) {
            emptyList()
        } else {
            channels.filter { it.group in recentGroups && it.id !in recentIds }.take(12)
        }
    }

    // Debounced (200ms) and off-main: was a full-EPG scan in composition on
    // every keystroke (and every 60s tick via the tickMs key).
    val searchResults by produceState<List<Pair<Channel, Programme>>>(emptyList(), query, epg) {
        val q = query.trim()
        if (q.isEmpty()) {
            value = emptyList()
        } else {
            delay(200)
            val now = System.currentTimeMillis()
            val from = now - TimeUnit.HOURS.toMillis(1)
            val to = now + TimeUnit.HOURS.toMillis(36)
            value = withContext(Dispatchers.Default) {
                channels.flatMap { ch ->
                    epg[ch.id].orEmpty()
                        .filter { it.startMs in from..to && it.title.contains(q, ignoreCase = true) }
                        .map { ch to it }
                }.sortedBy { it.second.startMs }.take(120)
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.focusRequester(backFocusRequester),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Column(Modifier.weight(1f)) {
                Text("TV Guide", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${guideChannels.size} channels with programmes",
                    color = TextMuted,
                    fontSize = 12.sp,
                )
            }
            GlassCircleButton(onClick = { gridMode = !gridMode }, size = 48.dp) {
                Icon(
                    if (gridMode) Icons.AutoMirrored.Filled.List else Icons.Filled.Apps,
                    contentDescription = if (gridMode) "List view" else "Grid view",
                    tint = if (gridMode) Accent else TextPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Search programmes, e.g. movie name", color = TextMuted) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search programmes", tint = TextMuted) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = TextMuted)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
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

        if (query.isBlank()) {
            if (guideChannels.isEmpty()) {
                Text(
                    "No programme data yet — it loads automatically, please wait a moment.",
                    color = TextMuted,
                    modifier = Modifier.padding(16.dp),
                )
            } else if (gridMode) {
                GuideGrid(
                    channels = guideChannels,
                    epg = epg,
                    tickMs = tickMs,
                    onPlay = onPlay,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (recommended.isNotEmpty()) {
                        item(key = "foryou") {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                Text(
                                    "FOR YOU",
                                    color = Accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(recommended, key = { it.id }) { ch ->
                                        val nowProg = Epg.nowAndNext(epg[ch.id].orEmpty(), tickMs).first
                                        Column(
                                            Modifier
                                                .width(118.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(SurfaceCard)
                                                .clickable { onPlay(ch) }
                                                .padding(10.dp),
                                        ) {
                                            ChannelLogoTile(ch, size = 84.dp)
                                            Spacer(Modifier.height(6.dp))
                                            Text(ch.name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (nowProg != null) {
                                                Text(
                                                    "▶ ${nowProg.title}",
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
                        }
                    }
                    items(guideChannels, key = { it.id }) { channel ->
                        val programmes = epg[channel.id].orEmpty()
                            .filter { it.endMs > tickMs }
                            .take(8)
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ChannelLogoTile(channel, size = 44.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        channel.name,
                                        color = TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(channel.group, color = TextMuted, fontSize = 12.sp, maxLines = 1)
                                }
                                Text(
                                    "Watch",
                                    color = Accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                        .clickable { onPlay(channel) }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
                                programmes.forEach { programme ->
                                    val isCurrent = programme.startMs <= tickMs && tickMs < programme.endMs
                                    val key = store.reminderKey(channel.id, programme.startMs, programme.title)
                                    val reminded = key in reminders
                                    var chipFocused by remember(channel.id, programme.startMs, programme.title) {
                                        mutableStateOf(false)
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isCurrent) Accent else SurfaceCard,
                                        modifier = Modifier.padding(end = 8.dp)
                                            .onFocusChanged { chipFocused = it.isFocused }
                                            .then(
                                                if (chipFocused) Modifier.border(2.dp, Accent, RoundedCornerShape(12.dp))
                                                else Modifier,
                                            )
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                if (isCurrent) onPlay(channel) else toggleReminder(channel, programme)
                                            },
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column {
                                                Text(
                                                    Epg.formatTime(programme.startMs),
                                                    color = if (isCurrent) Color(0xFF1A1405).copy(alpha = 0.75f) else TextMuted,
                                                    fontSize = 10.sp,
                                                )
                                                Text(
                                                    programme.title,
                                                    color = if (isCurrent) Color(0xFF1A1405) else TextPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (!isCurrent) {
                                                Spacer(Modifier.width(6.dp))
                                                Icon(
                                                    if (reminded) Icons.Filled.Notifications else Icons.Filled.NotificationsOff,
                                                    contentDescription = if (reminded) "Reminder on" else "Reminder off",
                                                    tint = if (reminded) Accent else TextMuted,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = OutlineSoft.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        } else {
            if (searchResults.isEmpty()) {
                Text(
                    "No programmes match “$query” in the next 36 hours.",
                    color = TextMuted,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(searchResults, key = { "${it.first.id}|${it.second.startMs}" }) { (channel, programme) ->
                        val key = store.reminderKey(channel.id, programme.startMs, programme.title)
                        val reminded = key in reminders
                        val isCurrent = programme.startMs <= tickMs && tickMs < programme.endMs
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { onPlay(channel) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.width(74.dp)) {
                                Text(
                                    Epg.formatTime(programme.startMs),
                                    color = if (isCurrent) Accent else TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(Epg.formatTime(programme.endMs), color = TextMuted, fontSize = 11.sp)
                            }
                            ChannelLogoTile(channel, size = 40.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    programme.title,
                                    color = TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    (if (isCurrent) "LIVE · " else "") + channel.name,
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                )
                            }
                            if (!isCurrent) {
                                IconButton(onClick = { toggleReminder(channel, programme) }) {
                                    Icon(
                                        if (reminded) Icons.Filled.Notifications else Icons.Filled.NotificationsOff,
                                        contentDescription = if (reminded) "Reminder on" else "Reminder off",
                                        tint = if (reminded) Accent else TextMuted,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = OutlineSoft.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }
}


/**
 * Cable-style time grid: channel rows x hour columns over an 8-hour window
 * starting 1 hour ago. All rows share one horizontal scroll state so they
 * pan together; the current hour is labelled NOW in the ruler.
 */
@Composable
private fun GuideGrid(
    channels: List<Channel>,
    epg: Map<String, List<Programme>>,
    tickMs: Long,
    onPlay: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hourMs = 3_600_000L
    val windowStart = remember(tickMs) {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        cal.add(java.util.Calendar.HOUR_OF_DAY, -1)
        cal.timeInMillis
    }
    val hours = 8
    val screenDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val leftW = if (screenDp < 700) 150.dp else 190.dp
    val hourW = if (screenDp < 700) 140.dp else 172.dp
    val hScroll = androidx.compose.foundation.rememberScrollState()

    Column(modifier.padding(horizontal = 16.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(hScroll)
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(leftW))
            for (h in 0 until hours) {
                val hs = windowStart + h * hourMs
                val isNowHour = tickMs in hs until hs + hourMs
                Text(
                    if (isNowHour) "NOW · ${Epg.formatTime(hs)}" else Epg.formatTime(hs),
                    color = if (isNowHour) Accent else TextMuted,
                    fontSize = 13.sp,
                    fontWeight = if (isNowHour) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.width(hourW).padding(horizontal = 8.dp),
                    maxLines = 1,
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(channels, key = { it.id }) { channel ->
                val programmes = epg[channel.id].orEmpty()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(hScroll)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.width(leftW).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChannelLogoTile(channel, size = 40.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            channel.name,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    for (h in 0 until hours) {
                        val hs = windowStart + h * hourMs
                        val he = hs + hourMs
                        val prog = programmes.firstOrNull { it.startMs < he && it.endMs > hs }
                        val isNow = prog != null && tickMs in prog.startMs until prog.endMs
                        Box(
                            Modifier
                                .width(hourW)
                                .padding(end = 6.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isNow) Accent else SurfaceCard)
                                .clickable { onPlay(channel) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Column {
                                Text(
                                    if (prog == null) Epg.formatTime(hs) else if (isNow) "NOW · till ${Epg.formatTime(prog.endMs)}" else Epg.formatTime(prog.startMs),
                                    color = if (isNow) Color(0xFF1A1405).copy(alpha = 0.75f) else TextMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                )
                                Text(
                                    prog?.title ?: "—",
                                    color = if (isNow) Color(0xFF1A1405) else TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (isNow) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
