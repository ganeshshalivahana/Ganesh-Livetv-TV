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

/** HD-enhance chain: Lanczos upscale + mild contrast/brightness (built-ins only).
 *  TV boxes get a gentler 720p cap — weak GPUs stutter at 1440p processing. */
fun enhanceEffects(isTv: Boolean = false): List<Effect> = listOf(
    if (isTv) LanczosResample.scaleToFit(1280, 720) else LanczosResample.scaleToFit(2560, 1440),
    Contrast(1.15f),
    Brightness(0.02f),
)

/**
 * Owns the single ExoPlayer instance for the whole app so playback can
 * continue in the mini-player while the guide is visible. Handles
 * highest-quality track selection, HD-enhance effects with self-healing
 * fallback, behind-live-window recovery, backup-stream fallback, and
 * stream-health reporting.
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
    private var healthyReported = false

    fun play(ch: Channel) {
        val existing = player
        if (existing != null && channel?.id == ch.id && currentUrl == urlAt(ch, altIndex)) {
            existing.playWhenReady = true
            return
        }
        altIndex = 0
        behindRetries = 0
        enhanceDroppedForChannel = false
        error = null
        isBuffering = true
        isPlaying = false
        channel = ch
        startPlayer(ch, urlAt(ch, 0), store.enhanceEnabled())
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
        startPlayer(ch, urlAt(ch, 0), store.enhanceEnabled())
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
        isPlaying = false
        isBuffering = false
        error = null
    }

    private fun urlAt(ch: Channel, index: Int): String {
        val all = listOf(ch.url) + STREAM_FALLBACKS[ch.id].orEmpty()
        return all.getOrElse(index) { ch.url }
    }

    private fun startPlayer(ch: Channel, url: String, useEffects: Boolean) {
        currentUseEffects = useEffects
        currentUrl = url
        healthyReported = false
        player?.release()

        val headers = mutableMapOf<String, String>()
        ch.referrer?.let { headers["Referer"] = it }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(ch.userAgent ?: DEFAULT_STREAM_UA)
            .setDefaultRequestProperties(headers)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
        val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val created = ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setTrackSelector(
                DefaultTrackSelector(appContext).apply {
                    // Always prefer the highest-quality track the source offers.
                    setParameters(
                        buildUponParameters()
                            .setMaxVideoSize(7680, 4320)
                            .setMaxVideoFrameRate(120)
                            .setForceHighestSupportedBitrate(true)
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
                            if (!healthyReported) {
                                healthyReported = true
                                onHealthy(ch.id)
                            }
                        }
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        this@LivePlayerHolder.isPlaying = playing
                    }

                    override fun onPlayerError(playerError: PlaybackException) {
                        val code = playerError.errorCode
                        // Self-healing: effects failed -> recreate plain once.
                        if (currentUseEffects && !enhanceDroppedForChannel &&
                            (code == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
                                code == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
                                code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
                        ) {
                            enhanceDroppedForChannel = true
                            store.setEnhanceEnabled(false)
                            onEnhanceDropped()
                            startPlayer(ch, url, useEffects = false)
                            return
                        }
                        if (code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && behindRetries < 3) {
                            behindRetries++
                            startPlayer(ch, url, currentUseEffects)
                            return
                        }
                        // Backup stream fallback.
                        val alts = STREAM_FALLBACKS[ch.id].orEmpty()
                        if (altIndex < alts.size) {
                            altIndex++
                            behindRetries = 0
                            startPlayer(ch, urlAt(ch, altIndex), currentUseEffects)
                            return
                        }
                        isBuffering = false
                        error = playerError.errorCodeName + ": " +
                            (playerError.cause?.message ?: playerError.message ?: "Stream unavailable")
                        onBroken(ch.id)
                    }
                })
                if (useEffects) {
                    runCatching { setVideoEffects(enhanceEffects(isTvDevice)) }
                }
                setMediaItem(MediaItem.fromUri(url))
                prepare()
                playWhenReady = true
            }
        player = created
    }
}
