package lovehan1me.app.web

import android.net.ConnectivityManager
import android.webkit.WebView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.net.InetSocketAddress
import java.net.Proxy
import lovehan1me.core.util.LogUtil
import lovehan1me.data.network.CloudflareProxyRoutes
import lovehan1me.data.network.HanimeProxySelector
import lovehan1me.data.network.egress.EgressPurpose
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.data.network.egress.classifyDomain
import lovehan1me.data.network.egress.currentForceMode
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Owns the process-wide proxy override while a verification WebView is active. Main thread only. */
internal object VerificationWebViewProxy {
    private var owner: WebView? = null

    fun owns(view: WebView): Boolean = owner === view

    fun install(view: WebView, url: String, egress: String?, onApplied: () -> Unit): Boolean {
        val target = url.toHttpUrlOrNull() ?: return false
        val selector = HanimeProxySelector.SHARED
        val proxy = if (egress != null) {
            CloudflareProxyRoutes.resolve(egress, target) ?: return false
        } else if (currentForceMode(classifyDomain(url, EgressPurpose.Api)) == ForceMode.ForceProxy) {
            selector.configuredProxies(target.toUri()).firstOrNull { it.type() != Proxy.Type.DIRECT }
                ?: return false
        } else {
            selector.forPurpose(EgressPurpose.Api).select(target.toUri()).firstOrNull() ?: Proxy.NO_PROXY
        }
        val context = view.context
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            if (proxy.type() != Proxy.Type.DIRECT ||
                context.getSystemService(ConnectivityManager::class.java)?.defaultProxy != null
            ) return false
            owner = view
            onApplied()
            return true
        }

        val builder = ProxyConfig.Builder()
        if (proxy.type() == Proxy.Type.DIRECT) {
            builder.addDirect()
        } else {
            val address = proxy.address() as? InetSocketAddress ?: return false
            val host = address.hostString.let { if (':' in it && !it.startsWith('[')) "[$it]" else it }
            val scheme = if (proxy.type() == Proxy.Type.SOCKS) "socks" else "http"
            builder.removeImplicitRules().addProxyRule("$scheme://$host:${address.port}")
        }
        val previous = owner
        owner = view
        return runCatching {
            ProxyController.getInstance().setProxyOverride(builder.build(), context.mainExecutor) {
                if (owns(view)) onApplied()
            }
            previous?.takeIf { it !== view }?.stopLoading()
            true
        }.getOrElse {
            owner = previous
            LogUtil.w("Verification", "WebView proxy override failed: ${it.message}")
            false
        }
    }

    fun clear(view: WebView) {
        if (!owns(view)) return
        owner = null
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        runCatching { ProxyController.getInstance().clearProxyOverride(view.context.mainExecutor) {} }
            .onFailure { LogUtil.w("Verification", "Could not clear WebView proxy override: ${it.message}") }
    }
}
