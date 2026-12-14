package com.ganesh.livetv

import androidx.compose.runtime.Composable

/**
 * Dedicated Android TV home: all channels in a left list, live muted preview
 * of the focused channel on the right. D-pad Up/Down moves through the list
 * (preview follows focus), Centre opens the channel full-screen, and typing
 * a channel number jumps straight to that channel. Implemented by the shared
 * [SplitBrowseHome] so phone and TV browse identically.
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
    holder: LivePlayerHolder,
    onPlay: (Channel, List<Channel>) -> Unit,
    onOpenGuide: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenMultiView: () -> Unit = {},
    onToggleFavorite: (Channel) -> Unit = {},
) {
    SplitBrowseHome(
        listChannels = channels,
        allChannels = channels,
        epg = epg,
        favorites = favorites,
        healthyIds = healthyIds,
        brokenIds = brokenIds,
        holder = holder,
        isTv = true,
        subtitle = "${channels.size} channels · ${groups.size} groups",
        digitEntry = true,
        onToggleFavorite = onToggleFavorite,
        onWatch = onPlay,
        onOpenGuide = onOpenGuide,
        onOpenTheme = onOpenTheme,
        onOpenSettings = onOpenSettings,
        onOpenMultiView = onOpenMultiView,
    )
}
