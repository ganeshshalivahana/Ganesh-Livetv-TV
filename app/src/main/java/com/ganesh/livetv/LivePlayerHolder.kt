@file:OptIn(markerClass = [UnstableApi::class])
@file:SuppressLint("UnsafeOptInUsageError")
package com.ganesh.livetv
import android.annotation.SuppressLint
import androidx.media3.common.util.UnstableApi

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.LanczosResample
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.cancelChildren

/** Cap for the auto-repair index download (iptv-org India list is a few MB). */
private const val MAX_REPAIR_INDEX_BYTES = 8 * 1024 * 1024

private const val DEFAULT_STREAM_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

/** Next fullscreen video-size mode when cycled: fill -> fit -> stretch -> fill. */
fun nextVideoAspectMode(current: String): String = when (current) {
    "fill" -> "fit"
    "fit" -> "stretch"
    else -> "fill"
}

/** Human label for a fullscreen video-size mode (player toast / button). */
fun videoAspectLabel(mode: String): String = when (mode) {
    "fit" -> "Fit screen (full frame)"
    "stretch" -> "Stretch to fill screen"
    else -> "Fill screen (crop)"
}

/** One selectable audio/subtitle track (for the player Tracks dialog). */
data class TrackOption(val type: Int, val groupIndex: Int, val trackIndex: Int, val label: String)

/** Snapshot of live stream stats for the player Stream-info overlay. */
data class StreamInfo(
    val resolution: String,
    val fps: Int,
    val bitrateKbps: Int,
    val bufferedSec: Int,
    val behindLiveSec: Int,
)

/**
 * Error codes the HD-enhance effect chain can plausibly cause. When one of
 * these fires while enhance is on, the holder drops enhance and reloads once
 * (self-healing) instead of surfacing a dead player. FAILED_RUNTIME_CHECK is
 * included: the Lanczos/contrast effects can fail an internal runtime check
 * (e.g. when the surface is resized moving preview -> player on phones),
 * which previously left the channel stuck on an error screen.
 */
// NOTE: BEHIND_LIVE_WINDOW is deliberately NOT here — live-window drift is
// handled by its own bounded seek-retry path and must not disable HD enhance
// permanently for an unrelated failure.
internal fun isEnhanceFailure(errorCode: Int): Boolean =
    errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK

/**
 * Backup stream URLs tried automatically when the primary source fails.
 * Only unsigned, public feeds belong here: a previously committed signed CDN
 * URL (bearer token in source/APK, replayable by anyone) was removed in the
 * audit — rotate/revoke it provider-side; git history still contains it.
 */
private val STREAM_FALLBACKS: Map<String, List<String>> = mapOf(
    "NewsX.in@SD" to listOf(
        "https://mumt01.tangotv.in/O5aw8Zn3NEWSX/index.m3u8",
    ),
)

/**
 * DefaultLoadControl durations (minBuffer, maxBuffer, bufferForPlayback,
 * bufferForPlaybackAfterRebuffer) per profile. Media3 validates
 * minBuffer >= both playback thresholds: a slow-live profile with
 * afterRebuffer > minBuffer crashed the app on TV startup (2026-12-15).
 * Kept as constants so unit tests can pin the invariant.
 */
internal val FAST_BUFFER_DURATIONS_MS = intArrayOf(3_000, 12_000, 600, 1_200)
internal val STABLE_BUFFER_DURATIONS_MS = intArrayOf(8_000, 45_000, 2_000, 5_000)
internal val SLOW_LIVE_BUFFER_DURATIONS_MS = intArrayOf(10_000, 120_000, 3_000, 7_000)

/**
 * Byte ceilings paired with the duration profiles: with time-over-size
 * prioritized the duration binds first at nominal bitrates, but a
 * high-bitrate variant would otherwise buffer 100+ MB on the 2 GB TV box.
 * Sized so each profile's nominal bitrate still reaches its duration cap.
 */
