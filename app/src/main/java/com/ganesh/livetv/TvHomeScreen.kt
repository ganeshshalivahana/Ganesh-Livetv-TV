package com.ganesh.livetv

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Dedicated Android TV home: category rows of large focus-scaling cards.
 * D-pad: Left/Right within a row, Up/Down between rows, Centre opens the
 * channel full-screen. Initial focus lands on the first card (never the
 * search field, which would pop the IME and trap Down keys).
 */
@Composable
fun TvHomeScreen(
    channels: List<Channel>,
    groups: List<String>,
    groupCounts: Map<String, Int>,
    selectedGroup: String,
    onGroupChange: (String) -> Unit,
    favorites: Set<String>,
    healthyIds: Set<String>,
    brokenIds: Set<String>,
    recents: List<String>,
    epg: Map<String, List<Programme>>,
    onPlay: (Channel, List<Channel>) -> Unit,
    onOpenGuide: () -> Unit,
    onOpenTheme: () -> Unit,
) {
    val firstFocusRequester = remember { FocusRequester() }
    var focusDone by remember { mutableStateOf(false) }
    var numberBuffer by remember { mutableStateOf("") }
    LaunchedEffect(numberBuffer) {
        if (numberBuffer.isNotEmpty()) {
            delay(1500)
            val n = numberBuffer.toIntOrNull()
            numberBuffer = ""
            if (n != null && channels.isNotEmpty()) {
                val idx = n - 1
                if (idx in channels.indices) onPlay(channels[idx], channels)
            }
        }
    }

    fun requestInitialFocus(target: FocusRequester) {
        if (focusDone) return
        try {
            target.requestFocus()
            focusDone = true
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(channels.isNotEmpty()) {
        if (channels.isEmpty()) return@LaunchedEffect
        repeat(20) {
            if (focusDone) return@LaunchedEffect
            requestInitialFocus(firstFocusRequester)
            delay(700)
        }
    }

    val showAll = selectedGroup == "All"
    val byId = remember(channels) { channels.associateBy { it.id } }
    val continueChannels = remember(recents, channels) { recents.mapNotNull { byId[it] } }
    val hasContinue = continueChannels.isNotEmpty()

    // Sections to render: (title, channels, sectionQueue)
    val sections: List<Pair<String, List<Channel>>> = when {
        showAll -> {
            val list = mutableListOf<Pair<String, List<Channel>>>()
            if (hasContinue) list += "Continue Watching" to continueChannels
            for (g in groups) {
                val items = channels.filter { it.group == g }
                if (items.isNotEmpty()) list += g to items
            }
            list
        }
        selectedGroup == "Favorites" -> listOf("Favorites" to channels.filter { it.id in favorites })
        selectedGroup == "Recent" -> listOf("Recent" to continueChannels)
        else -> listOf(selectedGroup to channels.filter { it.group == selectedGroup })
    }
    val firstSectionHasFocusTarget = sections.isNotEmpty()

    Box(Modifier.fillMaxSize().background(Bg)) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 32.dp)
            .onKeyEvent { event ->
                // Remote digit entry: type a channel number (guide position)
                // and it jumps straight to that channel after a short pause.
                if (event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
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
                    } else {
                        false
                    }
                } else {
                    false
                }
            },
    ) {
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(AccentRed),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.LiveTv, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Ganesh Live TV", color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${channels.size} channels · ${groups.size} groups",
                    color = TextMuted,
                    fontSize = 15.sp,
                )
            }
            TvHeaderButton(onClick = onOpenTheme, description = "Theme accent") {
                Icon(Icons.Filled.Palette, contentDescription = "Theme accent", tint = Accent, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(8.dp))
            TvHeaderButton(onClick = onOpenGuide, description = "TV Guide") {
                Icon(Icons.Filled.Schedule, contentDescription = "TV Guide", tint = TextPrimary, modifier = Modifier.size(28.dp))
            }
        }

        Spacer(Modifier.height(18.dp))

        // Category chips (large, D-pad friendly)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                TvChip("All", channels.size, selectedGroup == "All") { onGroupChange("All") }
            }
            item {
                TvChip("Favorites", favorites.size, selectedGroup == "Favorites") { onGroupChange("Favorites") }
            }
            if (continueChannels.isNotEmpty()) {
                item {
                    TvChip("Recent", continueChannels.size, selectedGroup == "Recent") { onGroupChange("Recent") }
                }
            }
            items(groups, key = { it }) { g ->
                TvChip(g, groupCounts[g] ?: 0, selectedGroup == g) { onGroupChange(g) }
            }
        }

        Spacer(Modifier.height(14.dp))

        if (sections.isEmpty() || sections.all { it.second.isEmpty() }) {
            Text(
                when (selectedGroup) {
                    "Favorites" -> "No favorites yet. Press ★ on a channel card in the phone app, or long-press here is not needed — favorites sync from phone app data."
                    "Recent" -> "Nothing watched yet — open any channel with Centre."
                    else -> "No channels here."
                },
                color = TextMuted,
                fontSize = 16.sp,
                modifier = Modifier.padding(top = 24.dp),
            )
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                sections.forEachIndexed { sectionIndex, (title, sectionChannels) ->
                    if (sectionChannels.isNotEmpty()) {
                        item(key = title) {
                            Column {
                                Text(
                                    title,
                                    color = TextPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 10.dp),
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    items(sectionChannels, key = { it.id }) { channel ->
                                        val isFirstCard = sectionIndex == 0 &&
                                            sectionChannels.indexOf(channel) == 0
                                        TvChannelCard(
                                            channel = channel,
                                            epg = epg[channel.id].orEmpty(),
                                            healthy = channel.id in healthyIds,
                                            broken = channel.id in brokenIds,
                                            firstCardFocusRequester = if (isFirstCard) firstFocusRequester else null,
                                            onFirstCardPlaced = {
                                                if (!focusDone) requestInitialFocus(firstFocusRequester)
                                            },
                                            onClick = { onPlay(channel, sectionChannels) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

        if (numberBuffer.isNotEmpty()) {
            androidx.compose.foundation.layout.Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                Text(numberBuffer, color = Accent, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TvHeaderButton(
    onClick: () -> Unit,
    description: String,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(2.dp, Accent, CircleShape) else Modifier)
            .background(if (focused) SurfaceHover else Color.Transparent, CircleShape),
    ) {
        content()
    }
}

@Composable
private fun TvChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bg = if (selected) Accent else SurfaceCard
    val fg = if (selected) Color(0xFF1A1405) else TextPrimary
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(999.dp)) else Modifier)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (label == "Favorites") {
                Icon(
                    if (selected) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(label, color = fg, fontSize = 17.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            Spacer(Modifier.width(8.dp))
            Text("$count", color = if (selected) fg.copy(alpha = 0.75f) else TextMuted, fontSize = 14.sp)
        }
    }
}

@Composable
private fun TvChannelCard(
    channel: Channel,
    epg: List<Programme>,
    healthy: Boolean,
    broken: Boolean,
    firstCardFocusRequester: FocusRequester?,
    onFirstCardPlaced: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember(channel.id) { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "tvCardScale",
    )
    val (nowProgramme, _) = remember(channel.id, epg) {
        Epg.nowAndNext(epg, System.currentTimeMillis())
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        modifier = Modifier
            .width(232.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(3.dp, Accent, RoundedCornerShape(16.dp)) else Modifier)
            .then(
                if (firstCardFocusRequester != null) {
                    Modifier
                        .focusRequester(firstCardFocusRequester)
                        .onPlaced { onFirstCardPlaced() }
                } else {
                    Modifier
                },
            )
            // NOTE: no explicit .focusable() here — clickable() is already
            // focusable, and a second focusable node swallows D-pad Centre.
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(10.dp)) {
            Box {
                Box(
                    Modifier.fillMaxWidth().height(84.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF4F6F9)),
                    contentAlignment = Alignment.Center,
                ) {
                    ChannelLogoTile(channel, size = 84.dp)
                }
                if (healthy || broken) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(8.dp).size(12.dp)
                            .clip(CircleShape)
                            .background(if (healthy) Color(0xFF3ECF8E) else AccentRed)
                            .border(2.dp, Color.White, CircleShape),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                channel.name,
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (nowProgramme != null) {
                Text(
                    "▶ ${nowProgramme.title} · till ${Epg.formatTime(nowProgramme.endMs)}",
                    color = Accent,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(channel.group, color = TextMuted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
