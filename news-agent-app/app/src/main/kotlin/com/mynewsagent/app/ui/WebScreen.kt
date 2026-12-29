package com.mynewsagent.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView

/** The publisher's own page inside the app. Only opened by the user's tap, and never read by the agent. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebScreen(url: String, close: () -> Unit) {
    val context = LocalContext.current
    var at by rememberSaveable(url) { mutableStateOf(secure(url)) }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var view by remember { mutableStateOf<WebView?>(null) }
    BackHandler { if (canGoBack && !failed) view?.goBack() else close() }

    Scaffold(topBar = {
        TopAppBar(
            { Text(Uri.parse(at).host.orEmpty().removePrefix("www."), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
            navigationIcon = { IconButton(close) { Icon(Icons.Outlined.Close, "Close") } },
            actions = { IconButton({ openOriginal(context, at) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Open in your browser") } },
        )
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (failed) {
                Empty("This page did not open", "Check your connection and try again, or open it in your browser.") { Button({ failed = false; progress = 0; attempt++ }) { Text("Try again") } }
                return@Column
            }
            if (progress < 100) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth())
            key(attempt) {
                AndroidView(
                    { c ->
                        page(c, { progress = it }, { address, back -> at = address; canGoBack = back }, { failed = true }).also { view = it; it.loadUrl(at) }
                    },
                    Modifier.fillMaxSize(),
                    onRelease = { if (view === it) view = null; it.destroy() },
                )
            }
        }
    }
}

private fun secure(url: String) = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

@SuppressLint("SetJavaScriptEnabled") // News pages need it. The page gets no bridge to the app and no access to its files.
private fun page(context: android.content.Context, progress: (Int) -> Unit, moved: (String, Boolean) -> Unit, failed: () -> Unit) = WebView(context).apply {
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        builtInZoomControls = true
        displayZoomControls = false
    }
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, value: Int) = progress(value)
    }
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = when (request.url.scheme) {
            "https" -> false
            "http" -> { if (request.isForMainFrame) view.loadUrl(secure(request.url.toString())); true }
            "mailto", "tel" -> { if (request.hasGesture()) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }; true }
            // Links that try to start another app are ignored.
            else -> true
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { if (url.startsWith("https://")) moved(url, view.canGoBack()) }
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = progress(0)
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) { if (request.isForMainFrame) failed() }
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            // A broken image or advert must not hide the article.
            if (error.url == view.url || view.url == null) failed()
        }
        /** The page crashed or was stopped for memory. Without this Android would close the whole app. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { failed(); return true }
    }
}
