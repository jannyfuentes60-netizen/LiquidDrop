package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.util.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class WebPlayerState(
    val isReady: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasEnded: Boolean = false
)

// Reproductor web oficial de YouTube (IFrame API) sin controles de YouTube:
// el video se ve como un video normal de YouTube, pero los controles los
// pone la app. No usa yt-dlp.
class YoutubeWebPlayerController {

    private val _state = MutableStateFlow(WebPlayerState())
    val state: StateFlow<WebPlayerState> = _state.asStateFlow()

    private var webView: WebView? = null
    private var pendingVideoId: String? = null

    fun attach(view: WebView) {
        webView = view
        pendingVideoId?.let {
            pendingVideoId = null
            loadVideo(it)
        }
    }

    fun detach() {
        webView = null
    }

    fun loadVideo(videoId: String) {
        _state.update { WebPlayerState() }
        val view = webView
        if (view == null) {
            pendingVideoId = videoId
            return
        }
        view.loadDataWithBaseURL(
            "https://www.youtube.com",
            buildHtml(videoId),
            "text/html",
            "UTF-8",
            null
        )
    }

    fun play() {
        eval("if (window.player) player.playVideo();")
    }

    fun pause() {
        eval("if (window.player) player.pauseVideo();")
    }

    fun seekTo(seconds: Double) {
        eval("if (window.player) player.seekTo($seconds, true);")
    }

    internal fun onReady() {
        _state.update { it.copy(isReady = true) }
    }

    internal fun onStateChange(state: Int) {
        _state.update {
            when (state) {
                1 -> it.copy(isPlaying = true, isBuffering = false, hasEnded = false)
                2 -> it.copy(isPlaying = false, isBuffering = false)
                3 -> it.copy(isBuffering = true)
                0 -> it.copy(isPlaying = false, isBuffering = false, hasEnded = true)
                else -> it.copy(isPlaying = false, isBuffering = false)
            }
        }
    }

    internal fun onTime(currentSeconds: Double, durationSeconds: Double) {
        _state.update {
            val pos = if (!currentSeconds.isNaN() && currentSeconds > 0) {
                (currentSeconds * 1000).toLong()
            } else {
                it.positionMs
            }
            val dur = if (!durationSeconds.isNaN() && durationSeconds > 0) {
                (durationSeconds * 1000).toLong()
            } else {
                it.durationMs
            }
            it.copy(positionMs = pos, durationMs = dur)
        }
    }

    private fun eval(js: String) {
        webView?.evaluateJavascript(js, null)
    }

    private fun buildHtml(videoId: String): String = """
        <!DOCTYPE html>
        <html>
        <head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <style>
        html, body { margin: 0; padding: 0; background: #000; height: 100%; overflow: hidden; }
        #player { position: absolute; top: 0; left: 0; width: 100%; height: 100%; }
        </style>
        </head>
        <body>
        <div id="player"></div>
        <script src="https://www.youtube.com/iframe_api"></script>
        <script>
        var player;
        function onYouTubeIframeAPIReady() {
          player = new YT.Player('player', {
            videoId: '$videoId',
            playerVars: { autoplay: 1, controls: 0, rel: 0, modestbranding: 1, playsinline: 1, fs: 0, iv_load_policy: 3, disablekb: 1 },
            events: {
              onReady: function(e) {
                Android.onReady();
                setInterval(function() {
                  try { Android.onTime(player.getCurrentTime(), player.getDuration()); } catch (err) {}
                }, 500);
              },
              onStateChange: function(e) { Android.onStateChange(e.data); }
            }
          });
        }
        </script>
        </body>
        </html>
    """.trimIndent()
}

private class YoutubeJsBridge(private val controller: YoutubeWebPlayerController) {
    @JavascriptInterface
    fun onReady() {
        controller.onReady()
    }

    @JavascriptInterface
    fun onStateChange(state: Int) {
        controller.onStateChange(state)
    }

    @JavascriptInterface
    fun onTime(current: Double, duration: Double) {
        controller.onTime(current, duration)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YoutubeWebPlayerView(
    controller: YoutubeWebPlayerController,
    modifier: Modifier = Modifier
) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                setBackgroundColor(android.graphics.Color.BLACK)
                webChromeClient = object : WebChromeClient() {
                    // Si YouTube se queja de algo (por ejemplo, video sin
                    // permiso de incrustación), que quede en last_action.log.
                    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                        if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                            AppLog.logAction(ctx, "preview web: ${message.message()}")
                        }
                        return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean {
                        // Solo bloquear navegaciones del marco principal
                        // (links externos). Antes se bloqueaba TODO, y eso
                        // cancelaba también el iframe del reproductor de
                        // YouTube: la vista previa se quedaba en negro con
                        // el circulito cargando para siempre.
                        return request.isForMainFrame
                    }
                }
                addJavascriptInterface(YoutubeJsBridge(controller), "Android")
                controller.attach(this)
            }
        },
        onRelease = { view ->
            controller.detach()
            view.stopLoading()
            view.destroy()
        },
        modifier = modifier
    )
}
