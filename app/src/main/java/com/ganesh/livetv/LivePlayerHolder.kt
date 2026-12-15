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

private const val DEFAULT_STREAM_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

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

/** Backup stream URLs tried automatically when the primary source fails. */
private val STREAM_FALLBACKS: Map<String, List<String>> = mapOf(
    "StudioOnePlus.in@SD" to listOf(
        "https://d2gvyg6lvauoko.cloudfront.net/230226/studiooneplus/playlist.m3u8?hdnts=st=1735898689~exp=1835898688~acl=*~hmac=f5fe24724fe05481e3841f9eb5ab8efdee0a3dd83645ae9dcf45703f525bab7b",
    ),
    "NewsX.in@SD" to listOf(
        "https://mumt01.tangotv.in/O5aw8Zn3NEWSX/index.m3u8",
    ),
)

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
        listOf(
            LanczosResample.scaleToFit(2560, 1440),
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
    private var appliedHeaderKey: String? = null

    private var trackSelector: DefaultTrackSelector? = null
    private var repairUrls: List<String> = emptyList()
    private var repairTried = false
    private var repairIndexCache: String? = null
    private val repairScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** User quality cap: "Auto", "1080p", "720p", "480p" or "360p". */
    var qualityCapLabel by mutableStateOf("Auto")
        private set

    fun play(ch: Channel, muted: Boolean = false) {
        currentMuted = muted
        val existing = player
        if (existing != null && channel?.id == ch.id && currentUrl == urlAt(ch, altIndex)) {
            existing.volume = if (muted) 0f else 1f
            existing.playWhenReady = true
            return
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
        if (existing != null && appliedHeaderKey == headerKey(ch)) {
            // Fast path: same headers (the vast majority of channels) — swap
            // the media item on the existing player instead of rebuilding it.
            currentUseEffects = store.enhanceEnabled()
            reload(existing, urlAt(ch, 0))
        } else {
            startPlayer(ch, urlAt(ch, 0), store.enhanceEnabled())
        }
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

    /** Back to automatic track selection (rebuilds with default parameters). */
    fun resetTracks() {
        val ch = channel ?: return
        if (player == null) return
        chosenTracks.clear()
        startPlayer(ch, urlAt(ch, altIndex), store.enhanceEnabled())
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
        altIndex = 0
        behindRetries = 0
        enhanceDroppedForChannel = false
        error = null
        isBuffering = true
        val existing = player
        if (existing != null && appliedHeaderKey == headerKey(ch)) {
            currentUseEffects = store.enhanceEnabled()
            reload(existing, urlAt(ch, 0))
        } else {
            startPlayer(ch, urlAt(ch, 0), store.enhanceEnabled())
        }
    }

    fun setEnhance(on: Boolean) {
        currentUseEffects = on
        runCatching {
            player?.setVideoEffects(if (on) enhanceEffects(isTvDevice) else emptyList())
        }
    }

    fun clearVideoSurface() {
        runCatching { player?.clearVideoSurface() }
    }

    fun stop() {
        wasPlayingBeforeBackground = false
        player?.release()
        player = null
        channel = null
        currentUrl = null
        appliedHeaderKey = null
        isPlaying = false
        isBuffering = false
        error = null
        runCatching {
            appContext.stopService(android.content.Intent(appContext, PlaybackService::class.java))
        }
    }

    /**
     * Sun Gemini's only public feed (ridsys) delivers segments slower than
     * its own ~2.8 Mbps bitrate and occasionally stalls one for 30s+, so it
     * needs deep-buffer treatment: join ~75s behind the live edge with a
     * 90s buffer cushion that absorbs server stalls instead of freezing.
     * The "|slow-live" header-key suffix forces a player rebuild (with the
     * matching load control / timeouts) only when entering/leaving it.
     */
    private fun isSlowLiveChannel(ch: Channel): Boolean = ch.id == "SunGemini.in@SD"

    private fun headerKey(ch: Channel): String =
        (ch.userAgent ?: DEFAULT_STREAM_UA) + "|" + (ch.referrer ?: "") +
            if (isSlowLiveChannel(ch)) "|slow-live" else "" +
            "|perf:" + store.perfMode()

    private fun mediaItemFor(url: String): MediaItem {
        val ch = channel ?: return MediaItem.fromUri(url)
        return if (isSlowLiveChannel(ch)) {
            MediaItem.Builder()
                .setUri(url)
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(75_000)
                        .setMinOffsetMs(30_000)
                        .setMaxOffsetMs(120_000)
                        .setMinPlaybackSpeed(0.92f)
                        .setMaxPlaybackSpeed(1.15f)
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
     * http/https scheme swap) and try those before giving up.
     */
    private fun findRepairUrls(ch: Channel): List<String> {
        val swapped = when {
            ch.url.startsWith("http://") -> "https://" + ch.url.removePrefix("http://")
            ch.url.startsWith("https://") -> "http://" + ch.url.removePrefix("https://")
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
            return conn.inputStream.use { it.bufferedReader().readText() }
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
        appliedHeaderKey = headerKey(ch)
        player?.release()

        val headers = mutableMapOf<String, String>()
        ch.referrer?.let { headers["Referer"] = it }
        val slowLive = isSlowLiveChannel(ch)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(ch.userAgent ?: DEFAULT_STREAM_UA)
            .setDefaultRequestProperties(headers)
            .setConnectTimeoutMs(if (slowLive) 20_000 else 15_000)
            .setReadTimeoutMs(if (slowLive) 30_000 else 15_000)
            .setAllowCrossProtocolRedirects(true)
        val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val created = ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(
                if (slowLive) {
                    // Slow-server cushion (see isSlowLiveChannel): deep
                    // buffer so multi-second segment stalls don't freeze.
                    DefaultLoadControl.Builder()
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .setBufferDurationsMs(8_000, 90_000, 2_000, 6_000)
                        .build()
                } else if (store.perfMode() == "stable") {
                    // Stable preset: deep buffer, slower to start, fewer freezes.
                    DefaultLoadControl.Builder()
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .setBufferDurationsMs(8_000, 45_000, 2_000, 5_000)
                        .build()
                } else {
                    // Fast first frame for live: tiny startup thresholds so
                    // zaps show picture as soon as the first segment lands.
                    DefaultLoadControl.Builder()
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .setBufferDurationsMs(3_000, 12_000, 600, 1_200)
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
                        if (currentUseEffects && !enhanceDroppedForChannel &&
                            (code == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
                                code == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
                                code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
                        ) {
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
                            repairScope.launch {
                                val alts = withContext(Dispatchers.IO) { findRepairUrls(chNow) }
                                if (channel?.id != chNow.id) return@launch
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
                    runCatching { setVideoEffects(enhanceEffects(isTvDevice)) }
                }
                volume = if (currentMuted) 0f else 1f
                setMediaItem(mediaItemFor(url))
                prepare()
                playWhenReady = true
            }
        player = created
    }
}
