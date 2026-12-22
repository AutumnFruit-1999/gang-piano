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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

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
    pedalVisible: Boolean,
    dark: Boolean,
    zoom: Float,
    doublePage: Boolean = false,
    onReady: (Int) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    handMode: com.gang.piano.domain.HandMode = com.gang.piano.domain.HandMode.BOTH,
) {
    val context = LocalContext.current
    var pageReady by remember { mutableStateOf(false) }

    // 回调会随重组变化，用可变状态兜住，桥接对象只建一次
    val readyRef = remember { mutableStateOf(onReady) }
    val errorRef = remember { mutableStateOf(onError) }
    readyRef.value = onReady
    errorRef.value = onError

    val webView =
        remember {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                settings.domStorageEnabled = true
                // 关掉 WebView 自身缩放：视觉视口一旦和布局视口不一致，
                // getBoundingClientRect 报的位置和实际绘制位置会差几十像素。
                // 谱面缩放交给 OSMD 的 zoom，不靠 pinch。
                settings.setSupportZoom(false)
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                settings.textZoom = 100
                isVerticalScrollBarEnabled = false
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient =
                    object : WebViewClient() {
                        override fun onPageFinished(
                            view: WebView,
                            url: String,
                        ) {
                            pageReady = true
                        }
                    }
            }
        }

    DisposableEffect(webView) {
        webView.addJavascriptInterface(
            AndroidBridge(
                onReady = { count -> readyRef.value(count) },
                onError = { errorRef.value(it) },
            ),
            "AndroidBridge",
        )
        webView.loadUrl("file:///android_asset/osmd/viewer.html")
        onDispose { webView.destroy() }
    }

    AndroidView(factory = { webView }, modifier = modifier)

    LaunchedEffect(pageReady, xml) {
        if (!pageReady) return@LaunchedEffect
        // zoom 一起带进去：否则 loadScoreXml 会先按默认缩放排一版，
        // 紧接着 setZoom 又排一版，白白多渲染一次
        val options =
            Json.encodeToString(
                ScoreOptions.serializer(),
                ScoreOptions(fingering = fingeringVisible, pedal = pedalVisible, zoom = zoom.toDouble()),
            )
        webView.evaluateJavascript(
            "loadScoreXml(${jsQuote(xml)}, ${jsQuote(options)})",
            null,
        )
    }

    LaunchedEffect(pageReady, currentMeasure) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("highlightMeasure($currentMeasure)", null)
    }

    // 指法/踏板这类显示开关只重排，不重新加载谱面
    LaunchedEffect(pageReady, fingeringVisible, pedalVisible) {
        if (!pageReady) return@LaunchedEffect
        val options =
            Json.encodeToString(
                ScoreOptions.serializer(),
                ScoreOptions(fingering = fingeringVisible, pedal = pedalVisible),
            )
        webView.evaluateJavascript("applyOptions(${jsQuote(options)})", null)
    }

    LaunchedEffect(pageReady, dark) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("setDark($dark)", null)
    }

    LaunchedEffect(pageReady, zoom) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("setZoom($zoom)", null)
    }

    LaunchedEffect(pageReady, handMode) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("setHandMode('${handMode.key}')", null)
    }

    LaunchedEffect(pageReady, doublePage) {
        if (!pageReady) return@LaunchedEffect
        webView.evaluateJavascript("setDoublePage($doublePage)", null)
    }
}

private class AndroidBridge(
    private val onReady: (Int) -> Unit,
    private val onError: (String) -> Unit,
) {
    @JavascriptInterface
    fun onScoreReady(measureCount: Int) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { onReady(measureCount) }
    }

    @JavascriptInterface
    fun onScoreError(message: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { onError(message) }
    }

    @JavascriptInterface
    fun onScoreLoading() {
        // 开始排版，暂不处理
    }
}

/** OSMD 桥传递的选项。字段名即 JS 侧约定。 */
@Serializable
private data class ScoreOptions(
    val fingering: Boolean,
    val pedal: Boolean,
    val zoom: Double = 1.0,
)

/** 把字符串转义成合法的 JS 字符串字面量（含外层引号）。 */
private fun jsQuote(value: String): String {
    val escaped =
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
    return "\"$escaped\""
}
