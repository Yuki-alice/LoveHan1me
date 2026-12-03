package lovehan1me.app.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import lovehan1me.Res
import lovehan1me.complete_cloudflare_verification
import lovehan1me.complete_cloudflare_verification_with_warning
import lovehan1me.core.constant.USER_AGENT
import lovehan1me.current_webview_version
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.CF_CLEARANCE_NAME
import lovehan1me.data.network.CloudflareChallenges
import lovehan1me.data.network.CloudflareVerificationCoordinator
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import lovehan1me.ui.component.appbar.HanimeScaffold
import lovehan1me.version_check_failed
import lovehan1me.verification_proxy_unavailable
import lovehan1me.webview_version_too_low
import lovehan1me.webview_version_unknown
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Android 的 Cloudflare 人机验证页（M2 自 `:app` 下沉到 `shared/androidMain`）。
 *
 * ## 为什么能下沉
 * 原实现依赖 `:app` 的 `MainActivity` 只为拿到一个 `Context` 去 `WebView(context)`。
 * 下沉后用 Compose 的 `LocalContext.current` —— 它在本项目的组合树里就是宿主 Activity，
 * 与原来传 `activity` 语义一致，于是 shared 不再需要知道任何 `:app` 类型。
 *
 * ## 与另两端的关系
 * 桌面走 `CloudflareVerificationWindow.desktop`（独立窗口），iOS 走
 * `CloudflareVerificationWebView.ios`（WebView 弹出层）—— 三端形态本就不同，
 * 由 `PlatformScreens.cloudflare` 槽位各自注入，本文件只是把 Android 那一份也挪进 shared。
 *
 * ## 结束时的契约（重要）
 * 无论成功、用户主动关闭、还是组件被销毁，**都必须调用 `CloudflareVerificationCoordinator.complete`**
 * —— 详见 [DisposableEffect] 里的兜底。漏掉会让等待中的网络请求挂满 5 分钟超时。
 */
@Composable
fun CloudflareRouteScreen(
    host: String,
    url: String,
    onBack: () -> Unit,
    egress: String? = null,
) {
    val scope = rememberCoroutineScope()
    var progress by remember(host) { mutableIntStateOf(0) }
    // P6d-3-C2：remember 计算 lambda 非 @Composable 上下文，初始串在外层解析后传入
    val tipInitial = stringResource(Res.string.complete_cloudflare_verification_with_warning)
    val proxyUnavailable = stringResource(Res.string.verification_proxy_unavailable)
    var tipText by remember(host) {
        mutableStateOf(tipInitial)
    }
    val webViewState = remember(host) { mutableStateOf<WebView?>(null) }
    val finalizedState = remember(host) { mutableStateOf(false) }

    fun finishVerification(succeeded: Boolean) {
        if (finalizedState.value) return
        finalizedState.value = true
        CloudflareVerificationCoordinator.complete(host, succeeded)
        if (!succeeded) CloudflareChallenges.abandoned(host, egress)
        onBack()
    }

    CloudflareScreen(
        progress = progress,
        tipText = tipText,
        onClose = { finishVerification(false) },
        webViewFactory = { context ->
            createCloudflareWebView(
                context = context,
                url = url,
                egress = egress,
                onCreated = { webViewState.value = it },
                canLoad = { webViewState.value === it && !finalizedState.value },
                onProgressChanged = { progress = it },
                onUserAgent = { scope.launch { tipText = buildWebViewVersionTip(it) } },
                onProxyUnavailable = {
                    tipText = proxyUnavailable
                    CloudflareChallenges.abandoned(host, egress)
                },
                onVerificationReady = { cookie ->
                    scope.launch {
                        SettingsRepository.setCloudFlareCookie(host, cookie, verificationEgress = egress)
                        finishVerification(true)
                    }
                },
            )
        },
    )

    DisposableEffect(host) {
        onDispose {
            webViewState.value?.run {
                VerificationWebViewProxy.clear(this)
                removeAllViews()
                destroy()
            }
            webViewState.value = null
            // 兜底：用户在验证过程中直接返回/导航走了，也要结清等待者
            if (!finalizedState.value) {
                CloudflareVerificationCoordinator.complete(host, succeeded = false)
            }
        }
    }
}

/**
 * 纯展示层：一个铺满的 WebView + 顶部进度条 + 底部提示卡。
 * 不含任何验证逻辑，便于独立修改视觉。
 */
