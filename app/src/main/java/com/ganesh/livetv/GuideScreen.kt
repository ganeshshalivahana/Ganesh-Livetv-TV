package com.ganesh.livetv

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import kotlinx.coroutines.delay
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
    ) { _ ->
        pendingAction?.invoke()
        pendingAction = null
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
            store.setReminder(key, true)
            ReminderScheduler.schedule(context, channel.id, channel.name, programme.title, programme.startMs)
            remindersTick++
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

    val searchResults = remember(query, epg, tickMs) {
        val q = query.trim()
        if (q.isEmpty()) {
            emptyList()
        } else {
            val from = tickMs - TimeUnit.HOURS.toMillis(1)
            val to = tickMs + TimeUnit.HOURS.toMillis(36)
            channels.flatMap { ch ->
                epg[ch.id].orEmpty()
                    .filter { it.startMs in from..to && it.title.contains(q, ignoreCase = true) }
                    .map { ch to it }
            }.sortedBy { it.second.startMs }.take(120)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding(),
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
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Search programmes, e.g. movie name", color = TextMuted) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search programmes", tint = TextMuted) },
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
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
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
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
                                programmes.forEach { programme ->
                                    val isCurrent = programme.startMs <= tickMs && tickMs < programme.endMs
                                    val key = store.reminderKey(channel.id, programme.startMs, programme.title)
                                    val reminded = key in reminders
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isCurrent) Accent else SurfaceCard,
                                        modifier = Modifier.padding(end = 8.dp)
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
                                                    contentDescription = "Reminder",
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
                                        contentDescription = "Reminder",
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
