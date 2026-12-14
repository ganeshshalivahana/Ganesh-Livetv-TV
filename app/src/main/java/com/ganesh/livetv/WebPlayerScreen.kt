package com.ganesh.livetv

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

// Mobile UA: SunNXT's mobile web player hydrates/interacts correctly in a
// phone-width WebView (desktop UA caused React hydration errors and dead taps).
private const val DESKTOP_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Mobile Safari/537.36"

/**
 * Plays a channel that only exists inside a web player (SunNXT live pages for
 * Sun Gemini Movies/Comedy/Life/Music). The user signs in once with a free
 * SunNXT account inside this WebView; cookies persist across visits.
 * URLs in the playlist use the "webview:<https-url>" scheme.
 */
@Composable
fun WebPlayerScreen(
    channel: Channel,
    queue: List<Channel>,
    isFavorite: Boolean,
    onToggleFavorite: (Channel) -> Unit,
    onChannelChange: (Channel) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val view = LocalView.current
    val pageUrl = channel.url.removePrefix("webview:")

    var progress by remember { mutableIntStateOf(0) }
    var customView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var isFullscreen by remember { mutableStateOf(false) }
    var webViewHolder by remember { mutableStateOf<WebView?>(null) }

    fun setFullscreen(value: Boolean) {
        isFullscreen = value
        val act = activity ?: return
        act.requestedOrientation = if (value) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val controller = WindowInsetsControllerCompat(act.window, view)
        if (value) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    fun exitCustomView() {
        customViewCallback?.onCustomViewHidden()
        customView = null
        customViewCallback = null
        if (isFullscreen) setFullscreen(false)
    }

    DisposableEffect(Unit) {
        activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let {
                WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars())
            }
            webViewHolder?.destroy()
        }
    }

    BackHandler {
        when {
            customView != null -> exitCustomView()
            isFullscreen -> setFullscreen(false)
            else -> onBack()
        }
    }

    val indexInQueue = remember(queue, channel) { queue.indexOfFirst { it.id == channel.id } }
    fun zap(delta: Int) {
        if (queue.isEmpty()) return
        val from = if (indexInQueue < 0) 0 else indexInQueue
        val next = queue[(from + delta).mod(queue.size)]
        if (next.id != channel.id) onChannelChange(next)
    }

    val showChromeList = !isFullscreen && customView == null

    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            modifier = if (showChromeList) {
                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            } else {
                Modifier.fillMaxSize()
            }.background(Color.Black),
        ) {
            key(channel.id) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewHolder = this
                            try {
                                WebView.setWebContentsDebuggingEnabled(true)
                            } catch (_: Exception) {
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                mediaPlaybackRequiresUserGesture = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                userAgentString = DESKTOP_UA
                                setSupportZoom(true)
                                builtInZoomControls = false
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(v: WebView?, url: String?) {
                                    progress = 100
                                    android.util.Log.i("SunNXT-WV", "page finished: $url")
                                }

                                override fun onReceivedError(
                                    v: WebView?,
                                    request: android.webkit.WebResourceRequest?,
                                    error: android.webkit.WebResourceError?,
                                ) {
                                    android.util.Log.e(
                                        "SunNXT-WV",
                                        "error ${error?.errorCode} ${error?.description} ${request?.url}",
                                    )
                                }

                                override fun onReceivedHttpError(
                                    v: WebView?,
                                    request: android.webkit.WebResourceRequest?,
                                    errorResponse: android.webkit.WebResourceResponse?,
                                ) {
                                    android.util.Log.e(
                                        "SunNXT-WV",
                                        "http ${errorResponse?.statusCode} ${request?.url}",
                                    )
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(msg: android.webkit.ConsoleMessage?): Boolean {
                                    android.util.Log.i(
                                        "SunNXT-WV",
                                        "console ${msg?.messageLevel()} ${msg?.message()}" +
                                            " @${msg?.sourceId()}:${msg?.lineNumber()}",
                                    )
                                    return true
                                }

                                override fun onProgressChanged(v: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }

                                override fun onShowCustomView(
                                    view: View?,
                                    callback: CustomViewCallback?,
                                ) {
                                    customView = view
                                    customViewCallback = callback
                                    setFullscreen(true)
                                }

                                override fun onHideCustomView() {
                                    customView = null
                                    customViewCallback = null
                                    setFullscreen(false)
                                }
                            }
                            loadUrl(pageUrl)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // HTML5 fullscreen view from the page player (e.g. SunNXT fullscreen button).
            val cv = customView
            if (cv != null) {
                key(cv) {
                    AndroidView(
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                addView(cv)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    color = Accent,
                    trackColor = Color.Transparent,
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter).height(3.dp),
                )
            }

        }

        if (showChromeList) {
            Column(Modifier.fillMaxSize().background(Bg)) {
                // App controls live BELOW the player so SunNXT's own page header
                // (login/profile, search) stays fully tappable inside the WebView.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                    }
                    IconButton(onClick = { zap(-1) }) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous channel", tint = TextPrimary)
                    }
                    IconButton(onClick = { zap(1) }) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next channel", tint = TextPrimary)
                    }
                    IconButton(onClick = { webViewHolder?.reload() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Reload page", tint = TextPrimary)
                    }
                    Spacer(Modifier.weight(1f))
                    Text("SunNXT", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { setFullscreen(true) }) {
                        Icon(Icons.Filled.Fullscreen, contentDescription = "Fullscreen", tint = TextPrimary)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(channel.name, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "In the player above: scroll up a little, tap “Subscribe to Watch”, sign in free with your mobile number (OTP, no payment), then tap play. Login stays saved.",
                            color = TextMuted, fontSize = 12.sp,
                        )
                    }
                    IconButton(onClick = { onToggleFavorite(channel) }) {
                        Icon(
                            if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = "Favorite",
                            tint = if (isFavorite) Accent else TextMuted,
                        )
                    }
                    IconButton(onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl))
                        context.startActivity(intent)
                    }) {
                        Icon(Icons.Filled.OpenInNew, contentDescription = "Open in browser", tint = TextMuted)
                    }
                    IconButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${channel.name}\n$pageUrl")
                        }
                        context.startActivity(Intent.createChooser(send, "Share channel"))
                    }) {
                        Icon(Icons.Filled.Share, contentDescription = "Share channel link", tint = TextMuted)
                    }
                }

                Text(
                    "Channels  ·  ${queue.size}",
                    color = TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                    items(queue, key = { it.id }) { item ->
                        val isCurrent = item.id == channel.id
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isCurrent) SurfaceHover else Color.Transparent)
                                .clickable { if (!isCurrent) onChannelChange(item) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChannelLogoTile(item, size = 52.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.name,
                                    color = if (isCurrent) Accent else TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(item.group, color = TextMuted, fontSize = 12.sp, maxLines = 1)
                            }
                            if (isCurrent) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(AccentRed))
                                Spacer(Modifier.width(6.dp))
                                Text("NOW", color = AccentRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CircleBtn(onClick: () -> Unit, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), CircleShape),
    ) {
        content()
    }
}