internal const val FAST_TARGET_BUFFER_BYTES = 8 * 1024 * 1024
internal const val STABLE_TARGET_BUFFER_BYTES = 24 * 1024 * 1024
internal const val SLOW_LIVE_TARGET_BUFFER_BYTES = 48 * 1024 * 1024

/**
 * HD-enhance chain. TV boxes get contrast/brightness only (Lanczos resample
 * is too heavy for weak TV GPUs); phones get Lanczos upscale + contrast.
 * Contrast 1.15 intentionally exceeds the annotated 0..1 range for a
 * stronger effect (verified working on device; self-healing drops the
 * chain entirely if a device ever rejects it).
 */
@android.annotation.SuppressLint("Range")
fun enhanceEffects(isTv: Boolean = false): List<Effect> =
    if (isTv) {
        listOf(Contrast(1.15f), Brightness(0.02f))
    } else {
        // Capped at 1080p target (was 2560x1440): the phone panel/compositor
        // downscales anyway, and 1440p Lanczos cost ~1.8x the pixels/frame.
        listOf(
            LanczosResample.scaleToFit(1920, 1080),
            Contrast(1.15f),
            Brightness(0.02f),
        )
    }

/**
 * Owns the single ExoPlayer instance for the whole app so playback can
 * continue in the mini-player while the guide is visible. Channel switches
 * reuse the same player (fast path) unless HTTP headers change, which keeps
 * zap latency low. Handles enhance self-healing, behind-live-window
 * recovery, backup-stream fallback, and stream-health reporting.
 */
