package com.ganesh.livetv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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

/** Backup stream URLs tried automatically when the primary source fails. */
private val STREAM_FALLBACKS: Map<String, List<String>> = mapOf(
    "StudioOnePlus.in@SD" to listOf(
        "https://d2gvyg6lvauoko.cloudfront.net/230226/studiooneplus/playlist.m3u8?hdnts=st=1735898689~exp=1835898688~acl=*~hmac=f5fe24724fe05481e3841f9eb5ab8efdee0a3dd83645ae9dcf45703f525bab7b",
    ),
    "NewsX.in@SD" to listOf(
        "https://mumt01.tangotv.in/O5aw8Zn3NEWSX/index.m3u8",
    ),
    "ZeeTelugu.in@HD" to listOf(
        "https://da86m1sqpm3o0.cloudfront.net/260723/smil:zeetelugu.smil/playlist.m3u8",
    ),
)

/**
 * HD-enhance chain. TV boxes get contrast/brightness only (Lanczos resample
 * is too heavy for weak TV GPUs); phones get Lanczos upscale + contrast.
 */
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
        player?.release()
        player = null
        channel = null
        currentUrl = null
        appliedHeaderKey = null
        isPlaying = false
        isBuffering = false
        error = null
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
            if (isSlowLiveChannel(ch)) "|slow-live" else ""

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
        val all = listOf(ch.url) + STREAM_FALLBACKS[ch.id].orEmpty()
        return all.getOrElse(index) { ch.url }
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
                    // Phones may select up to 8K; TV boxes are capped at the
                    // panel's 1080p so they never waste seconds decoding an
                    // oversized rendition they cannot display. Adaptive
                    // selection still picks a fast-start track and ramps up.
                    setParameters(
                        buildUponParameters()
                            .setMaxVideoSize(
                                if (isTvDevice) 1920 else 7680,
                                if (isTvDevice) 1080 else 4320,
                            )
                            .setMaxVideoFrameRate(120)
                            .build(),
                    )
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
                        // Backup stream fallback.
                        val alts = STREAM_FALLBACKS[chNow.id].orEmpty()
                        if (altIndex < alts.size) {
                            altIndex++
                            behindRetries = 0
                            reload(p, urlAt(chNow, altIndex))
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
