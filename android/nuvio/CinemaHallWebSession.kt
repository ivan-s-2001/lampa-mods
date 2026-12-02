package com.nuvio.tv.ui.navigation

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * Lampa is a catalog surface only. Playback is owned by the original Nuvio
 * NavHost, PlayerScreen, ViewModel, Media3/mpv and TorrentService.
 * The WebView instance survives navigation to the native player.
 */
internal class CinemaHallWebSession(
    context: Context,
    private val openRoute: (String) -> Boolean
) {
    companion object {
        const val ORIGIN = "https://appassets.androidplatform.net"
        const val START = "$ORIGIN/assets/lampa/index.html"
    }

    private val loader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()

    @SuppressLint("SetJavaScriptEnabled")
    val view = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = true
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        isFocusable = true
        isFocusableInTouchMode = true
        webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(
                view: WebView, request: WebResourceRequest
            ): WebResourceResponse? = loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean = request.isForMainFrame &&
                !(request.url.scheme == "https" &&
                    request.url.host == "appassets.androidplatform.net" &&
                    request.url.path?.startsWith("/assets/lampa/") == true)
        }

        // Do not expose a JavaScriptInterface to arbitrary frames or origins.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(
                this, "CinemaHallPlayer", setOf(ORIGIN)
            ) { _, message, sourceOrigin, isMainFrame, reply ->
                if (!isMainFrame || sourceOrigin.scheme != "https" ||
                    sourceOrigin.host != "appassets.androidplatform.net") {
                    return@addWebMessageListener
                }
                val result = runCatching {
                    val raw = message.data ?: error("Empty request")
                    require(raw.length <= 32768) { "Request too large" }
                    val json = JSONObject(raw)
                    when (json.optString("action")) {
                        "progress" -> {
                            reply.postMessage(JSONObject().put("action", "progress")
                                .put("ok", true).put("items", CinemaHallProgress.snapshot(context)).toString())
                            return@addWebMessageListener
                        }
                        "settings" -> check(openRoute(Screen.PlaybackSettings.route)) { "Player is already open" }
                        "play" -> {
                            val request = CinemaHallPlaybackRequest.from(json)
                            check(openRoute(request.route())) { "Player is already open" }
                            CinemaHallSources.register(request, json)
                            CinemaHallProgress.register(context, request)
                        }
                        else -> error("Unsupported action")
                    }
                }
                reply.postMessage(JSONObject().apply {
                    put("ok", result.isSuccess)
                    result.exceptionOrNull()?.let { put("error", it.message ?: "Playback request rejected") }
                }.toString())
            }
        } else {
            Toast.makeText(context, "Update Android System WebView for native playback", Toast.LENGTH_LONG).show()
        }
        loadUrl(START)
    }

    fun syncProgress() {
        if (view.url?.startsWith("$ORIGIN/assets/lampa/") != true) return
        val data = JSONObject.quote(CinemaHallProgress.snapshot(view.context).toString())
        view.evaluateJavascript("window.CinemaHallApplyProgress && window.CinemaHallApplyProgress(JSON.parse($data));", null)
    }

    fun destroy() {
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.destroy()
    }
}

@Composable
internal fun CinemaHallWebScreen(session: CinemaHallWebSession) {
    DisposableEffect(session) {
        session.view.onResume()
        session.syncProgress()
        onDispose { session.view.onPause() }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            (session.view.parent as? ViewGroup)?.removeView(session.view)
            session.view.apply { requestFocus() }
        }
    )
}