class LivePlayerHolder(
    context: Context,
    private val store: Store,
    private val onHealthy: (String) -> Unit,
    private val onBroken: (String) -> Unit,
    private val onEnhanceDropped: () -> Unit,
) {
    private val appContext = context.applicationContext

    private val isTvDevice: Boolean = run {
        val uiMode = appContext.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager
        uiMode?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            appContext.packageManager.hasSystemFeature("android.software.leanback")
    }

    var player: ExoPlayer? by mutableStateOf(null)
        private set
    var channel: Channel? by mutableStateOf(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isBuffering by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var altIndex = 0
    private var behindRetries = 0
    private var enhanceDroppedForChannel = false
    private var currentUrl: String? = null
    private var currentUseEffects = false
    private var currentMuted = false
    private var healthyReported = false
    private var appliedLoadKey: String? = null

    private var trackSelector: DefaultTrackSelector? = null
    private var repairUrls: List<String> = emptyList()
    private var repairTried = false
    private var repairIndexCache: String? = null
    private val repairJob = SupervisorJob()
    private val repairScope = CoroutineScope(repairJob + Dispatchers.Main)

    /** Bumped on every new playback attempt; stale async repair results check it. */
    private var playbackGeneration = 0

    /** The PlayerView currently attached to [player] (preview or fullscreen). */
    private var boundPlayerView: PlayerView? = null

    /**
     * Attach [player] to [view] via Media3's switchTargetView (new view first,
     * old view detached after) instead of a bare `view.player = …` assignment.
     * With a single shared player moving between the home preview and the
     * fullscreen player, Compose disposal order is unspecified; a bare
     * assignment can let the dying view clear/repoint the surface, leaving
     * black/frozen video or stalling the main thread. Both views must call
     * this (factory + update) and [unbindPlayerView] on release.
     */
    fun bindPlayerView(view: PlayerView) {
        val p = player ?: return
        val old = boundPlayerView
        if (old === view) {
            // Same view, possibly a NEW player instance (rebuild zap): Media3's
            // switchTargetView returns immediately when old == new WITHOUT
            // setting the player, which would leave this view attached to the
            // old released player (black screen, endless buffering). Assign
            // directly in that case (setPlayer handles the instance switch).
            if (view.player !== p) view.player = p
            return
        }
        PlayerView.switchTargetView(p, old, view)
        boundPlayerView = view
    }

    /** Detach [view] only if it is still the bound target (a newer view may have taken over). */
    fun unbindPlayerView(view: PlayerView) {
        if (boundPlayerView === view) {
            view.player = null
            boundPlayerView = null
        }
    }

    /** User quality cap: "Auto", "1080p", "720p", "480p" or "360p". */
    var qualityCapLabel by mutableStateOf("Auto")
        private set

    /**
     * Fullscreen video size: "fill" (crop-to-fill the whole screen, default),
     * "fit" (whole frame, may letterbox) or "stretch" (fill exactly, distorted).
     * Persisted so the choice applies on every TV/phone and survives restarts.
     */
    var videoAspectMode by mutableStateOf(store.videoAspectMode())
        private set

    fun cycleVideoAspectMode(): String {
        val next = nextVideoAspectMode(videoAspectMode)
        videoAspectMode = next
        store.setVideoAspectMode(next)
        return next
    }

    fun play(ch: Channel, muted: Boolean = false) {
        currentMuted = muted
        val existing = player
        // Fast return only for a healthy already-loaded player: after a
        // terminal error/state-idle the same condition must fall through and
        // actually reload instead of leaving the stale error on screen.
        if (existing != null && channel?.id == ch.id && currentUrl == urlAt(ch, altIndex) &&
            error == null && existing.playbackState != Player.STATE_IDLE
        ) {
            existing.volume = if (muted) 0f else 1f
            existing.playWhenReady = true
            return
        }
        // New playback attempt: invalidate any in-flight auto-repair result.
        playbackGeneration++
        if (channel?.id != ch.id) {
            // Recording is tied to the channel being played: zapping (incl.
            // home-preview focus changes) stops it instead of silently
            // continuing to record the previous channel's URL forever.
            Recorder.stop()
            // Per-channel track picks/overrides must not leak into the next
            // channel on the fast-path reused selector. Skipped when the user
            // made no manual pick: setParameters then would only re-trigger
            // track reselection on every zap for no benefit.
            if (chosenTracks.isNotEmpty()) {
                chosenTracks.clear()
                trackSelector?.let { ts ->
                    runCatching {
                        ts.setParameters(
                            ts.buildUponParameters()
                                .clearSelectionOverrides(C.TRACK_TYPE_AUDIO)
                                .clearSelectionOverrides(C.TRACK_TYPE_VIDEO)
                                .clearSelectionOverrides(C.TRACK_TYPE_TEXT)
                                .build(),
                        )
                    }
                }
            }
        }
        altIndex = 0
        behindRetries = 0
        enhanceDroppedForChannel = false
        healthyReported = false
        repairUrls = emptyList()
        repairTried = false
        error = null
        isBuffering = true
        isPlaying = false
        channel = ch
        requestPlayback(ch, urlAt(ch, 0))
    }

    /** Mute/unmute the already-loaded channel without restarting it. */
    fun setMuted(muted: Boolean) {
        currentMuted = muted
        runCatching { player?.volume = if (muted) 0f else 1f }
    }

    fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    private var wasPlayingBeforeBackground = false

    /** Pause on app-background (unless background audio is enabled). */
    fun pauseForBackground() {
        wasPlayingBeforeBackground = player?.isPlaying == true
        runCatching { player?.pause() }
    }

    /** Resume if we auto-paused for backgrounding (never overrides a manual pause). */
    fun resumeFromBackground() {
        if (wasPlayingBeforeBackground) {
            runCatching { player?.play() }
        }
        wasPlayingBeforeBackground = false
    }

    // ---- quality cap ---------------------------------------------------------
    private fun capSize(label: String): Pair<Int, Int> = when (label) {
        "1080p" -> 1920 to 1080
        "720p" -> 1280 to 720
        "480p" -> 854 to 480
        "360p" -> 640 to 360
        else -> if (isTvDevice && store.perfMode() == "stable") 1280 to 720
        else if (isTvDevice) 1920 to 1080 else 7680 to 4320
    }

    fun setQualityCap(label: String) {
        qualityCapLabel = label
        val ts = trackSelector ?: return
        val (w, h) = capSize(label)
        runCatching {
            ts.setParameters(ts.buildUponParameters().setMaxVideoSize(w, h).build())
        }
    }

    /** Rebuild the current player so a new performance mode takes effect now. */
    fun applyPerfMode() {
        val ch = channel ?: return
        if (player == null) return
        // No-op when the applied profile already matches (mode unchanged):
        // a rebuild discards decoder, allocator and bandwidth estimates.
        if (appliedLoadKey == loadControlKey(ch)) return
        startPlayer(ch, urlAt(ch, altIndex), store.enhanceEnabled())
    }

    // ---- audio / subtitle tracks ----------------------------------------------
    fun trackOptions(type: Int): List<TrackOption> {
        val p = player ?: return emptyList()
        val out = mutableListOf<TrackOption>()
        p.currentTracks.groups.forEachIndexed { gIdx, group ->
            if (group.type == type) {
                for (tIdx in 0 until group.length) {
                    val f = group.getTrackFormat(tIdx)
                    val parts = listOfNotNull(
                        f.label?.takeIf { it.isNotBlank() },
                        f.language?.takeIf { it.isNotBlank() },
                        if (f.bitrate > 0) "${f.bitrate / 1000} kbps" else null,
                        if (type == C.TRACK_TYPE_VIDEO && f.width > 0) {
                            "${f.width}x${f.height} @${f.frameRate.toInt()}fps"
                        } else null,
                    )
                    out += TrackOption(type, gIdx, tIdx, parts.joinToString(" · ").ifBlank { "Track ${tIdx + 1}" })
                }
            }
        }
        return out
    }

    // Selection overrides are not readable back from the selector, so the
    // holder remembers what the user picked (per track type) for checkmarks.
    private val chosenTracks = mutableMapOf<Int, TrackOption>()

    fun selectedTrack(type: Int): TrackOption? = chosenTracks[type]

    fun selectTrack(opt: TrackOption) {
        val ts = trackSelector ?: return
        val p = player ?: return
        val group = p.currentTracks.groups.getOrNull(opt.groupIndex) ?: return
        runCatching {
            ts.setParameters(
                ts.buildUponParameters()
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, opt.trackIndex))
                    .build(),
            )
            chosenTracks[opt.type] = opt
        }
    }

    /** Clear the manual override for one track type (back to auto for it). */
    fun clearTrackSelection(type: Int) {
        val ts = trackSelector ?: return
        runCatching {
            ts.setParameters(ts.buildUponParameters().clearSelectionOverrides(type).build())
            chosenTracks.remove(type)
        }
    }

    /**
     * Back to automatic track selection. Clears overrides in place (same
     * selective pattern as the zap path in [play]); previously this rebuilt
     * the whole player — new selector, codecs and bandwidth meter — just
     * to drop a manual pick.
     */
    fun resetTracks() {
        if (chosenTracks.isEmpty()) return
        chosenTracks.clear()
        val ts = trackSelector ?: return
        runCatching {
            ts.setParameters(
                ts.buildUponParameters()
                    .clearSelectionOverrides(C.TRACK_TYPE_AUDIO)
                    .clearSelectionOverrides(C.TRACK_TYPE_VIDEO)
                    .clearSelectionOverrides(C.TRACK_TYPE_TEXT)
                    .build(),
            )
        }
    }

    // ---- timeshift (pause live / rewind / back-to-live) ------------------------
    fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val pos = p.currentPosition
        if (pos == C.TIME_UNSET) return
        p.seekTo((pos + deltaMs).coerceAtLeast(0L))
    }

    fun seekToLive() {
        val p = player ?: return
        runCatching { p.seekToDefaultPosition() }
        p.play()
    }

    fun streamInfo(): StreamInfo {
        val p = player ?: return StreamInfo("", 0, 0, 0, 0)
        val size = runCatching { p.videoSize }.getOrNull()
        val fmt = runCatching { p.videoFormat }.getOrNull()
        val res = when {
            size != null && size.width > 0 -> "${size.width}x${size.height}"
            fmt != null && fmt.width > 0 -> "${fmt.width}x${fmt.height}"
            else -> ""
        }
        val fps = if (fmt != null && fmt.frameRate > 0f) fmt.frameRate.toInt() else 0
        val pos = p.currentPosition.takeIf { it != C.TIME_UNSET } ?: 0L
        val bufferedAhead = (p.bufferedPosition - pos).coerceAtLeast(0L)
        val dur = p.duration
        val behind = if (dur != C.TIME_UNSET && dur > 0) (dur - pos).coerceAtLeast(0L) else 0L
        return StreamInfo(
            resolution = res,
            fps = fps,
            bitrateKbps = (fmt?.bitrate ?: 0) / 1000,
            bufferedSec = (bufferedAhead / 1000).toInt(),
            behindLiveSec = (behind / 1000).toInt(),
        )
    }

    fun retry() {
        val ch = channel ?: return
        playbackGeneration++
        altIndex = 0
        behindRetries = 0
        enhanceDroppedForChannel = false
        error = null
        isBuffering = true
        requestPlayback(ch, urlAt(ch, 0))
    }

    fun setEnhance(on: Boolean) {
        currentUseEffects = on
        val p = player ?: return
        val result = runCatching {
            p.setVideoEffects(if (on) enhanceEffects(isTvDevice) else emptyList())
        }
        // Synchronous rejection (some GPUs/surfaces): don't leave the UI and
        // store claiming enhance is on when no effects were applied.
        if (on && result.isFailure) {
            currentUseEffects = false
            store.setEnhanceEnabled(false)
            onEnhanceDropped()
        }
    }

    fun clearVideoSurface() {
        runCatching { player?.clearVideoSurface() }
    }

    fun stop() {
        wasPlayingBeforeBackground = false
        Recorder.stop()
        playbackGeneration++
        repairScope.coroutineContext.cancelChildren()
        repairJob.cancel()
        repairIndexCache = null
        // Release the static bridge refs so holder/store/index cache are not
        // retained after the Activity is destroyed.
        if (PlaybackBridge.holder === this) {
            PlaybackBridge.holder = null
            PlaybackBridge.store = null
        }
        boundPlayerView = null
        chosenTracks.clear()
        player?.release()
        player = null
        channel = null
        currentUrl = null
        appliedLoadKey = null
        isPlaying = false
        isBuffering = false
        error = null
        runCatching {
            appContext.stopService(android.content.Intent(appContext, PlaybackService::class.java))
        }
    }

    /**
     * Sun Gemini's only public feed (ridsys) delivers segments slower than
     * its own ~2.7 Mbps bitrate: measured 2026-12-15 at ~1.1 Mbps average
     * sequential delivery with individual 2s segments taking 9-14s, i.e.
     * below realtime much of the time, especially in prime time. No other
     * public mirror exists (iptv-org lists the same ridsys URL). So it needs
     * deep-buffer treatment tuned to ride out burst/trickle cycles: join
     * ~105s behind the live edge (the media playlist window is only ~180s)
     * with a 120s buffer cushion so fast bursts are banked, while the
     * resume threshold stays short (7s) so a freeze ends as soon as a
     * little media lands instead of one long spinner. (A 15s resume
     * threshold was tried on-device 2026-12-15 and produced 45s+ freezes
     * at prime-time trickle rates.) The "slow" load-control
     * key forces a player rebuild (matching load control/timeouts) only
     * when entering/leaving it; UA/Referer-only changes swap the media
     * source factory on the existing player instead.
     */
    private fun isSlowLiveChannel(ch: Channel): Boolean = ch.id == "SunGemini.in@SD"

    /** Load-control-affecting key: changing it needs a full player rebuild. */
    private fun loadControlKey(ch: Channel): String =
        (if (isSlowLiveChannel(ch)) "slow" else "normal") + "|perf:" + store.perfMode()

    /**
     * UA/Referer for the NEXT data source the player creates. Media3 1.8 has
     * no runtime setMediaSourceFactory (the impl's factory is final), so the
     * player is built once with a factory that snapshots these volatile
     * fields at data-source creation time; updating them before
     * setMediaItem switches headers for the new channel without releasing
     * and recreating ExoPlayer + its decoders on every such zap.
     */
    @Volatile private var currentUserAgent: String = DEFAULT_STREAM_UA
    @Volatile private var currentReferrer: String? = null

    private fun headerDataSourceFactory(connectMs: Int, readMs: Int): androidx.media3.datasource.DataSource.Factory =
        object : androidx.media3.datasource.DataSource.Factory {
            override fun createDataSource(): androidx.media3.datasource.DataSource {
                val ds = DefaultHttpDataSource.Factory()
                    .setUserAgent(currentUserAgent)
                    .setConnectTimeoutMs(connectMs)
                    .setReadTimeoutMs(readMs)
                    .setAllowCrossProtocolRedirects(true)
                    .createDataSource()
                currentReferrer?.let { ds.setRequestProperty("Referer", it) }
                return ds
            }
        }

    private fun applySourceHeaders(ch: Channel) {
        currentUserAgent = ch.userAgent ?: DEFAULT_STREAM_UA
        currentReferrer = ch.referrer
    }

    /**
     * Start [url] on the existing player when only UA/Referer changed (the
     * header factory picks the new values up for the new media item). Full
     * rebuild only when the load-control profile (slow-live/perf) changes.
     */
    private fun requestPlayback(ch: Channel, url: String) {
        val existing = player
        if (existing != null && appliedLoadKey == loadControlKey(ch)) {
            applySourceHeaders(ch)
            currentUseEffects = store.enhanceEnabled()
            reload(existing, url)
        } else {
            startPlayer(ch, url, store.enhanceEnabled())
        }
    }

    private fun mediaItemFor(url: String): MediaItem {
        val ch = channel ?: return MediaItem.fromUri(url)
        return if (isSlowLiveChannel(ch)) {
            MediaItem.Builder()
                .setUri(url)
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(105_000)
                        .setMinOffsetMs(45_000)
                        .setMaxOffsetMs(150_000)
                        .setMinPlaybackSpeed(0.94f)
                        .setMaxPlaybackSpeed(1.08f)
                        .build(),
                )
                .build()
        } else {
            MediaItem.fromUri(url)
        }
    }

    private fun urlAt(ch: Channel, index: Int): String {
        val all = listOf(ch.url) + STREAM_FALLBACKS[ch.id].orEmpty() + repairUrls
        return all.getOrElse(index) { ch.url }
    }

    /**
     * Auto-repair: when every known URL for a channel fails, hunt the
     * iptv-org India index for other feeds of the same tvg-id (plus an
     * http->https scheme upgrade) and try those before giving up.
     */
    private fun findRepairUrls(ch: Channel): List<String> {
        // Upgrade-only: never downgrade an https stream to cleartext http
        // (URLs can carry signed query tokens; the LAN may be hostile).
        val swapped = when {
            ch.url.startsWith("http://") -> "https://" + ch.url.removePrefix("http://")
            else -> null
        }
        val found = mutableListOf<String>()
        swapped?.let { found += it }
        try {
            val text = repairIndexCache
                ?: fetchTextBlocking("https://iptv-org.github.io/iptv/countries/in.m3u")
                    .also { if (it.isNotBlank()) repairIndexCache = it }
            val base = ch.id.substringBefore('@')
            var pendingMatch = false
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.startsWith("#EXTINF")) {
                    pendingMatch = line.contains("tvg-id=\"$ch.id\"") ||
                        line.contains("tvg-id=\"$base\"") ||
                        line.contains("tvg-id=\"$base@")
                } else if (pendingMatch && line.isNotEmpty() && !line.startsWith("#")) {
                    if (line != ch.url && line !in found &&
                        line !in STREAM_FALLBACKS[ch.id].orEmpty()
                    ) {
                        found += line
                    }
                    pendingMatch = false
                }
            }
        } catch (_: Exception) {
        }
        return found.distinct().take(3)
    }

    private fun fetchTextBlocking(url: String): String {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", DEFAULT_STREAM_UA)
        }
        try {
            if (conn.responseCode !in 200..299) return ""
            // Capped: a hostile/redirected endpoint streaming unbounded data
            // must not OOM the process (the index is only a few MB).
            return conn.inputStream.use { input ->
                readCappedBytes(input, MAX_REPAIR_INDEX_BYTES)?.toString(Charsets.UTF_8) ?: ""
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun reload(p: ExoPlayer, url: String) {
        currentUrl = url
        healthyReported = false
        error = null
        isBuffering = true
        p.volume = if (currentMuted) 0f else 1f
        p.setMediaItem(mediaItemFor(url))
        p.prepare()
        p.playWhenReady = true
    }

    private fun startPlayer(ch: Channel, url: String, useEffects: Boolean) {
        currentUseEffects = useEffects
        currentUrl = url
        healthyReported = false
        appliedLoadKey = loadControlKey(ch)
        applySourceHeaders(ch)
        player?.release()

        val slowLive = isSlowLiveChannel(ch)
        val created = ExoPlayer.Builder(appContext)
            // Start zaps at a conservative bitrate estimate: the adaptive
            // selector's fast initial pick otherwise downloads the first
            // (often high-bitrate) segment slowly, delaying first frame.
            // It ramps up within seconds as real bandwidth samples arrive.
            .setBandwidthMeter(
                androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
                    .Builder(appContext)
                    .setInitialBitrateEstimate(1_500_000)
                    .build(),
            )
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    headerDataSourceFactory(
                        connectMs = if (slowLive) 20_000 else 15_000,
                        readMs = if (slowLive) 30_000 else 15_000,
                    ),
                ),
            )
            .setLoadControl(
                if (slowLive) {
                    // Slow-server cushion (see isSlowLiveChannel): bank as
                    // much as the ~180s playlist window allows, but start
                    // after 3s and resume after a 7s bank so freezes end
                    // quickly when the server trickles.
                    DefaultLoadControl.Builder()
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .setBufferDurationsMs(
                            SLOW_LIVE_BUFFER_DURATIONS_MS[0], SLOW_LIVE_BUFFER_DURATIONS_MS[1],
                            SLOW_LIVE_BUFFER_DURATIONS_MS[2], SLOW_LIVE_BUFFER_DURATIONS_MS[3],
                        )
                        .setTargetBufferBytes(SLOW_LIVE_TARGET_BUFFER_BYTES)
                        .build()
                } else if (store.perfMode() == "stable") {
                    // Stable preset: deep buffer, slower to start, fewer freezes.
                    DefaultLoadControl.Builder()
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .setBufferDurationsMs(
                            STABLE_BUFFER_DURATIONS_MS[0], STABLE_BUFFER_DURATIONS_MS[1],
                            STABLE_BUFFER_DURATIONS_MS[2], STABLE_BUFFER_DURATIONS_MS[3],
                        )
                        .setTargetBufferBytes(STABLE_TARGET_BUFFER_BYTES)
                        .build()
                } else {
                    // Fast first frame for live: tiny startup thresholds so
                    // zaps show picture as soon as the first segment lands.
                    DefaultLoadControl.Builder()
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .setBufferDurationsMs(
                            FAST_BUFFER_DURATIONS_MS[0], FAST_BUFFER_DURATIONS_MS[1],
                            FAST_BUFFER_DURATIONS_MS[2], FAST_BUFFER_DURATIONS_MS[3],
                        )
                        .setTargetBufferBytes(FAST_TARGET_BUFFER_BYTES)
                        .build()
                },
            )
            .setTrackSelector(
                DefaultTrackSelector(appContext).apply {
                    // Device/quality-cap-aware ceiling (see capSize): TV boxes
                    // never decode renditions beyond the panel/cap. Adaptive
                    // selection still picks a fast-start track and ramps up.
                    val (capW, capH) = capSize(qualityCapLabel)
                    setParameters(
                        buildUponParameters()
                            .setMaxVideoSize(capW, capH)
                            .setMaxVideoFrameRate(120)
                            .build(),
                    )
                    trackSelector = this
                },
            )
            .build()
            .apply {
                setHandleAudioBecomingNoisy(true)
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        isBuffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                        if (state == Player.STATE_READY) {
                            isBuffering = false
                            error = null
                            val chNow = channel
                            if (!healthyReported && chNow != null) {
                                healthyReported = true
                                onHealthy(chNow.id)
                            }
                        }
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        this@LivePlayerHolder.isPlaying = playing
                    }

                    override fun onPlayerError(playerError: PlaybackException) {
                        val chNow = channel ?: return
                        val p = player ?: return
                        val code = playerError.errorCode
                        // Self-healing: effects failed -> drop them and reload.
                        if (currentUseEffects && !enhanceDroppedForChannel && isEnhanceFailure(code)) {
                            enhanceDroppedForChannel = true
                            store.setEnhanceEnabled(false)
                            onEnhanceDropped()
                            currentUseEffects = false
                            runCatching { p.setVideoEffects(emptyList()) }
                            reload(p, urlAt(chNow, altIndex))
                            return
                        }
                        if (code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && behindRetries < 3) {
                            behindRetries++
                            runCatching { p.seekToDefaultPosition() }
                            return
                        }
                        // Backup streams: built-in fallbacks, then auto-repair.
                        val totalAlts = STREAM_FALLBACKS[chNow.id].orEmpty().size + repairUrls.size
                        if (altIndex < totalAlts) {
                            altIndex++
                            behindRetries = 0
                            reload(p, urlAt(chNow, altIndex))
                            return
                        }
                        if (!repairTried) {
                            repairTried = true
                            isBuffering = true
                            val gen = playbackGeneration
                            repairScope.launch {
                                val alts = withContext(Dispatchers.IO) { findRepairUrls(chNow) }
                                // Stale repair (user retried/zapped meanwhile,
                                // incl. back to this same channel): drop it
                                // instead of hijacking the fresh playback.
                                if (gen != playbackGeneration || channel?.id != chNow.id) return@launch
                                if (alts.isEmpty()) {
                                    isBuffering = false
                                    error = playerError.errorCodeName + ": " +
                                        (playerError.cause?.message ?: playerError.message ?: "Stream unavailable")
                                    onBroken(chNow.id)
                                    return@launch
                                }
                                repairUrls = alts
                                altIndex++
                                behindRetries = 0
                                val pl = player
                                if (pl != null) reload(pl, urlAt(chNow, altIndex))
                            }
                            return
                        }
                        isBuffering = false
                        error = playerError.errorCodeName + ": " +
                            (playerError.cause?.message ?: playerError.message ?: "Stream unavailable")
                        onBroken(chNow.id)
                    }
                })
                if (useEffects) {
                    runCatching { setVideoEffects(enhanceEffects(isTvDevice)) }.onFailure {
                        // Keep holder/store/UI in sync when the device rejects
                        // the effect chain synchronously.
                        currentUseEffects = false
                        store.setEnhanceEnabled(false)
                        onEnhanceDropped()
                    }
                }
                volume = if (currentMuted) 0f else 1f
                setMediaItem(mediaItemFor(url))
                prepare()
                playWhenReady = true
            }
        player = created
    }
}