@Composable
private fun CloudflareScreen(
    progress: Int,
    tipText: String,
    onClose: () -> Unit,
    webViewFactory: (Context) -> WebView,
) {
    HanimeScaffold(
        title = stringResource(Res.string.complete_cloudflare_verification),
        onBack = onClose,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { context -> webViewFactory(context) },
                modifier = Modifier.fillMaxSize(),
            )

            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    strokeCap = StrokeCap.Round,
                )
            }

            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = lerp(
                        MaterialTheme.colorScheme.errorContainer,
                        MaterialTheme.colorScheme.surface,
                        0.6f,
                    )
                ),
            ) {
                Text(
                    text = tipText,
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** Poll the committed main document because a challenge can finish without a navigation. */
@SuppressLint("SetJavaScriptEnabled")
private fun createCloudflareWebView(
    context: Context,
    url: String,
    egress: String?,
    onCreated: (WebView) -> Unit,
    canLoad: (WebView) -> Boolean,
    onProgressChanged: (Int) -> Unit,
    onUserAgent: (String) -> Unit,
    onProxyUnavailable: () -> Unit,
    onVerificationReady: (String) -> Unit,
): WebView {
    val origin = url.toHttpUrlOrNull()
    val view = WebView(context)
    onCreated(view)
    view.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        javaScriptCanOpenWindowsAutomatically = true
        userAgentString = USER_AGENT
    }
    val cookieManager = CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(view, true)
    }
    val previousClearance = cookieManager.getCookie(url).clearance()
    var generation = 0
    var finished = false
    var mainError: Int? = null
    var reported = false

    fun active(): Boolean = !reported && canLoad(view) && VerificationWebViewProxy.owns(view)
    fun sameOrigin(candidate: String): Boolean {
        val target = candidate.toHttpUrlOrNull() ?: return false
        return origin?.let { it.scheme == target.scheme && it.host == target.host && it.port == target.port } == true
    }

    val poll = object : Runnable {
        override fun run() {
            if (!active()) return
            val currentUrl = view.url
            val cookie = currentUrl?.takeIf(::sameOrigin)?.let { cookieManager.getCookie(it).clearance() }
            if (finished && cookie != null &&
                (mainError == null || mainError == 403 && cookie != previousClearance)
            ) {
                val document = generation
                view.evaluateJavascript(
                    """document.readyState === "complete" &&
                        !document.querySelector('#challenge-form, #challenge-running, #challenge-error-text') &&
                        !document.title.toLowerCase().includes('just a moment')""".trimIndent(),
                ) { result ->
                    if (active() && generation == document && result == "true") {
                        reported = true
                        onVerificationReady(cookie)
                    } else if (active()) {
                        view.postDelayed(this, 500)
                    }
                }
            } else {
                view.postDelayed(this, 500)
            }
        }
    }

    view.webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            generation++
            finished = false
            mainError = null
        }

        override fun onPageFinished(view: WebView, url: String) {
            finished = view.url == url
        }

        override fun onReceivedHttpError(
            view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse,
        ) {
            if (request.isForMainFrame) mainError = errorResponse.statusCode
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) mainError = error.errorCode
        }
    }
    view.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = onProgressChanged(newProgress)
    }
    val routeAvailable = VerificationWebViewProxy.install(view, url, egress) {
        if (active()) {
            view.evaluateJavascript("navigator.userAgent", onUserAgent)
            view.loadUrl(url)
            view.post(poll)
        }
    }
    if (!routeAvailable) onProxyUnavailable()
    return view
}

private fun String?.clearance(): String? =
    this?.split(';')?.asSequence()?.map(String::trim)?.firstOrNull {
        it.substringBefore('=') == CF_CLEARANCE_NAME && it.substringAfter('=', "").isNotBlank()
    }

// P6d-3-C2：转 suspend + CMP getString（调用方在 scope.launch 内）
private suspend fun buildWebViewVersionTip(output: String): String {
    val userAgent = output
        .removeSurrounding("\"")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")
    val versionCode = "Chrome/(\\d+\\.\\d+\\.\\d+\\.\\d+)".toRegex()
        .find(userAgent)
        ?.groupValues
        ?.getOrNull(1)
        ?: userAgent
    var text = getString(Res.string.complete_cloudflare_verification_with_warning)
    text += getString(Res.string.current_webview_version, versionCode)
    text += try {
        val parts = versionCode.split(".").map { it.toIntOrNull() ?: 0 }
        when {
            parts.size < 4 -> getString(Res.string.webview_version_unknown)
            parts[0] < 120 -> getString(Res.string.webview_version_too_low)
            else -> ""
        }
    } catch (_: Exception) {
        getString(Res.string.version_check_failed)
    }
    return text
}
