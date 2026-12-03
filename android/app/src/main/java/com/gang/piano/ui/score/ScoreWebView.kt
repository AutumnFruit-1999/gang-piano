package com.gang.piano.ui.score

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject

/**
 * OSMD 跑在 WebView 里，资源全部来自 assets，离线可用。
 * Kotlin 只做两件事：把 MusicXML 丢进去、把「当前小节」推过去。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ScoreWebView(
    xml: String,
    currentMeasure: Int,
    fingeringVisible: Boolean,
    dark: Boolean,
    zoom: Float,
    topPaddingDp: Int = 6,
    onReady: (Int) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pageReady by remember { mutableStateOf(false) }

    // 回调会随重组变化，用可变状态兜住，桥接对象只建一次
    val readyRef = remember { mutableStateOf(onReady) }
    val errorRef = remember { mutableStateOf(onError) }
    readyRef.value = onReady
    errorRef.value = onError

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = true
            settings.domStorageEnabled = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    pageReady = true
                }
            }
        }
    }

    DisposableEffect(webView) {
        webView.addJavascriptInterface(
            AndroidBridge(
                onReady = { count ->
                    // OSMD 渲染完会带着视口跑偏，这里把原生滚动条拉回顶部
                    webView.post { webView.scrollTo(0, 0) }
                    readyRef.value(count)
                },
                onError = { errorRef.value(it) }
            ),
            "AndroidBridge"
        )
        webView.loadUrl("file:///android_asset/osmd/viewer.html")
        onDispose { runCatching { webView.destroy() } }
    }

    AndroidView(factory = { webView }, modifier = modifier)

    LaunchedEffect(pageReady, topPaddingDp) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("setTopPad($topPaddingDp)", null)
    }

    LaunchedEffect(pageReady, xml) {
        if (!pageReady) return@LaunchedEffect
        val options = JSONObject().put("fingering", fingeringVisible).toString()
        webView.evaluateJavascript(
            "loadScoreXml(${JSONObject.quote(xml)}, ${JSONObject.quote(options)})",
            null
        )
    }

    LaunchedEffect(pageReady, currentMeasure) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("highlightMeasure($currentMeasure)", null)
    }

    LaunchedEffect(pageReady, dark) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("setDark($dark)", null)
    }

    LaunchedEffect(pageReady, zoom) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("setZoom($zoom)", null)
    }
}

private class AndroidBridge(
    private val onReady: (Int) -> Unit,
    private val onError: (String) -> Unit
) {
    @JavascriptInterface
    fun onScoreReady(measureCount: Int) = onReady(measureCount)

    @JavascriptInterface
    fun onScoreError(message: String) = onError(message)

    @JavascriptInterface
    fun onScoreLoading() {
        // 开始排版，暂不处理
    }
}
